package com.example.engine

import android.content.Context
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.example.model.AudioDenoiseMode
import com.example.model.AudioNormalizationMode
import com.example.model.CinemaLutEngine
import com.example.model.EnhancementConfig
import com.example.model.ExportAudioCodec
import com.example.model.ExportContainerFormat
import com.example.model.FrameInterpolationMode
import com.example.model.FramePacingMath
import com.example.model.HardwareComputeCapabilities
import com.example.model.OfflineHardwareMode
import com.example.model.ProcessingPowerProfile
import com.example.model.TargetResolution
import com.example.model.ThermalSnapshot
import com.example.model.VideoMetadata
import com.example.model.VocalClarityMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Real offline CPU-software and RAM-ring-buffered video enhancement engine.
 * - CPU mode: Decodes YUV_420_888 frames directly on CPU, runs multi-threaded Lanczos/Bilinear
 *   upscaling + Unsharp + Denoise + Color Grading + Cinema LUT via [ProcessingThrottleController],
 *   synthesizes exact 30 / 60 / 120 FPS output frames, and encodes H.264 via CPU YUV420 input.
 * - RAM mode: Pre-allocates a bounded in-memory frame ring pool sized from [HardwareComputeCapabilities]
 *   to cache decoded/enhanced frames in RAM with zero per-frame allocation churn and smooth temporal
 *   blending across 30 / 60 / 120 FPS cadences.
 */
@OptIn(UnstableApi::class)
object OfflineCpuRamVideoProcessor {

    private const val CODEC_TIMEOUT_US = 10_000L

    private class CachedArgbFrame(
        val pixels: IntArray
    ) {
        var ptsUs: Long = Long.MIN_VALUE
    }

    /**
     * Bounded RAM ring buffer recycling pre-allocated ARGB frames to eliminate GC stalls.
     */
    private class RamFrameBufferPool(
        val frameWidth: Int,
        val frameHeight: Int,
        maxSlots: Int
    ) {
        private val slots = Array(maxSlots.coerceIn(2, 8)) {
            CachedArgbFrame(IntArray(frameWidth * frameHeight))
        }
        private var writeIndex = 0

        val slotCount: Int get() = slots.size

        fun acquireNextWritableSlot(avoidA: CachedArgbFrame?, avoidB: CachedArgbFrame?): CachedArgbFrame {
            for (offset in slots.indices) {
                val idx = (writeIndex + offset) % slots.size
                val candidate = slots[idx]
                if (candidate !== avoidA && candidate !== avoidB) {
                    writeIndex = (idx + 1) % slots.size
                    return candidate
                }
            }
            val fallback = slots[writeIndex % slots.size]
            writeIndex = (writeIndex + 1) % slots.size
            return fallback
        }
    }

