package com.example.engine

import android.content.Context
import android.media.MediaCodecList
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.model.EnhancedVideoResult
import com.example.model.EnhancementConfig
import com.example.model.ExportAudioCodec
import com.example.model.ExportContainerFormat
import com.example.model.OfflineHardwareMode
import com.example.model.TargetResolution
import com.example.model.ThermalSnapshot
import com.example.model.VideoMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class EnhancementProgressUpdate(
    val progressPercent: Int,
    val stageLabel: String,
    val elapsedMs: Long,
    val estimatedRemainingMs: Long?,
    val thermalSnapshot: ThermalSnapshot
)

/**
 * Hardware/GPU-accelerated offline video enhancement engine built on Jetpack Media3 Transformer.
 * Streams video frames through MediaCodec -> OpenGL ES (Lanczos + Denoise + Unsharp + Color) -> H.264
 * with configurable target bitrate, AAC or uncompressed 16-bit PCM audio, and MP4 or Matroska (.mkv) output.
 */
@OptIn(UnstableApi::class)
class VideoEnhancerEngine(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val thermalMonitor = ThermalMonitor(context)
    private var activeTransformer: Transformer? = null
    private var activeOutputFile: File? = null
    private var activeTempStage1File: File? = null
    private var activeTempPcmFile: File? = null
    private var activeMuxJob: Job? = null
    private var activeCpuRamJob: Job? = null
    private var progressRunnable: Runnable? = null
    private var isCancelled = false

    fun startEnhancement(
        source: VideoMetadata,
        target: TargetResolution,
        config: EnhancementConfig,
        onProgress: (EnhancementProgressUpdate) -> Unit,
        onCompleted: (EnhancedVideoResult) -> Unit,
        onError: (title: String, details: String) -> Unit
    ) {
        startEnhancementInternal(
            source = source,
            target = target,
            config = config,
            safeEncoderFallback = false,
            onProgress = onProgress,
            onCompleted = onCompleted,
            onError = onError
        )
    }

    private fun startEnhancementInternal(
        source: VideoMetadata,
        target: TargetResolution,
        config: EnhancementConfig,
        safeEncoderFallback: Boolean,
        onProgress: (EnhancementProgressUpdate) -> Unit,
        onCompleted: (EnhancedVideoResult) -> Unit,
        onError: (title: String, details: String) -> Unit
    ) {
        mainHandler.post {
            cancelInternal(deleteOutput = true)
            isCancelled = false

            val exportDir = File(context.filesDir, EXPORT_DIR_NAME).apply { mkdirs() }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            val tag = if (target == TargetResolution.RES_4K) "4K" else "2K"
            val effectiveContainer = config.effectiveExportContainer()
            val effectiveAudioCodec = if (effectiveContainer == ExportContainerFormat.MKV) {
                config.exportAudioCodec
            } else {
                ExportAudioCodec.AAC
            }

            val finalOutputFile = File(exportDir, "4KUltraEnhance_${tag}_${stamp}.${effectiveContainer.extension}")
            val transformerOutputFile = if (effectiveContainer == ExportContainerFormat.MKV) {
                File(exportDir, "4KUltraEnhance_${tag}_${stamp}_stage1.mp4")
            } else {
                finalOutputFile
            }
            val tempPcmFile = if (
                effectiveContainer == ExportContainerFormat.MKV &&
                effectiveAudioCodec == ExportAudioCodec.PCM &&
                config.preserveAudio &&
                source.hasAudio
            ) {
                File(exportDir, "4KUltraEnhance_${tag}_${stamp}_audio.pcm")
            } else {
                null
            }

            activeOutputFile = finalOutputFile
            activeTempStage1File = if (transformerOutputFile != finalOutputFile) transformerOutputFile else null
            activeTempPcmFile = tempPcmFile

            val startElapsedMs = SystemClock.elapsedRealtime()
            PipelineTelemetryTracker.reset(
                hardwareMode = config.hardwareMode,
                targetFps = config.targetFrameRate.fps
            )
            val (editedW, editedH) = config.computeEditedSourceDimensions(source.displayWidth, source.displayHeight)
            val (expectedW, expectedH) = target.computeOutputDimensions(editedW, editedH)
            val targetBitrate = config.effectiveVideoBitrateBps(target)
            val expectedDurationMs = config.computeOutputDurationMs(source.durationMs)

            if (config.hardwareMode != OfflineHardwareMode.GPU) {
                val initialThermal = thermalMonitor.readSnapshot(
                    config.performanceMode,
                    config.autoThermalGuard,
                    config.powerSaveMode
                )
                onProgress(
                    EnhancementProgressUpdate(
                        progressPercent = 0,
                        stageLabel = "Initializing ${config.hardwareMode.label} @ ${config.targetFrameRate.fps} FPS...",
                        elapsedMs = 0L,
                        estimatedRemainingMs = null,
                        thermalSnapshot = initialThermal
                    )
                )
                activeCpuRamJob = engineScope.launch {
                    val outcome = OfflineCpuRamVideoProcessor.processVideo(
                        context = context,
                        source = source,
                        target = target,
                        config = config,
                        finalOutputFile = finalOutputFile,
                        tempStage1File = activeTempStage1File,
                        tempPcmFile = tempPcmFile,
                        thermalMonitor = thermalMonitor,
                        isCancelled = { isCancelled },
                        onProgress = { update ->
                            mainHandler.post {
                                if (!isCancelled) onProgress(update)
                            }
                        }
                    )
                    mainHandler.post {
                        activeCpuRamJob = null
                        if (isCancelled) {
                            runCatching { activeTempStage1File?.delete() }
                            runCatching { tempPcmFile?.delete() }
                            runCatching { finalOutputFile.delete() }
                            return@post
                        }
                        outcome.onSuccess { outFile ->
                            finishCompletedFile(
                                outputFile = outFile,
                                stageLabel = "Finalizing ${effectiveContainer.label} (${config.hardwareMode.shortLabel} • ${config.targetFrameRate.fps} FPS)...",
                                startElapsedMs = startElapsedMs,
                                expectedW = expectedW,
                                expectedH = expectedH,
                                expectedDurationMs = expectedDurationMs,
                                target = target,
                                config = config.copy(
                                    exportContainerFormat = effectiveContainer,
                                    exportAudioCodec = effectiveAudioCodec
                                ),
                                onProgress = onProgress,
                                onCompleted = onCompleted
                            )
                        }.onFailure { err ->
                            runCatching { activeTempStage1File?.delete() }
                            runCatching { tempPcmFile?.delete() }
                            runCatching { finalOutputFile.delete() }
                            if (err !is CancellationException) {
                                onError(
                                    "Offline ${config.hardwareMode.shortLabel} Enhancement Failed",
                                    err.localizedMessage ?: "Failed while processing in ${config.hardwareMode.label} mode."
                                )
                            }
                        }
                    }
                }
                return@post
            }

            val glEffect = UltraEnhanceGlEffect(
                targetResolution = target,
                config = config,
                thermalMonitor = thermalMonitor
            )

            val videoEffects = mutableListOf<Effect>()
            val audioProcessors = mutableListOf<AudioProcessor>()
            val hasSpeedChange = config.hasSpeedEdits
            val targetSpeed = config.effectivePlaybackSpeed

            if (hasSpeedChange) {
                val constantSpeedProvider = object : SpeedProvider {
                    override fun getSpeed(timeUs: Long): Float = targetSpeed
                    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
                }
                val speedPair = Effects.createExperimentalSpeedChangingEffect(constantSpeedProvider)
                // Video PTS time-stretching ('setpts=PTS/speed' equivalent)
                videoEffects.add(speedPair.second)

                // Audio tempo time-stretching ('atempo' equivalent)
                if (config.preserveAudio && source.hasAudio) {
                    if (config.preserveAudioPitch) {
                        audioProcessors.add(speedPair.first)
                    } else {
                        audioProcessors.add(
                            SonicAudioProcessor().apply {
                                setSpeed(targetSpeed)
                                setPitch(targetSpeed)
                            }
                        )
                    }
                }
            }
            videoEffects.add(glEffect)
            videoEffects.add(
                FrameRatePacerGlEffect(
                    targetFrameRate = config.targetFrameRate,
                    interpolationMode = config.frameInterpolationMode
                )
            )

            if (
                config.preserveAudio &&
                source.hasAudio &&
                (config.audioDenoise != com.example.model.AudioDenoiseMode.OFF ||
                    config.vocalClarity != com.example.model.VocalClarityMode.OFF)
            ) {
                audioProcessors.add(
                    MultiBandAudioDenoiserProcessor(
                        denoiseMode = config.audioDenoise,
                        vocalClarityMode = config.vocalClarity
                    )
                )
            }

            if (
                config.preserveAudio &&
                source.hasAudio &&
                (config.audioNormalization != com.example.model.AudioNormalizationMode.OFF ||
                    kotlin.math.abs(config.audioGainDb) >= 0.05f)
            ) {
                audioProcessors.add(
                    AudioVolumeNormalizerProcessor(
                        gainDb = config.audioGainDb,
                        normalizationMode = config.audioNormalization
                    )
                )
            }

            val pcmCaptureProcessor = if (tempPcmFile != null) {
                PcmCaptureAudioProcessor(tempPcmFile).also { audioProcessors.add(it) }
            } else {
                null
            }

            val isTrimmed = config.trimRange.isTrimmed(source.durationMs)
            val trimStartMs = config.trimRange.effectiveStartMs(source.durationMs)
            val trimEndMs = config.trimRange.effectiveEndMs(source.durationMs)

            val mediaItem = if (isTrimmed) {
                MediaItem.Builder()
                    .setUri(source.uri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(trimStartMs)
                            .setEndPositionMs(trimEndMs)
                            .build()
                    )
                    .build()
            } else {
                MediaItem.fromUri(source.uri)
            }

            val editedMediaItem = EditedMediaItem.Builder(mediaItem)
                .setRemoveAudio(!config.preserveAudio || !source.hasAudio)
                .setEffects(
                    Effects(
                        /* audioProcessors = */ audioProcessors,
                        /* videoEffects = */ videoEffects
                    )
                )
                .build()

            val powerProfile = config.resolvePowerProfile()
            val effectiveBitrate = if (safeEncoderFallback) {
                minOf(targetBitrate, if (target == TargetResolution.RES_4K) 24_000_000 else 12_000_000)
            } else {
                targetBitrate
            }
            val encoderSettingsBuilder = VideoEncoderSettings.Builder()
                .setBitrate(effectiveBitrate)
            if (!safeEncoderFallback) {
                if (powerProfile.encoderNonRealtimePriority) {
                    // Non-realtime priority (1) + optional operating-rate cap in Power Save
                    encoderSettingsBuilder.setEncoderPerformanceParameters(
                        /* operatingRate = */ powerProfile.encoderOperatingRateCapFps
                            ?: minOf(config.targetFrameRate.fps, 60),
                        /* priority = */ 1
                    )
                } else {
                    // Avoid forcing operatingRate = 120 on devices whose H.264 encoder rejects it
                    encoderSettingsBuilder.setEncoderPerformanceParameters(
                        /* operatingRate = */ minOf(config.targetFrameRate.fps, 60),
                        /* priority = */ 1
                    )
                }
            }

            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(encoderSettingsBuilder.build())
                .setEnableFallback(true)
                .build()

            val requestedVideoCodec = config.effectiveExportVideoCodec()
            val canUseHevc = !safeEncoderFallback &&
                requestedVideoCodec == com.example.model.ExportVideoCodec.H265 &&
                isVideoEncoderSupported(MimeTypes.VIDEO_H265, expectedW, expectedH)
            val appliedVideoCodec = if (canUseHevc) {
                com.example.model.ExportVideoCodec.H265
            } else {
                com.example.model.ExportVideoCodec.H264
            }

            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopProgressPolling()
                    activeTransformer = null
                    pcmCaptureProcessor?.closeCapture()

                    if (isCancelled) {
                        runCatching { transformerOutputFile.delete() }
                        runCatching { tempPcmFile?.delete() }
                        runCatching { finalOutputFile.delete() }
                        return
                    }
                    if (!transformerOutputFile.exists() || transformerOutputFile.length() <= 0L) {
                        runCatching { tempPcmFile?.delete() }
                        onError(
                            "Export Produced Empty File",
                            "The encoder completed without writing valid video data. Please try 2K enhancement or lower target bitrate."
                        )
                        return
                    }

                    if (effectiveContainer == ExportContainerFormat.MP4) {
                        if (config.metadataEdit.hasAnyMetadata) {
                            Mp4MetadataWriter.writeMetadata(finalOutputFile, config.metadataEdit)
                        }
                        finishCompletedFile(
                            outputFile = finalOutputFile,
                            stageLabel = "Finalizing MP4 container...",
                            startElapsedMs = startElapsedMs,
                            expectedW = expectedW,
                            expectedH = expectedH,
                            expectedDurationMs = expectedDurationMs,
                            target = target,
                            config = config.copy(
                                exportContainerFormat = effectiveContainer,
                                exportAudioCodec = effectiveAudioCodec,
                                exportVideoCodec = appliedVideoCodec
                            ),
                            onProgress = onProgress,
                            onCompleted = onCompleted
                        )
                        return
                    }

                    // Stage 2: Matroska (.mkv) EBML muxing with AAC or uncompressed 16-bit LE PCM
                    activeMuxJob?.cancel()
                    activeMuxJob = engineScope.launch {
                        try {
                            val muxOutcome = ProcessingThrottleController.runBackgroundTask(powerProfile) {
                                MatroskaMkvMuxer.remuxMp4ToMkv(
                                    sourceMp4File = transformerOutputFile,
                                    outputMkvFile = finalOutputFile,
                                    targetAudioCodec = effectiveAudioCodec,
                                    preserveAudio = config.preserveAudio && source.hasAudio,
                                    pcmCaptureFile = tempPcmFile,
                                    pcmSampleRateHz = pcmCaptureProcessor?.sampleRateHz ?: 48_000,
                                    pcmChannelCount = pcmCaptureProcessor?.channelCount ?: 2,
                                    metadataEdit = config.metadataEdit,
                                    onProgress = { muxPct ->
                                        val mapped = 88 + ((muxPct * 11) / 100)
                                        val elapsed = (SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(1L)
                                        mainHandler.post {
                                            if (!isCancelled) {
                                                onProgress(
                                                    EnhancementProgressUpdate(
                                                        progressPercent = mapped.coerceIn(88, 99),
                                                        stageLabel = "Packaging MKV (${effectiveAudioCodec.label})...",
                                                        elapsedMs = elapsed,
                                                        estimatedRemainingMs = null,
                                                        thermalSnapshot = thermalMonitor.readSnapshot(
                                                            config.performanceMode,
                                                            config.autoThermalGuard,
                                                            config.powerSaveMode
                                                        )
                                                    )
                                                )
                                            }
                                        }
                                    }
                                )
                            }

                            runCatching { transformerOutputFile.delete() }
                            runCatching { tempPcmFile?.delete() }
                            activeTempStage1File = null
                            activeTempPcmFile = null

                            val mkvFile = muxOutcome.getOrThrow()
                            if (isCancelled || !mkvFile.exists() || mkvFile.length() <= 0L) {
                                runCatching { mkvFile.delete() }
                                if (!isCancelled) {
                                    mainHandler.post {
                                        onError(
                                            "MKV Packaging Failed",
                                            "Could not finalize the Matroska (.mkv) container output."
                                        )
                                    }
                                }
                                return@launch
                            }

                            mainHandler.post {
                                if (!isCancelled) {
                                    finishCompletedFile(
                                        outputFile = mkvFile,
                                        stageLabel = "Finalizing MKV (${effectiveAudioCodec.label})...",
                                        startElapsedMs = startElapsedMs,
                                        expectedW = expectedW,
                                        expectedH = expectedH,
                                        expectedDurationMs = expectedDurationMs,
                                        target = target,
                                        config = config.copy(
                                            exportContainerFormat = effectiveContainer,
                                            exportAudioCodec = effectiveAudioCodec
                                        ),
                                        onProgress = onProgress,
                                        onCompleted = onCompleted
                                    )
                                }
                            }
                        } catch (_: CancellationException) {
                            runCatching { transformerOutputFile.delete() }
                            runCatching { tempPcmFile?.delete() }
                            runCatching { finalOutputFile.delete() }
                        } catch (t: Throwable) {
                            runCatching { transformerOutputFile.delete() }
                            runCatching { tempPcmFile?.delete() }
                            runCatching { finalOutputFile.delete() }
                            if (!isCancelled) {
                                mainHandler.post {
                                    onError(
                                        "MKV Container Muxing Error",
                                        t.localizedMessage ?: "Failed while packaging Matroska (.mkv) output."
                                    )
                                }
                            }
                        }
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    stopProgressPolling()
                    activeTransformer = null
                    pcmCaptureProcessor?.closeCapture()
                    runCatching { transformerOutputFile.delete() }
                    runCatching { tempPcmFile?.delete() }
                    runCatching { finalOutputFile.delete() }
                    if (isCancelled) return

                    val isEncoderErr = exportException.errorCode == ExportException.ERROR_CODE_ENCODER_INIT_FAILED ||
                        exportException.errorCode == ExportException.ERROR_CODE_ENCODING_FAILED ||
                        exportException.errorCode == ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED
                    if (!safeEncoderFallback && isEncoderErr) {
                        // Retry once automatically with safe encoder defaults (no forced operatingRate, capped bitrate)
                        startEnhancementInternal(
                            source = source,
                            target = target,
                            config = config,
                            safeEncoderFallback = true,
                            onProgress = onProgress,
                            onCompleted = onCompleted,
                            onError = onError
                        )
                        return
                    }

                    val (title, message) = mapExportError(exportException, target)
                    onError(title, message)
                }
            }

            try {
                val effectiveVideoMime = appliedVideoCodec.mimeType
                val transformer = Transformer.Builder(context)
                    .setVideoMimeType(effectiveVideoMime)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(listener)
                    .build()

                activeTransformer = transformer
                val initialThermal = thermalMonitor.readSnapshot(
                    config.performanceMode,
                    config.autoThermalGuard,
                    config.powerSaveMode
                )
                onProgress(
                    EnhancementProgressUpdate(
                        progressPercent = 0,
                        stageLabel = "Initializing GPU Lanczos (${appliedVideoCodec.shortLabel} @ ${config.targetFrameRate.fps} FPS)...",
                        elapsedMs = 0L,
                        estimatedRemainingMs = null,
                        thermalSnapshot = initialThermal
                    )
                )

                transformer.start(editedMediaItem, transformerOutputFile.absolutePath)
                startProgressPolling(
                    transformer = transformer,
                    target = target,
                    config = config.copy(exportVideoCodec = appliedVideoCodec),
                    startElapsedMs = startElapsedMs,
                    isTwoStageMkv = effectiveContainer == ExportContainerFormat.MKV,
                    onProgress = onProgress
                )
            } catch (t: Throwable) {
                stopProgressPolling()
                activeTransformer = null
                pcmCaptureProcessor?.closeCapture()
                runCatching { transformerOutputFile.delete() }
                runCatching { tempPcmFile?.delete() }
                runCatching { finalOutputFile.delete() }
                onError(
                    "Enhancement Failed to Start",
                    t.localizedMessage ?: "Unable to initialize the on-device video enhancement pipeline."
                )
            }
        }
    }

    private fun finishCompletedFile(
        outputFile: File,
        stageLabel: String,
        startElapsedMs: Long,
        expectedW: Int,
        expectedH: Int,
        expectedDurationMs: Long,
        target: TargetResolution,
        config: EnhancementConfig,
        onProgress: (EnhancementProgressUpdate) -> Unit,
        onCompleted: (EnhancedVideoResult) -> Unit
    ) {
        val processingTimeMs = (SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(1L)
        val (actualW, actualH, actualDuration) = VideoMetadataExtractor.inspectOutputFile(outputFile)
        val finalW = if (actualW > 0) actualW else expectedW
        val finalH = if (actualH > 0) actualH else expectedH
        val finalDuration = if (actualDuration > 0L) actualDuration else expectedDurationMs

        onProgress(
            EnhancementProgressUpdate(
                progressPercent = 100,
                stageLabel = stageLabel,
                elapsedMs = processingTimeMs,
                estimatedRemainingMs = 0L,
                thermalSnapshot = thermalMonitor.readSnapshot(
                    config.performanceMode,
                    config.autoThermalGuard,
                    config.powerSaveMode
                )
            )
        )

        onCompleted(
            EnhancedVideoResult(
                outputFile = outputFile,
                outputUri = Uri.fromFile(outputFile),
                targetResolution = target,
                outputWidth = finalW,
                outputHeight = finalH,
                outputSizeBytes = outputFile.length(),
                durationMs = finalDuration,
                processingTimeMs = processingTimeMs,
                appliedConfig = config
            )
        )
    }

    suspend fun enhanceVideoSuspend(
        source: VideoMetadata,
        target: TargetResolution,
        config: EnhancementConfig,
        onProgress: (EnhancementProgressUpdate) -> Unit
    ): Result<EnhancedVideoResult> = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        startEnhancement(
            source = source,
            target = target,
            config = config,
            onProgress = onProgress,
            onCompleted = { result ->
                if (cont.isActive) {
                    cont.resumeWith(Result.success(Result.success(result)))
                }
            },
            onError = { title, details ->
                if (cont.isActive) {
                    cont.resumeWith(Result.success(Result.failure(IllegalStateException("$title: $details"))))
                }
            }
        )
    }

    fun cancel() {
        mainHandler.post {
            isCancelled = true
            cancelInternal(deleteOutput = true)
        }
    }

    fun release() {
        mainHandler.post {
            isCancelled = true
            cancelInternal(deleteOutput = false)
        }
    }

    private fun cancelInternal(deleteOutput: Boolean) {
        stopProgressPolling()
        activeCpuRamJob?.cancel()
        activeCpuRamJob = null
        activeMuxJob?.cancel()
        activeMuxJob = null
        runCatching { activeTransformer?.cancel() }
        activeTransformer = null
        if (deleteOutput) {
            runCatching { activeOutputFile?.delete() }
            runCatching { activeTempStage1File?.delete() }
            runCatching { activeTempPcmFile?.delete() }
            activeOutputFile = null
            activeTempStage1File = null
            activeTempPcmFile = null
        }
    }

    private fun startProgressPolling(
        transformer: Transformer,
        target: TargetResolution,
        config: EnhancementConfig,
        startElapsedMs: Long,
        isTwoStageMkv: Boolean,
        onProgress: (EnhancementProgressUpdate) -> Unit
    ) {
        stopProgressPolling()
        val progressHolder = ProgressHolder()
        val pollTask = object : Runnable {
            override fun run() {
                if (isCancelled || activeTransformer !== transformer) return
                val state = transformer.getProgress(progressHolder)
                val elapsedMs = (SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(1L)
                val thermal = thermalMonitor.readSnapshot(
                    config.performanceMode,
                    config.autoThermalGuard,
                    config.powerSaveMode
                )

                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val rawPct = progressHolder.progress.coerceIn(0, 99)
                    val pct = if (isTwoStageMkv) {
                        ((rawPct * 88) / 100).coerceIn(1, 88)
                    } else {
                        rawPct
                    }
                    val etaMs = if (pct >= 3) {
                        val totalEstimated = (elapsedMs.toDouble() / pct.toDouble()) * 100.0
                        (totalEstimated - elapsedMs).toLong().coerceAtLeast(1000L)
                    } else {
                        null
                    }
                    onProgress(
                        EnhancementProgressUpdate(
                            progressPercent = pct,
                            stageLabel = stageLabelFor(
                                progress = pct,
                                target = target,
                                thermal = thermal,
                                powerSaveMode = config.powerSaveMode,
                                deshakeActive = config.stabilizationMode != com.example.model.StabilizationMode.OFF,
                                deblurActive = config.deblurMode != com.example.model.DeblurMode.OFF,
                                temporalDenoiseActive = config.effectiveTemporalDenoise > 0.005f,
                                speedLabel = if (config.hasSpeedEdits) {
                                    EnhancementConfig.formatSpeedLabel(config.effectivePlaybackSpeed)
                                } else null,
                                audioEnhanceActive = config.preserveAudio &&
                                    (config.audioDenoise != com.example.model.AudioDenoiseMode.OFF ||
                                        config.vocalClarity != com.example.model.VocalClarityMode.OFF ||
                                        config.audioNormalization != com.example.model.AudioNormalizationMode.OFF ||
                                        kotlin.math.abs(config.audioGainDb) >= 0.05f),
                                containerLabel = config.effectiveExportContainer().label,
                                audioCodecLabel = config.exportAudioCodec.label,
                                videoCodecLabel = config.effectiveExportVideoCodec().shortLabel,
                                hardwareLabel = config.hardwareMode.shortLabel,
                                targetFps = config.targetFrameRate.fps
                            ),
                            elapsedMs = elapsedMs,
                            estimatedRemainingMs = etaMs,
                            thermalSnapshot = thermal
                        )
                    )
                } else if (state == Transformer.PROGRESS_STATE_WAITING_FOR_AVAILABILITY) {
                    onProgress(
                        EnhancementProgressUpdate(
                            progressPercent = 1,
                            stageLabel = "Preparing ${config.hardwareMode.shortLabel} decoder & ${config.targetFrameRate.fps} FPS shaders...",
                            elapsedMs = elapsedMs,
                            estimatedRemainingMs = null,
                            thermalSnapshot = thermal
                        )
                    )
                }

                if (state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    mainHandler.postDelayed(this, PROGRESS_POLL_INTERVAL_MS)
                }
            }
        }
        progressRunnable = pollTask
        mainHandler.postDelayed(pollTask, PROGRESS_POLL_INTERVAL_MS)
    }

    private fun stopProgressPolling() {
        progressRunnable?.let { mainHandler.removeCallbacks(it) }
        progressRunnable = null
    }

    private fun stageLabelFor(
        progress: Int,
        target: TargetResolution,
        thermal: ThermalSnapshot,
        powerSaveMode: Boolean,
        deshakeActive: Boolean,
        deblurActive: Boolean,
        temporalDenoiseActive: Boolean,
        speedLabel: String?,
        audioEnhanceActive: Boolean,
        containerLabel: String,
        audioCodecLabel: String,
        videoCodecLabel: String,
        hardwareLabel: String,
        targetFps: Int
    ): String {
        if (thermal.activeCooldownMs >= 40L && !powerSaveMode) {
            return "Thermal protection pacing $hardwareLabel frames to cool device..."
        }
        if (powerSaveMode && thermal.activeCooldownMs >= 60L) {
            return "Power Save + Thermal Guard cooling device..."
        }
        val label = if (target == TargetResolution.RES_4K) "4K UHD" else "2K QHD"
        val powerTag = if (powerSaveMode) " (Power Save)" else ""
        return when {
            progress < 8 -> when {
                speedLabel != null -> "Initializing ${speedLabel} time-stretch & $hardwareLabel @ ${targetFps}fps$powerTag..."
                deshakeActive && deblurActive -> "Initializing Deshake, Motion De-Blur & $hardwareLabel$powerTag..."
                deshakeActive -> "Initializing Deshake stabilizer & $hardwareLabel$powerTag..."
                deblurActive -> "Initializing Motion De-Blur & $hardwareLabel shader$powerTag..."
                temporalDenoiseActive -> "Initializing AI temporal denoise & $hardwareLabel$powerTag..."
                else -> "Initializing $hardwareLabel Lanczos @ ${targetFps}fps$powerTag..."
            }
            progress < 35 -> when {
                speedLabel != null -> "Time-stretching (${speedLabel}) & upscaling to $label @ ${targetFps}fps$powerTag..."
                deshakeActive -> "Stabilizing jitter & upscaling frames to $label$powerTag..."
                else -> "Upscaling to $label @ ${targetFps}fps on $hardwareLabel$powerTag..."
            }
            progress < 75 -> when {
                temporalDenoiseActive -> "AI temporal denoising low-light grain & sharpening (${targetFps}fps)..."
                deblurActive -> "De-blurring motion smear, denoising & sharpening (${targetFps}fps)..."
                else -> "Applying denoise, sharpening & grading @ ${targetFps}fps..."
            }
            progress < 90 -> when {
                audioEnhanceActive && speedLabel != null ->
                    "Denoising vocals & encoding ${speedLabel} $audioCodecLabel audio..."
                audioEnhanceActive ->
                    "Denoising multi-band & clarifying vocal $audioCodecLabel audio..."
                speedLabel != null ->
                    "Encoding $videoCodecLabel (${targetFps}fps) & ${speedLabel} $audioCodecLabel audio..."
                else ->
                    "Encoding $videoCodecLabel (${targetFps}fps) & $audioCodecLabel audio..."
            }
            else -> "Muxing & finalizing $containerLabel (${targetFps}fps)..."
        }
    }

    private fun mapExportError(
        exception: ExportException,
        target: TargetResolution
    ): Pair<String, String> {
        val codeName = exception.errorCodeName
        return when (exception.errorCode) {
            ExportException.ERROR_CODE_ENCODER_INIT_FAILED,
            ExportException.ERROR_CODE_ENCODING_FAILED,
            ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED -> {
                if (target == TargetResolution.RES_4K) {
                    "4K Hardware Encoder Limit Reached" to
                        "This device's H.264 video encoder could not encode at 4K UHD ($codeName). Try enhancing to 2K QHD or lowering Export Quality to Balanced."
                } else {
                    "Video Encoder Error" to
                        "The device encoder failed to process this video ($codeName). Try selecting Balanced quality or a shorter clip."
                }
            }
            ExportException.ERROR_CODE_DECODER_INIT_FAILED,
            ExportException.ERROR_CODE_DECODING_FAILED,
            ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> {
                "Unsupported Source Codec" to
                    "This video's internal codec could not be decoded on this device ($codeName). Try a standard H.264/VP9 MP4, MOV, or WebM video."
            }
            ExportException.ERROR_CODE_IO_FILE_NOT_FOUND,
            ExportException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            ExportException.ERROR_CODE_IO_UNSPECIFIED -> {
                "File Read / Storage Error" to
                    "Unable to read the source video or write the enhanced MP4 ($codeName). Check free storage space and try again."
            }
            ExportException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED -> {
                "GPU Filter Pipeline Error" to
                    "OpenGL filter processing failed on this device ($codeName). Try toggling Lanczos off or selecting 2K QHD."
            }
            ExportException.ERROR_CODE_MUXING_FAILED -> {
                "MP4 Container Muxing Error" to
                    "Could not finalize the MP4 output file ($codeName). Verify free device storage and retry."
            }
            else -> {
                "Video Enhancement Failed" to
                    (exception.localizedMessage ?: "Processing stopped unexpectedly ($codeName).")
            }
        }
    }

    companion object {
        const val EXPORT_DIR_NAME = "enhanced_history"
        private const val PROGRESS_POLL_INTERVAL_MS = 200L

        /**
         * Probes regular on-device MediaCodec encoders to verify whether the given MIME type
         * (e.g., video/hevc or video/avc) supports encoding at the requested output dimensions.
         */
        fun isVideoEncoderSupported(mimeType: String, width: Int, height: Int): Boolean {
            return try {
                val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
                val safeW = width.coerceAtLeast(2)
                val safeH = height.coerceAtLeast(2)
                codecList.codecInfos.any { info ->
                    if (!info.isEncoder) return@any false
                    val typeMatch = info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
                    if (!typeMatch) return@any false
                    val caps = runCatching { info.getCapabilitiesForType(mimeType) }.getOrNull()
                        ?: return@any false
                    val videoCaps = caps.videoCapabilities ?: return@any false
                    videoCaps.isSizeSupported(safeW, safeH) || videoCaps.isSizeSupported(safeH, safeW)
                }
            } catch (_: Throwable) {
                false
            }
        }
    }
}