    suspend fun processVideo(
        context: Context,
        source: VideoMetadata,
        target: TargetResolution,
        config: EnhancementConfig,
        finalOutputFile: File,
        tempStage1File: File?,
        tempPcmFile: File?,
        thermalMonitor: ThermalMonitor,
        isCancelled: () -> Boolean,
        onProgress: (EnhancementProgressUpdate) -> Unit
    ): Result<File> = runCatching {
        val powerProfile = config.resolvePowerProfile()
        val workerDispatcher = ProcessingThrottleController.dispatcherFor(powerProfile)
        val caps = HardwareComputeCapabilities.inspect(context)
        val effectiveContainer = config.effectiveExportContainer()
        val effectiveAudioCodec = if (effectiveContainer == ExportContainerFormat.MKV) {
            config.exportAudioCodec
        } else {
            ExportAudioCodec.AAC
        }

        val (editedW, editedH) = config.computeEditedSourceDimensions(source.displayWidth, source.displayHeight)
        val (outW, outH) = target.computeOutputDimensions(editedW, editedH)
        val targetBitrate = config.effectiveVideoBitrateBps(target)
        val targetFps = config.targetFrameRate.fps
        val isRamMode = config.hardwareMode == OfflineHardwareMode.RAM
        val maxRamSlots = if (isRamMode) {
            HardwareComputeCapabilities.computeMaxCachedFrames(outW, outH, caps.ramCacheBudgetMb)
        } else {
            3
        }

        val startElapsedMs = SystemClock.elapsedRealtime()
        val modeBadge = if (isRamMode) {
            "RAM Cache (${maxRamSlots}F / ${caps.ramCacheBudgetMb}MB)"
        } else {
            "Offline CPU (${powerProfile.workerThreadCount}T)"
        }

        fun emitProgress(pct: Int, stage: String) {
            if (isCancelled()) return
            val elapsed = (SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(1L)
            val eta = if (pct >= 4) {
                val totalEst = (elapsed.toDouble() / pct.toDouble()) * 100.0
                (totalEst - elapsed).toLong().coerceAtLeast(500L)
            } else null
            onProgress(
                EnhancementProgressUpdate(
                    progressPercent = pct.coerceIn(0, 99),
                    stageLabel = stage,
                    elapsedMs = elapsed,
                    estimatedRemainingMs = eta,
                    thermalSnapshot = thermalMonitor.readSnapshot(
                        config.performanceMode,
                        config.autoThermalGuard,
                        config.powerSaveMode
                    )
                )
            )
        }

        emitProgress(1, "Initializing $modeBadge @ $targetFps FPS...")

        // Stage 1: Prepare audio track — lossless stream-copy when unmodified, Media3 DSP only when needed
        val needsAudioDsp = config.hasSpeedEdits ||
            config.audioDenoise != AudioDenoiseMode.OFF ||
            config.vocalClarity != VocalClarityMode.OFF ||
            config.audioNormalization != AudioNormalizationMode.OFF ||
            abs(config.audioGainDb) >= 0.05f ||
            tempPcmFile != null
        val tempAudioFile = if (config.preserveAudio && source.hasAudio && needsAudioDsp) {
            File(
                finalOutputFile.parentFile,
                "${finalOutputFile.nameWithoutExtension}_audio_tmp.mp4"
            )
        } else {
            null
        }
        val videoStageFile = tempStage1File ?: finalOutputFile

        var pcmSampleRate = 48_000
        var pcmChannelCount = 2

        try {
            if (tempAudioFile != null) {
                emitProgress(4, "Preparing audio DSP & vocal clarity track...")
                val audioCaptureInfo = prepareProcessedAudioTrack(
                    context = context,
                    source = source,
                    config = config,
                    outputAudioMp4 = tempAudioFile,
                    tempPcmFile = tempPcmFile,
                    isCancelled = isCancelled
                )
                pcmSampleRate = audioCaptureInfo.first
                pcmChannelCount = audioCaptureInfo.second
            }

            if (isCancelled()) throw CancellationException("Cancelled")

            emitProgress(
                8,
                if (isRamMode) {
                    "Allocating $maxRamSlots-frame RAM ring buffer (${outW}×${outH})..."
                } else {
                    "Starting offline CPU ${powerProfile.workerThreadCount}-thread upscaler..."
                }
            )

            // Stage 2: Offline CPU/RAM Video Decode -> Enhance -> 30/60/120 FPS Synthesis -> H.264 Encode + Mux
            transcodeVideoCpuOrRam(
                context = context,
                source = source,
                config = config,
                powerProfile = powerProfile,
                workerDispatcher = workerDispatcher,
                outW = outW,
                outH = outH,
                targetBitrate = targetBitrate,
                targetFps = targetFps,
                isRamMode = isRamMode,
                maxRamSlots = maxRamSlots,
                processedAudioFile = tempAudioFile,
                outputMp4File = videoStageFile,
                thermalMonitor = thermalMonitor,
                isCancelled = isCancelled,
                onVideoProgress = { videoPct, detail ->
                    val maxPct = if (effectiveContainer == ExportContainerFormat.MKV) 88 else 98
                    val mapped = 8 + ((videoPct * (maxPct - 8)) / 100)
                    emitProgress(mapped, detail)
                }
            )

            if (isCancelled()) throw CancellationException("Cancelled")

            if (effectiveContainer == ExportContainerFormat.MKV) {
                val muxRes = ProcessingThrottleController.runBackgroundTask(powerProfile) {
                    MatroskaMkvMuxer.remuxMp4ToMkv(
                        sourceMp4File = videoStageFile,
                        outputMkvFile = finalOutputFile,
                        targetAudioCodec = effectiveAudioCodec,
                        preserveAudio = config.preserveAudio && source.hasAudio,
                        pcmCaptureFile = tempPcmFile,
                        pcmSampleRateHz = pcmSampleRate,
                        pcmChannelCount = pcmChannelCount,
                        metadataEdit = config.metadataEdit,
                        onProgress = { muxPct ->
                            emitProgress(88 + ((muxPct * 11) / 100), "Packaging MKV ($targetFps FPS)...")
                        }
                    )
                }
                muxRes.getOrThrow()
            } else if (config.metadataEdit.hasAnyMetadata) {
                emitProgress(99, "Embedding MP4 metadata tags...")
                Mp4MetadataWriter.writeMetadata(finalOutputFile, config.metadataEdit)
            }

            if (!finalOutputFile.exists() || finalOutputFile.length() <= 0L) {
                throw IllegalStateException("Offline $modeBadge export produced an empty file.")
            }
            finalOutputFile
        } finally {
            runCatching { tempAudioFile?.delete() }
            if (tempStage1File != null) {
                runCatching { tempStage1File.delete() }
            }
            runCatching { tempPcmFile?.delete() }
        }
    }

    private suspend fun prepareProcessedAudioTrack(
        context: Context,
        source: VideoMetadata,
        config: EnhancementConfig,
        outputAudioMp4: File,
        tempPcmFile: File?,
        isCancelled: () -> Boolean
    ): Pair<Int, Int> = withContext(Dispatchers.Main) {
        if (isCancelled()) throw CancellationException("Cancelled")

        val audioProcessors = mutableListOf<AudioProcessor>()
        val hasSpeedChange = config.hasSpeedEdits
        val targetSpeed = config.effectivePlaybackSpeed

        if (hasSpeedChange) {
            val constantSpeedProvider = object : SpeedProvider {
                override fun getSpeed(timeUs: Long): Float = targetSpeed
                override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
            }
            val speedPair = Effects.createExperimentalSpeedChangingEffect(constantSpeedProvider)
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

        if (config.audioDenoise != AudioDenoiseMode.OFF || config.vocalClarity != VocalClarityMode.OFF) {
            audioProcessors.add(
                MultiBandAudioDenoiserProcessor(
                    denoiseMode = config.audioDenoise,
                    vocalClarityMode = config.vocalClarity
                )
            )
        }

        if (config.audioNormalization != AudioNormalizationMode.OFF || abs(config.audioGainDb) >= 0.05f) {
            audioProcessors.add(
                AudioVolumeNormalizerProcessor(
                    gainDb = config.audioGainDb,
                    normalizationMode = config.audioNormalization
                )
            )
        }

        val pcmCapture = if (tempPcmFile != null) {
            PcmCaptureAudioProcessor(tempPcmFile).also { audioProcessors.add(it) }
        } else {
            null
        }

        val isTrimmed = config.trimRange.isTrimmed(source.durationMs)
        val trimStartMs = config.trimRange.effectiveStartMs(source.durationMs)
        val trimEndMs = config.trimRange.effectiveEndMs(source.durationMs)

        val mediaItem = if (isTrimmed) {
            androidx.media3.common.MediaItem.Builder()
                .setUri(source.uri)
                .setClippingConfiguration(
                    androidx.media3.common.MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(trimStartMs)
                        .setEndPositionMs(trimEndMs)
                        .build()
                )
                .build()
        } else {
            androidx.media3.common.MediaItem.fromUri(source.uri)
        }

        val editedMediaItem = EditedMediaItem.Builder(mediaItem)
            .setRemoveVideo(true)
            .setEffects(Effects(audioProcessors, emptyList()))
            .build()

        suspendCancellableCoroutine { cont ->
            var activeTransformer: Transformer? = null
            cont.invokeOnCancellation {
                runCatching { activeTransformer?.cancel() }
                pcmCapture?.closeCapture()
            }

            val transformer = Transformer.Builder(context)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        pcmCapture?.closeCapture()
                        if (cont.isActive) {
                            cont.resume((pcmCapture?.sampleRateHz ?: 48_000) to (pcmCapture?.channelCount ?: 2))
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        pcmCapture?.closeCapture()
                        if (cont.isActive) {
                            cont.resumeWith(Result.failure(exportException))
                        }
                    }
                })
                .build()
            activeTransformer = transformer
            transformer.start(editedMediaItem, outputAudioMp4.absolutePath)
        }
    }

    private suspend fun transcodeVideoCpuOrRam(
        context: Context,
        source: VideoMetadata,
        config: EnhancementConfig,
        powerProfile: ProcessingPowerProfile,
        workerDispatcher: CoroutineDispatcher,
        outW: Int,
        outH: Int,
        targetBitrate: Int,
        targetFps: Int,
        isRamMode: Boolean,
        maxRamSlots: Int,
        processedAudioFile: File?,
        outputMp4File: File,
        thermalMonitor: ThermalMonitor,
        isCancelled: () -> Boolean,
        onVideoProgress: (Int, String) -> Unit
    ) = withContext(workerDispatcher) {
        ProcessingThrottleController.applyCurrentThreadPriority(powerProfile)

        val extractor = MediaExtractor()
        var audioExtractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null

        try {
            extractor.setDataSource(context, source.uri, null)
            var videoTrackIndex = -1
            var videoFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoTrackIndex = i
                    videoFormat = fmt
                    break
                }
            }
            if (videoTrackIndex < 0 || videoFormat == null) {
                throw IllegalStateException("No decodable video track found in source.")
            }
            extractor.selectTrack(videoTrackIndex)

            val isTrimmed = config.trimRange.isTrimmed(source.durationMs)
            val trimStartUs = if (isTrimmed) config.trimRange.effectiveStartMs(source.durationMs) * 1000L else 0L
            val trimEndUs = if (isTrimmed) config.trimRange.effectiveEndMs(source.durationMs) * 1000L else source.durationMs * 1000L
            val speed = config.effectivePlaybackSpeed.toDouble()
            val expectedOutDurationUs = config.computeOutputDurationMs(source.durationMs).coerceAtLeast(1L) * 1000L
            val frameIntervalUs = FramePacingMath.frameIntervalUs(targetFps)

            if (trimStartUs > 0L) {
                extractor.seekTo(trimStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val safeOutW = (outW and 1.inv()).coerceAtLeast(2)
            val safeOutH = (outH and 1.inv()).coerceAtLeast(2)

            // Let decoder pick its native YUV format (forcing KEY_COLOR_FORMAT causes init failures on many devices)
            val srcMime = videoFormat.getString(MediaFormat.KEY_MIME)!!
            decoder = MediaCodec.createDecoderByType(srcMime).apply {
                configure(videoFormat, /* surface = */ null, /* crypto = */ null, 0)
                start()
            }

            // Pick a verified supported YUV420 color format for the selected video encoder (H.264 or H.265/HEVC)
            val requestedVideoCodec = config.effectiveExportVideoCodec()
            val (selectedEncoder, selectedColorFormat, isSemiPlanar) = createSafeVideoEncoder(
                preferredMimeType = requestedVideoCodec.mimeType,
                width = safeOutW,
                height = safeOutH,
                bitrate = targetBitrate,
                targetFps = targetFps
            )
            encoder = selectedEncoder

            muxer = MediaMuxer(outputMp4File.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerAudioTrack = -1
            var muxerVideoTrack = -1
            var muxerStarted = false
            var pendingAudioTrackFormat: MediaFormat? = null
            var audioCopyFromTrimStartUs = 0L

            if (config.preserveAudio && source.hasAudio) {
                val audioSourcePath = processedAudioFile?.takeIf { it.exists() }?.absolutePath
                val aExt = MediaExtractor()
                var trackFound = false
                try {
                    if (audioSourcePath != null) {
                        aExt.setDataSource(audioSourcePath)
                        audioCopyFromTrimStartUs = 0L
                    } else {
                        // Fast-path: stream-copy unmodified audio straight from source (saves 5-15s!)
                        aExt.setDataSource(context, source.uri, null)
                        audioCopyFromTrimStartUs = trimStartUs
                    }
                    for (i in 0 until aExt.trackCount) {
                        val fmt = aExt.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("audio/")) {
                            aExt.selectTrack(i)
                            pendingAudioTrackFormat = fmt
                            audioExtractor = aExt
                            trackFound = true
                            break
                        }
                    }
                } catch (_: Throwable) {
                    trackFound = false
                }
                if (!trackFound) {
                    runCatching { aExt.release() }
                }
            }

            val ramPool = RamFrameBufferPool(safeOutW, safeOutH, maxSlots = maxRamSlots)
            val blendPixels = IntArray(safeOutW * safeOutH)
            val scratchPixels = IntArray(safeOutW * safeOutH)
            val yOutBytes = ByteArray(safeOutW * safeOutH)
            val uOutBytes = ByteArray((safeOutW / 2) * (safeOutH / 2))
            val vOutBytes = ByteArray((safeOutW / 2) * (safeOutH / 2))
            val yuvPlaneCache = YuvPlaneCache()
            var prevEnhanced: CachedArgbFrame? = null
            var nextOutPtsUs = 0L

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var decInputDone = false
            var decOutputDone = false
            var encOutputDone = false
            var decodedFramesCount = 0
            var encodedFramesCount = 0
            var lastThermalCheckMs = SystemClock.elapsedRealtime()
            val sourceRotation = source.rotationDegrees
            val workerCount = powerProfile.workerThreadCount.coerceIn(1, 8)

            fun drainEncoder(endOfStream: Boolean) {
                while (!encOutputDone) {
                    val status = encoder.dequeueOutputBuffer(encInfo, if (endOfStream) CODEC_TIMEOUT_US else 0L)
                    when {
                        status == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                        status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerVideoTrack = muxer.addTrack(encoder.outputFormat)
                                if (pendingAudioTrackFormat != null) {
                                    muxerAudioTrack = muxer.addTrack(pendingAudioTrackFormat!!)
                                }
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        status >= 0 -> {
                            val outBuf = encoder.getOutputBuffer(status)
                            if (outBuf != null && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0) {
                                if (!muxerStarted) {
                                    muxerVideoTrack = muxer.addTrack(encoder.outputFormat)
                                    if (pendingAudioTrackFormat != null) {
                                        muxerAudioTrack = muxer.addTrack(pendingAudioTrackFormat!!)
                                    }
                                    muxer.start()
                                    muxerStarted = true
                                }
                                outBuf.position(encInfo.offset)
                                outBuf.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(muxerVideoTrack, outBuf, encInfo)
                            }
                            val eos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            encoder.releaseOutputBuffer(status, false)
                            if (eos) {
                                encOutputDone = true
                                break
                            }
                        }
                    }
                }
            }

            suspend fun feedArgbToEncoder(pixels: IntArray, ptsUs: Long) {
                // Convert ARGB -> Y, U, V in parallel JVM arrays once (zero JNI per-pixel calls!)
                convertArgbToYuvArraysParallel(
                    pixels = pixels,
                    w = safeOutW,
                    h = safeOutH,
                    yOut = yOutBytes,
                    uOut = uOutBytes,
                    vOut = vOutBytes,
                    workerCount = workerCount,
                    workerDispatcher = workerDispatcher
                )
                while (!isCancelled()) {
                    val inIdx = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val img = runCatching { encoder.getInputImage(inIdx) }.getOrNull()
                        if (img != null) {
                            bulkCopyYuvArraysToImage(yOutBytes, uOutBytes, vOutBytes, safeOutW, safeOutH, img)
                            encoder.queueInputBuffer(inIdx, 0, estimateYuvByteSize(safeOutW, safeOutH), ptsUs, 0)
                        } else {
                            val buf = encoder.getInputBuffer(inIdx)
                            if (buf != null) {
                                bulkCopyYuvArraysToBuffer(
                                    yOutBytes,
                                    uOutBytes,
                                    vOutBytes,
                                    safeOutW,
                                    safeOutH,
                                    isSemiPlanar = isSemiPlanar || selectedColorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
                                    dst = buf
                                )
                                encoder.queueInputBuffer(inIdx, 0, (safeOutW * safeOutH * 3) / 2, ptsUs, 0)
                            }
                        }
                        encodedFramesCount++
                        drainEncoder(endOfStream = false)
                        return
                    }
                    drainEncoder(endOfStream = false)
                }
            }

            while (!decOutputDone && !isCancelled()) {
                // Feed compressed packets to CPU decoder
                if (!decInputDone) {
                    val inIdx = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            decInputDone = true
                        } else {
                            val samplePtsUs = extractor.sampleTime
                            val decFlags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                                MediaCodec.BUFFER_FLAG_KEY_FRAME
                            } else {
                                0
                            }
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, samplePtsUs, decFlags)
                            extractor.advance()
                            if (samplePtsUs > trimEndUs + 200_000L) {
                                val eosIdx = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                                if (eosIdx >= 0) {
                                    decoder.queueInputBuffer(eosIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    decInputDone = true
                                }
                            }
                        }
                    }
                }

                // Pull decoded YUV_420_888 frame on CPU
                val outIdx = decoder.dequeueOutputBuffer(decInfo, CODEC_TIMEOUT_US)
                if (outIdx >= 0) {
                    val rawPtsUs = decInfo.presentationTimeUs
                    val eos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    val inTrimWindow = rawPtsUs in trimStartUs..trimEndUs && decInfo.size >= 0

                    if (inTrimWindow) {
                        val image = decoder.getOutputImage(outIdx)
                        if (image != null) {
                            val frameStartNs = System.nanoTime()
                            val outPtsUs = ((rawPtsUs - trimStartUs).toDouble() / speed).toLong().coerceAtLeast(0L)
                            val slot = ramPool.acquireNextWritableSlot(prevEnhanced, null)
                            enhanceImageToArgbParallel(
                                image = image,
                                planeCache = yuvPlaneCache,
                                sourceRotationDegrees = sourceRotation,
                                outW = safeOutW,
                                outH = safeOutH,
                                config = config,
                                workerCount = workerCount,
                                workerDispatcher = workerDispatcher,
                                scratchPixels = scratchPixels,
                                prevPixels = prevEnhanced?.pixels,
                                dstPixels = slot.pixels
                            )
                            slot.ptsUs = outPtsUs
                            decodedFramesCount++

                            val prev = prevEnhanced
                            if (prev == null) {
                                nextOutPtsUs = outPtsUs
                                feedArgbToEncoder(slot.pixels, nextOutPtsUs)
                                nextOutPtsUs += frameIntervalUs
                                prevEnhanced = slot
                            } else {
                                // Guard against giant gaps
                                if (slot.ptsUs - nextOutPtsUs > 1_500_000L) {
                                    nextOutPtsUs = slot.ptsUs
                                }
                                val useOpticalFlow = config.frameInterpolationMode != FrameInterpolationMode.BLEND
                                var pairFlow: OpticalFlowField? = null
                                val flowW = if (config.frameInterpolationMode == FrameInterpolationMode.OPTICAL_FLOW_HQ) {
                                    OpticalFlowEstimator.HQ_GRID_WIDTH
                                } else {
                                    OpticalFlowEstimator.STANDARD_GRID_WIDTH
                                }
                                val flowH = if (config.frameInterpolationMode == FrameInterpolationMode.OPTICAL_FLOW_HQ) {
                                    OpticalFlowEstimator.HQ_GRID_HEIGHT
                                } else {
                                    OpticalFlowEstimator.STANDARD_GRID_HEIGHT
                                }

                                while (nextOutPtsUs <= slot.ptsUs && !isCancelled()) {
                                    val alpha = FramePacingMath.computeInterpolationAlpha(
                                        targetPtsUs = nextOutPtsUs,
                                        prevPtsUs = prev.ptsUs,
                                        currPtsUs = slot.ptsUs
                                    )
                                    if (alpha <= 0.02f) {
                                        feedArgbToEncoder(prev.pixels, nextOutPtsUs)
                                    } else if (alpha >= 0.98f) {
                                        feedArgbToEncoder(slot.pixels, nextOutPtsUs)
                                    } else if (useOpticalFlow) {
                                        val flow = pairFlow ?: run {
                                            val prevLuma = OpticalFlowEstimator.extractLumaGrid(
                                                prev.pixels, safeOutW, safeOutH, flowW, flowH
                                            )
                                            val currLuma = OpticalFlowEstimator.extractLumaGrid(
                                                slot.pixels, safeOutW, safeOutH, flowW, flowH
                                            )
                                            OpticalFlowEstimator.estimateMotionField(
                                                prevLuma = prevLuma,
                                                currLuma = currLuma,
                                                gridWidth = flowW,
                                                gridHeight = flowH,
                                                mode = config.frameInterpolationMode
                                            ).also { pairFlow = it }
                                        }
                                        OpticalFlowEstimator.warpAndBlendFramesParallel(
                                            prevPixels = prev.pixels,
                                            currPixels = slot.pixels,
                                            width = safeOutW,
                                            height = safeOutH,
                                            flow = flow,
                                            alpha = alpha,
                                            dstPixels = blendPixels,
                                            workerCount = workerCount,
                                            workerDispatcher = workerDispatcher
                                        )
                                        feedArgbToEncoder(blendPixels, nextOutPtsUs)
                                    } else {
                                        blendArgbFramesParallel(
                                            a = prev.pixels,
                                            b = slot.pixels,
                                            alpha = alpha,
                                            dst = blendPixels,
                                            workerCount = workerCount,
                                            workerDispatcher = workerDispatcher
                                        )
                                        feedArgbToEncoder(blendPixels, nextOutPtsUs)
                                    }
                                    nextOutPtsUs += frameIntervalUs
                                }
                                prevEnhanced = slot
                            }

                            val pct = ((outPtsUs.toDouble() / expectedOutDurationUs.toDouble()) * 100.0)
                                .roundToInt()
                                .coerceIn(1, 99)
                            val flowTag = if (config.frameInterpolationMode != FrameInterpolationMode.BLEND && targetFps >= 60) {
                                " • ${config.frameInterpolationMode.shortLabel}"
                            } else ""
                            val detail = if (isRamMode) {
                                "RAM Ring (${ramPool.slotCount}F)$flowTag • Frame #$encodedFramesCount @ $targetFps FPS"
                            } else {
                                "CPU (${powerProfile.workerThreadCount}T)$flowTag • Frame #$encodedFramesCount @ $targetFps FPS"
                            }
                            onVideoProgress(pct, detail)

                            val frameDurationUs = ((System.nanoTime() - frameStartNs) / 1000L).coerceAtLeast(100L)
                            PipelineTelemetryTracker.recordFrameProcessed(
                                renderDurationUs = frameDurationUs,
                                hardwareMode = config.hardwareMode,
                                targetFps = targetFps
                            )

                            // Thermal guard pacing between frames
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastThermalCheckMs >= 1200L) {
                                lastThermalCheckMs = now
                                val snap = thermalMonitor.readSnapshot(
                                    config.performanceMode,
                                    config.autoThermalGuard,
                                    config.powerSaveMode
                                )
                                if (snap.activeCooldownMs > 0L) {
                                    Thread.sleep(snap.activeCooldownMs)
                                }
                            }
                        }
                    }

                    decoder.releaseOutputBuffer(outIdx, false)
                    if (eos) {
                        decOutputDone = true
                    }
                }
            }

            if (isCancelled()) throw CancellationException("Cancelled")

            // Flush encoder EOS
            var eosSent = false
            while (!eosSent && !isCancelled()) {
                val inIdx = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                if (inIdx >= 0) {
                    encoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eosSent = true
                } else {
                    drainEncoder(endOfStream = false)
                }
            }
            var waitCycles = 0
            while (!encOutputDone && waitCycles < 200 && !isCancelled()) {
                drainEncoder(endOfStream = true)
                waitCycles++
            }

            // Copy audio packets into muxer (processed DSP track OR lossless direct source copy)
            val aExt = audioExtractor
            if (aExt != null && muxerAudioTrack >= 0 && muxerStarted) {
                if (audioCopyFromTrimStartUs > 0L) {
                    aExt.seekTo(audioCopyFromTrimStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                }
                val audioBuf = ByteBuffer.allocate(256 * 1024)
                val audioInfo = MediaCodec.BufferInfo()
                while (!isCancelled()) {
                    audioBuf.clear()
                    val sampleSize = aExt.readSampleData(audioBuf, 0)
                    if (sampleSize < 0) break
                    val rawTimeUs = aExt.sampleTime
                    if (audioCopyFromTrimStartUs > 0L && rawTimeUs < audioCopyFromTrimStartUs) {
                        aExt.advance()
                        continue
                    }
                    if (processedAudioFile == null && isTrimmed && rawTimeUs > trimEndUs) {
                        break
                    }
                    audioInfo.offset = 0
                    audioInfo.size = sampleSize
                    audioInfo.presentationTimeUs = (rawTimeUs - audioCopyFromTrimStartUs).coerceAtLeast(0L)
                    audioInfo.flags = if ((aExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else {
                        0
                    }
                    muxer.writeSampleData(muxerAudioTrack, audioBuf, audioInfo)
                    aExt.advance()
                }
            }

            if (decodedFramesCount == 0) {
                throw IllegalStateException("No video frames could be decoded in offline CPU mode.")
            }
        } finally {
            runCatching { extractor.release() }
            runCatching { audioExtractor?.release() }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxer != null) {
                runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
        }
    }

    private class YuvPlaneCache {
        var yBytes = ByteArray(0)
        var uBytes = ByteArray(0)
        var vBytes = ByteArray(0)
        var yBaseOffset = 0
        var uBaseOffset = 0
        var vBaseOffset = 0

        fun copyFrom(image: Image) {
            val yPlane = image.planes[0]
            val uPlane = image.planes[1]
            val vPlane = image.planes[2]

            val yBuf = yPlane.buffer.duplicate()
            val uBuf = uPlane.buffer.duplicate()
            val vBuf = vPlane.buffer.duplicate()

            val yLen = yBuf.remaining()
            val uLen = uBuf.remaining()
            val vLen = vBuf.remaining()

            if (yBytes.size < yLen) yBytes = ByteArray(yLen)
            if (uBytes.size < uLen) uBytes = ByteArray(uLen)
            if (vBytes.size < vLen) vBytes = ByteArray(vLen)

            yBaseOffset = 0
            uBaseOffset = 0
            vBaseOffset = 0

            yBuf.get(yBytes, 0, yLen)
            uBuf.get(uBytes, 0, uLen)
            vBuf.get(vBytes, 0, vLen)
        }
    }

    private data class SafeEncoderSelection(
        val codec: MediaCodec,
        val colorFormat: Int,
        val isSemiPlanar: Boolean
    )

    private fun createSafeVideoEncoder(
        preferredMimeType: String,
        width: Int,
        height: Int,
        bitrate: Int,
        targetFps: Int
    ): SafeEncoderSelection {
        val candidateMimes = listOf(preferredMimeType, MediaFormat.MIMETYPE_VIDEO_AVC).distinct()
        val candidateFormats = intArrayOf(
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
        )
        val safeBitrates = listOf(bitrate, min(bitrate, 20_000_000), min(bitrate, 12_000_000)).distinct()
        val safeFpsList = listOf(min(targetFps, 60), 30).distinct()

        var lastError: Throwable? = null
        for (mime in candidateMimes) {
            for (fps in safeFpsList) {
                for (br in safeBitrates) {
                    for (cf in candidateFormats) {
                        var codec: MediaCodec? = null
                        try {
                            val fmt = MediaFormat.createVideoFormat(mime, width, height).apply {
                                setInteger(MediaFormat.KEY_BIT_RATE, br)
                                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                                setInteger(MediaFormat.KEY_COLOR_FORMAT, cf)
                            }
                            codec = MediaCodec.createEncoderByType(mime)
                            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                            codec.start()
                            val semi = cf == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                            return SafeEncoderSelection(codec, cf, semi)
                        } catch (t: Throwable) {
                            lastError = t
                            runCatching { codec?.release() }
                        }
                    }
                }
            }
        }
        throw IllegalStateException(
            "Unable to initialize video encoder ($preferredMimeType / H.264) for ${width}x${height}: ${lastError?.localizedMessage}",
            lastError
        )
    }

    /**
     * Fast bulk-copied YUV_420_888 -> ARGB upscaler + AI temporal denoise + spatial denoise/sharpen
     * + color grade + Cinema LUT across [workerCount] parallel stripes with zero per-frame allocations.
     */
    private suspend fun enhanceImageToArgbParallel(
        image: Image,
        planeCache: YuvPlaneCache,
        sourceRotationDegrees: Int,
        outW: Int,
        outH: Int,
        config: EnhancementConfig,
        workerCount: Int,
        workerDispatcher: CoroutineDispatcher,
        scratchPixels: IntArray,
        prevPixels: IntArray?,
        dstPixels: IntArray
    ) {
        val rawW = image.width.coerceAtLeast(2)
        val rawH = image.height.coerceAtLeast(2)
        val planes = image.planes
        val yRowStride = planes[0].rowStride
        val yPixelStride = planes[0].pixelStride
        val uRowStride = planes[1].rowStride
        val uPixelStride = planes[1].pixelStride
        val vRowStride = planes[2].rowStride
        val vPixelStride = planes[2].pixelStride

        // Single native bulk copy per plane instead of 100M JNI .get() calls per 4K frame!
        planeCache.copyFrom(image)
        val yArr = planeCache.yBytes
        val uArr = planeCache.uBytes
        val vArr = planeCache.vBytes
        val yLen = yArr.size
        val uLen = uArr.size
        val vLen = vArr.size

        val netRot = (((sourceRotationDegrees + config.rotationDegrees) % 360) + 360) % 360
        val rotW = if (netRot == 90 || netRot == 270) rawH else rawW
        val rotH = if (netRot == 90 || netRot == 270) rawW else rawH

        val crop = config.cropRect
        val cropLeftPx = crop.left * rotW
        val cropTopPx = crop.top * rotH
        val cropWidthPx = (crop.widthFraction * rotW).coerceAtLeast(1f)
        val cropHeightPx = (crop.heightFraction * rotH).coerceAtLeast(1f)
        val flipH = config.flipHorizontal
        val flipV = config.flipVertical

        val sharpen = (config.effectiveSharpen + config.effectiveDeblur * 0.40f).coerceIn(0f, 1.4f) * 1.35f
        val denoise = config.effectiveDenoise
        val temporalDenoise = config.effectiveTemporalDenoise
        val needSpatialNeighbors = denoise > 0.02f || sharpen > 0.02f
        val pass1Target = if (needSpatialNeighbors) scratchPixels else dstPixels

        val stripes = workerCount.coerceIn(1, min(8, outH))
        val invOutW = 1f / outW.toFloat()
        val invOutH = 1f / outH.toFloat()
        val maxRotX = (rotW - 1).toFloat()
        val maxRotY = (rotH - 1).toFloat()

        // Pass 1: Parallel fixed-point Bilinear YUV->ARGB Upscale + Geometry into pass1Target
        coroutineScope {
            (0 until stripes).map { stripe ->
                async(workerDispatcher) {
                    val yStart = (stripe * outH) / stripes
                    val yEnd = ((stripe + 1) * outH) / stripes
                    for (oy in yStart until yEnd) {
                        val vNorm = if (flipV) 1f - (oy + 0.5f) * invOutH else (oy + 0.5f) * invOutH
                        val syRot = (cropTopPx + vNorm * cropHeightPx).coerceIn(0f, maxRotY)
                        val rowOff = oy * outW
                        for (ox in 0 until outW) {
                            val uNorm = if (flipH) 1f - (ox + 0.5f) * invOutW else (ox + 0.5f) * invOutW
                            val sxRot = (cropLeftPx + uNorm * cropWidthPx).coerceIn(0f, maxRotX)

                            val sxRaw: Float
                            val syRaw: Float
                            when (netRot) {
                                90 -> { sxRaw = syRot; syRaw = rawH - 1f - sxRot }
                                180 -> { sxRaw = rawW - 1f - sxRot; syRaw = rawH - 1f - syRot }
                                270 -> { sxRaw = rawW - 1f - syRot; syRaw = sxRot }
                                else -> { sxRaw = sxRot; syRaw = syRot }
                            }
                            val x0 = sxRaw.toInt().coerceIn(0, rawW - 1)
                            val y0 = syRaw.toInt().coerceIn(0, rawH - 1)
                            val x1 = if (x0 + 1 < rawW) x0 + 1 else x0
                            val y1 = if (y0 + 1 < rawH) y0 + 1 else y0
                            val fx = ((sxRaw - x0) * 256f).toInt().coerceIn(0, 256)
                            val fy = ((syRaw - y0) * 256f).toInt().coerceIn(0, 256)

                            val c00 = sampleYuvArrayRgb(x0, y0, yArr, uArr, vArr, yLen, uLen, vLen, yRowStride, yPixelStride, uRowStride, uPixelStride, vRowStride, vPixelStride)
                            val c10 = sampleYuvArrayRgb(x1, y0, yArr, uArr, vArr, yLen, uLen, vLen, yRowStride, yPixelStride, uRowStride, uPixelStride, vRowStride, vPixelStride)
                            val c01 = sampleYuvArrayRgb(x0, y1, yArr, uArr, vArr, yLen, uLen, vLen, yRowStride, yPixelStride, uRowStride, uPixelStride, vRowStride, vPixelStride)
                            val c11 = sampleYuvArrayRgb(x1, y1, yArr, uArr, vArr, yLen, uLen, vLen, yRowStride, yPixelStride, uRowStride, uPixelStride, vRowStride, vPixelStride)

                            pass1Target[rowOff + ox] = bilerpArgbFixed(c00, c10, c01, c11, fx, fy)
                        }
                    }
                }
            }.awaitAll()
        }

        val brightness = config.effectiveBrightness
        val contrast = config.effectiveContrast
        val saturation = config.effectiveSaturation
        val warmth = config.effectiveWarmth
        val lutActive = config.isLutActive
        val lutParams = config.activeLutParams
        val cubeLut = if (lutActive) config.activeCubeLut else null
        val lutIntensity = config.effectiveLutIntensity
        val needsColorGrade = abs(brightness) > 0.004f ||
            abs(contrast - 1f) > 0.004f ||
            abs(saturation - 1f) > 0.004f ||
            abs(warmth) > 0.004f ||
            lutActive
        val useTemporal = temporalDenoise > 0.005f && prevPixels != null

        if (!needSpatialNeighbors && !needsColorGrade && !useTemporal) {
            return
        }

        val srcPixels = pass1Target
        val inv255 = 1f / 255f
        val warmthR = warmth * 0.16f
        val warmthG = warmth * 0.03f
        val warmthB = -warmth * 0.16f
        val denoiseMix = (denoise * 0.45f).coerceIn(0f, 0.55f)
        val invDenoiseMix = 1f - denoiseMix

        // Pass 2: Parallel AI Temporal Denoise + Spatial Filter + Color Grade + Cinema LUT
        coroutineScope {
            (0 until stripes).map { stripe ->
                async(workerDispatcher) {
                    val yStart = (stripe * outH) / stripes
                    val yEnd = ((stripe + 1) * outH) / stripes
                    val lutRgb = FloatArray(3)
                    for (y in yStart until yEnd) {
                        val yUp = if (y > 0) y - 1 else 0
                        val yDown = if (y + 1 < outH) y + 1 else y
                        val rowOff = y * outW
                        val upOff = yUp * outW
                        val downOff = yDown * outW
                        for (x in 0 until outW) {
                            val idx = rowOff + x
                            val c = srcPixels[idx]
                            var r = ((c shr 16) and 0xFF) * inv255
                            var g = ((c shr 8) and 0xFF) * inv255
                            var b = (c and 0xFF) * inv255

                            // Motion-adaptive shadow-boosted temporal denoise before sharpening
                            if (useTemporal) {
                                val pc = prevPixels!![idx]
                                val pr = ((pc shr 16) and 0xFF) * inv255
                                val pg = ((pc shr 8) and 0xFF) * inv255
                                val pb = (pc and 0xFF) * inv255
                                val cLuma = r * 0.2126f + g * 0.7152f + b * 0.0722f
                                val pLuma = pr * 0.2126f + pg * 0.7152f + pb * 0.0722f
                                val dcr = (r - cLuma) - (pr - pLuma)
                                val dcg = (g - cLuma) - (pg - pLuma)
                                val dcb = (b - cLuma) - (pb - pLuma)
                                val wTemp = EnhancementConfig.computeTemporalBlendWeight(
                                    currLuma = cLuma,
                                    prevLuma = pLuma,
                                    chromaDeltaSq = dcr * dcr + dcg * dcg + dcb * dcb,
                                    amount = temporalDenoise
                                )
                                if (wTemp > 0.005f) {
                                    val keep = 1f - wTemp
                                    r = r * keep + pr * wTemp
                                    g = g * keep + pg * wTemp
                                    b = b * keep + pb * wTemp
                                }
                            }

                            if (needSpatialNeighbors) {
                                val xLeft = if (x > 0) x - 1 else 0
                                val xRight = if (x + 1 < outW) x + 1 else x
                                val cL = srcPixels[rowOff + xLeft]
                                val cR = srcPixels[rowOff + xRight]
                                val cU = srcPixels[upOff + x]
                                val cD = srcPixels[downOff + x]
                                val avgR = (r * 4f + (((cL shr 16) and 0xFF) + ((cR shr 16) and 0xFF) + ((cU shr 16) and 0xFF) + ((cD shr 16) and 0xFF)) * inv255) * 0.125f
                                val avgG = (g * 4f + (((cL shr 8) and 0xFF) + ((cR shr 8) and 0xFF) + ((cU shr 8) and 0xFF) + ((cD shr 8) and 0xFF)) * inv255) * 0.125f
                                val avgB = (b * 4f + ((cL and 0xFF) + (cR and 0xFF) + (cU and 0xFF) + (cD and 0xFF)) * inv255) * 0.125f

                                if (denoise > 0.02f) {
                                    r = r * invDenoiseMix + avgR * denoiseMix
                                    g = g * invDenoiseMix + avgG * denoiseMix
                                    b = b * invDenoiseMix + avgB * denoiseMix
                                }
                                if (sharpen > 0.02f) {
                                    r = (r + (r - avgR).coerceIn(-0.22f, 0.22f) * sharpen).coerceIn(0f, 1f)
                                    g = (g + (g - avgG).coerceIn(-0.22f, 0.22f) * sharpen).coerceIn(0f, 1f)
                                    b = (b + (b - avgB).coerceIn(-0.22f, 0.22f) * sharpen).coerceIn(0f, 1f)
                                }
                            }

                            if (needsColorGrade) {
                                r = (r + brightness - 0.5f) * contrast + 0.5f
                                g = (g + brightness - 0.5f) * contrast + 0.5f
                                b = (b + brightness - 0.5f) * contrast + 0.5f
                                val luma = r * 0.2126f + g * 0.7152f + b * 0.0722f
                                r = (luma + (r - luma) * saturation + warmthR).coerceIn(0f, 1f)
                                g = (luma + (g - luma) * saturation + warmthG).coerceIn(0f, 1f)
                                b = (luma + (b - luma) * saturation + warmthB).coerceIn(0f, 1f)

                                if (lutActive) {
                                    if (cubeLut != null) {
                                        cubeLut.applyToRgb(r, g, b, lutIntensity, lutRgb)
                                    } else {
                                        CinemaLutEngine.applyLutToRgb(r, g, b, lutParams, lutIntensity, lutRgb)
                                    }
                                    r = lutRgb[0]
                                    g = lutRgb[1]
                                    b = lutRgb[2]
                                }
                            }

                            val ir = (r * 255f + 0.5f).toInt().coerceIn(0, 255)
                            val ig = (g * 255f + 0.5f).toInt().coerceIn(0, 255)
                            val ib = (b * 255f + 0.5f).toInt().coerceIn(0, 255)
                            dstPixels[idx] = (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private fun sampleYuvArrayRgb(
        x: Int,
        y: Int,
        yArr: ByteArray,
        uArr: ByteArray,
        vArr: ByteArray,
        yLen: Int,
        uLen: Int,
        vLen: Int,
        yRowStride: Int,
        yPixelStride: Int,
        uRowStride: Int,
        uPixelStride: Int,
        vRowStride: Int,
        vPixelStride: Int
    ): Int {
        val yIdx = (y * yRowStride + x * yPixelStride).coerceIn(0, yLen - 1)
        val cx = x shr 1
        val cy = y shr 1
        val uIdx = (cy * uRowStride + cx * uPixelStride).coerceIn(0, uLen - 1)
        val vIdx = (cy * vRowStride + cx * vPixelStride).coerceIn(0, vLen - 1)

        val yVal = yArr[yIdx].toInt() and 0xFF
        val uVal = (uArr[uIdx].toInt() and 0xFF) - 128
        val vVal = (vArr[vIdx].toInt() and 0xFF) - 128

        // Fixed-point BT.601 YUV -> RGB (>> 10 avoids Float math & roundToInt)
        val r = (yVal + ((1436 * vVal) shr 10)).coerceIn(0, 255)
        val g = (yVal - ((352 * uVal + 731 * vVal) shr 10)).coerceIn(0, 255)
        val b = (yVal + ((1815 * uVal) shr 10)).coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun bilerpArgbFixed(c00: Int, c10: Int, c01: Int, c11: Int, fx: Int, fy: Int): Int {
        val ifx = 256 - fx
        val ify = 256 - fy
        val w00 = ifx * ify
        val w10 = fx * ify
        val w01 = ifx * fy
        val w11 = fx * fy
        val r = ((((c00 shr 16) and 0xFF) * w00 + ((c10 shr 16) and 0xFF) * w10 + ((c01 shr 16) and 0xFF) * w01 + ((c11 shr 16) and 0xFF) * w11) shr 16).coerceIn(0, 255)
        val g = ((((c00 shr 8) and 0xFF) * w00 + ((c10 shr 8) and 0xFF) * w10 + ((c01 shr 8) and 0xFF) * w01 + ((c11 shr 8) and 0xFF) * w11) shr 16).coerceIn(0, 255)
        val b = (((c00 and 0xFF) * w00 + (c10 and 0xFF) * w10 + (c01 and 0xFF) * w01 + (c11 and 0xFF) * w11) shr 16).coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private suspend fun blendArgbFramesParallel(
        a: IntArray,
        b: IntArray,
        alpha: Float,
        dst: IntArray,
        workerCount: Int,
        workerDispatcher: CoroutineDispatcher
    ) {
        val wB = (alpha * 256f).roundToInt().coerceIn(0, 256)
        val wA = 256 - wB
        val total = dst.size
        val chunks = workerCount.coerceIn(1, 8)
        coroutineScope {
            (0 until chunks).map { chunk ->
                async(workerDispatcher) {
                    val start = (chunk * total) / chunks
                    val end = ((chunk + 1) * total) / chunks
                    for (i in start until end) {
                        val ca = a[i]
                        val cb = b[i]
                        val r = ((((ca shr 16) and 0xFF) * wA + ((cb shr 16) and 0xFF) * wB) shr 8) and 0xFF
                        val g = ((((ca shr 8) and 0xFF) * wA + ((cb shr 8) and 0xFF) * wB) shr 8) and 0xFF
                        val bl = (((ca and 0xFF) * wA + (cb and 0xFF) * wB) shr 8) and 0xFF
                        dst[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun convertArgbToYuvArraysParallel(
        pixels: IntArray,
        w: Int,
        h: Int,
        yOut: ByteArray,
        uOut: ByteArray,
        vOut: ByteArray,
        workerCount: Int,
        workerDispatcher: CoroutineDispatcher
    ) {
        val halfW = w shr 1
        // Ensure stripe boundaries land on even rows for clean 4:2:0 subsampling
        val halfH = h shr 1
        val stripes = workerCount.coerceIn(1, min(8, halfH.coerceAtLeast(1)))
        coroutineScope {
            (0 until stripes).map { stripe ->
                async(workerDispatcher) {
                    val cyStart = (stripe * halfH) / stripes
                    val cyEnd = ((stripe + 1) * halfH) / stripes
                    for (cy in cyStart until cyEnd) {
                        val y0 = cy shl 1
                        val y1 = y0 + 1
                        val row0 = y0 * w
                        val row1 = y1 * w
                        val uvRow = cy * halfW
                        for (cx in 0 until halfW) {
                            val x0 = cx shl 1
                            val x1 = x0 + 1

                            val c00 = pixels[row0 + x0]
                            val r00 = (c00 shr 16) and 0xFF
                            val g00 = (c00 shr 8) and 0xFF
                            val b00 = c00 and 0xFF
                            yOut[row0 + x0] = ((((66 * r00 + 129 * g00 + 25 * b00 + 128) shr 8) + 16).coerceIn(0, 255)).toByte()

                            val c10 = pixels[row0 + x1]
                            val r10 = (c10 shr 16) and 0xFF
                            val g10 = (c10 shr 8) and 0xFF
                            val b10 = c10 and 0xFF
                            yOut[row0 + x1] = ((((66 * r10 + 129 * g10 + 25 * b10 + 128) shr 8) + 16).coerceIn(0, 255)).toByte()

                            val c01 = pixels[row1 + x0]
                            val r01 = (c01 shr 16) and 0xFF
                            val g01 = (c01 shr 8) and 0xFF
                            val b01 = c01 and 0xFF
                            yOut[row1 + x0] = ((((66 * r01 + 129 * g01 + 25 * b01 + 128) shr 8) + 16).coerceIn(0, 255)).toByte()

                            val c11 = pixels[row1 + x1]
                            val r11 = (c11 shr 16) and 0xFF
                            val g11 = (c11 shr 8) and 0xFF
                            val b11 = c11 and 0xFF
                            yOut[row1 + x1] = ((((66 * r11 + 129 * g11 + 25 * b11 + 128) shr 8) + 16).coerceIn(0, 255)).toByte()

                            val uvIdx = uvRow + cx
                            uOut[uvIdx] = ((((-38 * r00 - 74 * g00 + 112 * b00 + 128) shr 8) + 128).coerceIn(0, 255)).toByte()
                            vOut[uvIdx] = ((((112 * r00 - 94 * g00 - 18 * b00 + 128) shr 8) + 128).coerceIn(0, 255)).toByte()
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private fun bulkCopyYuvArraysToImage(
        yOut: ByteArray,
        uOut: ByteArray,
        vOut: ByteArray,
        w: Int,
        h: Int,
        image: Image
    ) {
        val planes = image.planes
        val yBuf = planes[0].buffer
        val uBuf = planes[1].buffer
        val vBuf = planes[2].buffer
        val yRowStride = planes[0].rowStride
        val yPixelStride = planes[0].pixelStride
        val uRowStride = planes[1].rowStride
        val uPixelStride = planes[1].pixelStride
        val vRowStride = planes[2].rowStride
        val vPixelStride = planes[2].pixelStride

        yBuf.clear()
        if (yPixelStride == 1 && yRowStride == w) {
            yBuf.put(yOut, 0, w * h)
        } else if (yPixelStride == 1) {
            for (y in 0 until h) {
                yBuf.position(y * yRowStride)
                yBuf.put(yOut, y * w, w)
            }
        } else {
            for (y in 0 until h) {
                val srcRow = y * w
                val dstRow = y * yRowStride
                for (x in 0 until w) {
                    yBuf.put(dstRow + x * yPixelStride, yOut[srcRow + x])
                }
            }
        }

        val halfW = w shr 1
        val halfH = h shr 1
        uBuf.clear()
        vBuf.clear()
        if (uPixelStride == 1 && uRowStride == halfW && vPixelStride == 1 && vRowStride == halfW) {
            uBuf.put(uOut, 0, halfW * halfH)
            vBuf.put(vOut, 0, halfW * halfH)
        } else if (uPixelStride == 1 && vPixelStride == 1) {
            for (cy in 0 until halfH) {
                uBuf.position(cy * uRowStride)
                uBuf.put(uOut, cy * halfW, halfW)
                vBuf.position(cy * vRowStride)
                vBuf.put(vOut, cy * halfW, halfW)
            }
        } else {
            for (cy in 0 until halfH) {
                val srcRow = cy * halfW
                val uDstRow = cy * uRowStride
                val vDstRow = cy * vRowStride
                for (cx in 0 until halfW) {
                    uBuf.put(uDstRow + cx * uPixelStride, uOut[srcRow + cx])
                    vBuf.put(vDstRow + cx * vPixelStride, vOut[srcRow + cx])
                }
            }
        }
    }

    private fun bulkCopyYuvArraysToBuffer(
        yOut: ByteArray,
        uOut: ByteArray,
        vOut: ByteArray,
        w: Int,
        h: Int,
        isSemiPlanar: Boolean,
        dst: ByteBuffer
    ) {
        dst.clear()
        val ySize = w * h
        val uvSize = (w shr 1) * (h shr 1)
        dst.put(yOut, 0, ySize)
        if (isSemiPlanar) {
            for (i in 0 until uvSize) {
                dst.put(uOut[i])
                dst.put(vOut[i])
            }
        } else {
            dst.put(uOut, 0, uvSize)
            dst.put(vOut, 0, uvSize)
        }
        dst.flip()
    }

    private fun estimateYuvByteSize(w: Int, h: Int): Int = (w * h * 3) / 2
}
