package com.example.model

import android.graphics.Bitmap
import android.net.Uri
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Studio UI theme appearance preference (Day / Night).
 */
enum class AppThemeMode(val label: String) {
    DAY("Day"),
    NIGHT("Night")
}

/**
 * Strictly 2K and 4K enhancement options only (no 720p or 1080p options).
 */
enum class TargetResolution(
    val longSide: Int,
    val shortSide: Int,
    val badge: String,
    val buttonLabel: String,
    val specLabel: String
) {
    RES_2K(
        longSide = 2560,
        shortSide = 1440,
        badge = "2K QHD",
        buttonLabel = "ENHANCE TO 2K",
        specLabel = "2560 × 1440 • QHD"
    ),
    RES_4K(
        longSide = 3840,
        shortSide = 2160,
        badge = "4K UHD",
        buttonLabel = "ENHANCE TO 4K",
        specLabel = "3840 × 2160 • UHD"
    );

    /**
     * Computes exact aspect-ratio-preserving output dimensions within the target 2K/4K
     * bounding box without stretching. Dimensions are aligned to even numbers for H.264/YUV420.
     */
    fun computeOutputDimensions(displayWidth: Int, displayHeight: Int): Pair<Int, Int> {
        if (displayWidth <= 0 || displayHeight <= 0) {
            return longSide to shortSide
        }
        val isPortrait = displayHeight > displayWidth
        val maxW = if (isPortrait) shortSide else longSide
        val maxH = if (isPortrait) longSide else shortSide
        val scale = min(maxW.toFloat() / displayWidth.toFloat(), maxH.toFloat() / displayHeight.toFloat())
        val rawW = (displayWidth * scale).roundToInt()
        val rawH = (displayHeight * scale).roundToInt()
        val evenW = ((rawW + 1) / 2 * 2).coerceIn(2, maxW)
        val evenH = ((rawH + 1) / 2 * 2).coerceIn(2, maxH)
        return evenW to evenH
    }
}

enum class ExportQuality(
    val label: String,
    val subtitle: String,
    val bitrate2kBps: Int,
    val bitrate4kBps: Int
) {
    BALANCED(
        label = "Balanced",
        subtitle = "Compact MP4",
        bitrate2kBps = 12_000_000,
        bitrate4kBps = 24_000_000
    ),
    HIGH(
        label = "High",
        subtitle = "Studio Master",
        bitrate2kBps = 20_000_000,
        bitrate4kBps = 40_000_000
    ),
    ULTRA(
        label = "Ultra",
        subtitle = "Max Bitrate",
        bitrate2kBps = 30_000_000,
        bitrate4kBps = 56_000_000
    );

    fun bitrateFor(target: TargetResolution): Int = when (target) {
        TargetResolution.RES_2K -> bitrate2kBps
        TargetResolution.RES_4K -> bitrate4kBps
    }

    fun mbpsFor(target: TargetResolution): Float = bitrateFor(target) / 1_000_000f
}

/**
 * Audio encoding format selected in the custom export configuration dialog prior to saving.
 */
enum class ExportAudioCodec(
    val label: String,
    val shortLabel: String,
    val mimeType: String,
    val subtitle: String,
    val nominalBitrateBps: Long
) {
    AAC(
        label = "AAC",
        shortLabel = "AAC-LC",
        mimeType = "audio/mp4a-latm",
        subtitle = "Compressed • 192 kbps • Universal",
        nominalBitrateBps = 192_000L
    ),
    PCM(
        label = "PCM",
        shortLabel = "PCM 16-bit",
        mimeType = "audio/raw",
        subtitle = "Uncompressed LPCM • 1.54 Mbps • MKV",
        nominalBitrateBps = 1_536_000L
    )
}

/**
 * Output video encoder codec selectable in the export configuration dialog prior to rendering.
 */
enum class ExportVideoCodec(
    val label: String,
    val shortLabel: String,
    val mimeType: String,
    val subtitle: String,
    val bitrateEfficiencyNote: String
) {
    H264(
        label = "H.264",
        shortLabel = "H.264",
        mimeType = "video/avc",
        subtitle = "AVC • Universal playback & fast encode",
        bitrateEfficiencyNote = "Best compatibility across all players & editors"
    ),
    H265(
        label = "H.265 / HEVC",
        shortLabel = "HEVC",
        mimeType = "video/hevc",
        subtitle = "HEVC • High efficiency, sharper at lower Mbps",
        bitrateEfficiencyNote = "Matches H.264 detail at ~35% lower bitrate"
    )
}

/**
 * Output container format selected in the custom export configuration dialog prior to saving.
 */
enum class ExportContainerFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val subtitle: String
) {
    MP4(
        label = "MP4",
        extension = "mp4",
        mimeType = "video/mp4",
        subtitle = "ISO BMFF • Universal compatibility"
    ),
    MKV(
        label = "MKV",
        extension = "mkv",
        mimeType = "video/x-matroska",
        subtitle = "Matroska • Supports AAC & PCM"
    );

    fun supportsAudioCodec(codec: ExportAudioCodec): Boolean = when (this) {
        MP4 -> codec == ExportAudioCodec.AAC
        MKV -> true
    }

    companion object {
        /**
         * Ensures a valid, playable (container, audioCodec) pair whenever the user toggles either option.
         * MP4 requires AAC; PCM requires Matroska (MKV).
         */
        fun resolveWithAudioSelection(
            currentContainer: ExportContainerFormat,
            desiredAudio: ExportAudioCodec
        ): Pair<ExportContainerFormat, String?> {
            return if (desiredAudio == ExportAudioCodec.PCM && currentContainer != MKV) {
                MKV to "Container switched to MKV — uncompressed PCM audio requires Matroska (.mkv)."
            } else {
                currentContainer to null
            }
        }

        fun resolveWithContainerSelection(
            desiredContainer: ExportContainerFormat,
            currentAudio: ExportAudioCodec
        ): Pair<ExportAudioCodec, String?> {
            return if (desiredContainer == MP4 && currentAudio == ExportAudioCodec.PCM) {
                ExportAudioCodec.AAC to "Audio switched to AAC — MP4 supports AAC (use MKV for PCM)."
            } else {
                currentAudio to null
            }
        }

        fun resolveWithVideoCodecSelection(
            currentContainer: ExportContainerFormat,
            desiredVideo: ExportVideoCodec
        ): Pair<ExportContainerFormat, String?> {
            return if (desiredVideo == ExportVideoCodec.H265 && currentContainer != MP4) {
                MP4 to "Container switched to MP4 — H.265/HEVC export uses native MP4 muxing."
            } else {
                currentContainer to null
            }
        }

        fun resolveVideoWithContainerSelection(
            desiredContainer: ExportContainerFormat,
            currentVideo: ExportVideoCodec
        ): Pair<ExportVideoCodec, String?> {
            return if (desiredContainer == MKV && currentVideo == ExportVideoCodec.H265) {
                ExportVideoCodec.H264 to "Encoder switched to H.264 — built-in MKV muxer supports H.264 (use MP4 for HEVC)."
            } else {
                currentVideo to null
            }
        }

        fun fromFilePath(path: String): ExportContainerFormat {
            val ext = path.substringAfterLast('.', "").lowercase(java.util.Locale.US)
            return if (ext == "mkv") MKV else MP4
        }
    }
}

/**
 * Offline hardware execution backend selectable in the Video Enhancer panel & Export Setup dialog.
 */
enum class OfflineHardwareMode(
    val label: String,
    val shortLabel: String,
    val badge: String,
    val subtitle: String
) {
    GPU(
        label = "GPU Hardware",
        shortLabel = "GPU",
        badge = "OpenGL ES 2.0",
        subtitle = "Hardware shaders + MediaCodec"
    ),
    CPU(
        label = "Offline CPU",
        shortLabel = "CPU",
        badge = "Multi-Thread CPU",
        subtitle = "Pure CPU software pixel pipeline"
    ),
    RAM(
        label = "RAM Buffer",
        shortLabel = "RAM",
        badge = "CPU + RAM Cache",
        subtitle = "Pre-cached RAM ring buffer + CPU"
    )
}

/**
 * Target output frame rate selectable prior to video export (30, 60, or 120 FPS).
 */
enum class ExportFrameRate(
    val fps: Int,
    val label: String,
    val shortLabel: String,
    val subtitle: String
) {
    FPS_30(
        fps = 30,
        label = "30 FPS",
        shortLabel = "30 fps",
        subtitle = "Standard"
    ),
    FPS_60(
        fps = 60,
        label = "60 FPS",
        shortLabel = "60 fps",
        subtitle = "Smooth"
    ),
    FPS_120(
        fps = 120,
        label = "120 FPS",
        shortLabel = "120 fps",
        subtitle = "Ultra HFR"
    );

    val frameIntervalUs: Long
        get() = (1_000_000L / fps.toLong()).coerceAtLeast(1L)
}

/**
 * Algorithm used to synthesize intermediate frames when upscaling frame rate (e.g., 24/30 → 60/120 FPS).
 */
enum class FrameInterpolationMode(
    val label: String,
    val shortLabel: String,
    val subtitle: String
) {
    BLEND(
        label = "Frame Blend",
        shortLabel = "Blend",
        subtitle = "Fast cross-dissolve"
    ),
    OPTICAL_FLOW(
        label = "Optical Flow",
        shortLabel = "Flow",
        subtitle = "On-device motion vectors"
    ),
    OPTICAL_FLOW_HQ(
        label = "Optical Flow HQ",
        shortLabel = "Flow HQ",
        subtitle = "Bidirectional • Ultra smooth"
    )
}

/**
 * Live offline hardware capability snapshot (CPU core count, system/heap RAM budget, and buffer sizing).
 */
data class HardwareComputeCapabilities(
    val cpuCores: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val ramCacheBudgetMb: Int
) {
    companion object {
        fun inspect(context: android.content.Context?): HardwareComputeCapabilities {
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val maxHeapMb = (Runtime.getRuntime().maxMemory() / (1024L * 1024L)).coerceAtLeast(64L)
            var totalMb = maxHeapMb * 4L
            var availMb = maxHeapMb
            if (context != null) {
                runCatching {
                    val am = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                    if (am != null) {
                        val info = android.app.ActivityManager.MemoryInfo()
                        am.getMemoryInfo(info)
                        totalMb = (info.totalMem / (1024L * 1024L)).coerceAtLeast(maxHeapMb)
                        availMb = (info.availMem / (1024L * 1024L)).coerceAtLeast(32L)
                    }
                }
            }
            val safeCacheMb = computeRamCacheBudgetMb(maxHeapMb = maxHeapMb, availableRamMb = availMb)
            return HardwareComputeCapabilities(
                cpuCores = cores,
                totalRamMb = totalMb,
                availableRamMb = availMb,
                ramCacheBudgetMb = safeCacheMb
            )
        }

        fun computeRamCacheBudgetMb(maxHeapMb: Long, availableRamMb: Long): Int {
            val heapCap = (maxHeapMb / 4L).coerceIn(24L, 192L)
            val sysCap = (availableRamMb / 6L).coerceAtLeast(24L)
            return minOf(heapCap, sysCap).toInt().coerceIn(24, 192)
        }

        fun computeMaxCachedFrames(
            frameWidth: Int,
            frameHeight: Int,
            ramCacheBudgetMb: Int
        ): Int {
            val bytesPerFrame = frameWidth.coerceAtLeast(2).toLong() * frameHeight.coerceAtLeast(2).toLong() * 4L
            val budgetBytes = ramCacheBudgetMb.coerceAtLeast(16).toLong() * 1024L * 1024L
            return (budgetBytes / bytesPerFrame).toInt().coerceIn(2, 8)
        }
    }
}

/**
 * Deterministic timestamp & blend math for 30 / 60 / 120 FPS output pacing.
 */
object FramePacingMath {
    fun frameIntervalUs(targetFps: Int): Long =
        (1_000_000L / targetFps.coerceIn(1, 240).toLong()).coerceAtLeast(1L)

    fun computeExpectedOutputFrameCount(durationUs: Long, targetFps: Int): Int {
        if (durationUs <= 0L) return 1
        val interval = frameIntervalUs(targetFps)
        return ((durationUs / interval) + 1L).toInt().coerceAtLeast(1)
    }

    fun presentationTimeUsForFrame(frameIndex: Int, targetFps: Int): Long =
        frameIndex.coerceAtLeast(0).toLong() * frameIntervalUs(targetFps)

    fun computeInterpolationAlpha(
        targetPtsUs: Long,
        prevPtsUs: Long,
        currPtsUs: Long
    ): Float {
        val span = currPtsUs - prevPtsUs
        if (span <= 0L) return 1f
        return ((targetPtsUs - prevPtsUs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }
}

/**
 * Controls real CPU thread priority, GPU Lanczos shader complexity, and inter-frame thermal pacing.
 */
enum class PerformanceMode(
    val label: String,
    val badge: String,
    val capSummary: String,
    val description: String
) {
    ECO_COOL(
        label = "Battery Saver",
        badge = "COOL • ~50% CAP",
        capSummary = "~50% Load",
        description = "Lightweight GPU kernel, background CPU cores & frame cooldown to prevent heat"
    ),
    BALANCED(
        label = "Balanced",
        badge = "SMART • ~75% CAP",
        capSummary = "~75% Load",
        description = "Full Lanczos quality with gentle frame pacing for cooler mobile sessions"
    ),
    MAX_SPEED(
        label = "Max Speed",
        badge = "100% UNLOCKED",
        capSummary = "100% Load",
        description = "Maximum GPU & encoder throughput for fastest 2K/4K export"
    )
}

enum class ThermalLevel(val label: String) {
    COOL("Cool"),
    WARM("Warm"),
    HOT("Hot • Throttling"),
    CRITICAL("Overheat Guard")
}

data class ThermalSnapshot(
    val temperatureCelsius: Float? = null,
    val thermalLevel: ThermalLevel = ThermalLevel.COOL,
    val activeCooldownMs: Long = 0L,
    val isActivelyThrottling: Boolean = false
)

/**
 * Computed worker thread budget, OS background nice priority, GPU shader complexity,
 * and encoder pacing derived from Power Save mode and CPU/GPU performance limits.
 */
data class ProcessingPowerProfile(
    val powerSaveEnabled: Boolean,
    val workerThreadCount: Int,
    val totalCpuCores: Int,
    val threadNicePriority: Int,
    val javaThreadPriority: Int,
    val priorityLabel: String,
    val encoderNonRealtimePriority: Boolean,
    val encoderOperatingRateCapFps: Int?,
    val useLightweightGpuKernel: Boolean,
    val extraFrameCooldownMs: Long
) {
    companion object {
        const val ANDROID_PRIORITY_DEFAULT = 0
        const val ANDROID_PRIORITY_BACKGROUND = 10
        const val ANDROID_PRIORITY_LOWEST = 19
        const val POWER_SAVE_OPERATING_RATE_FPS = 24
        const val POWER_SAVE_EXTRA_COOLDOWN_MS = 18L

        fun resolve(
            powerSaveMode: Boolean,
            performanceMode: PerformanceMode,
            totalCpuCores: Int = Runtime.getRuntime().availableProcessors()
        ): ProcessingPowerProfile {
            val safeCores = totalCpuCores.coerceAtLeast(1)
            if (powerSaveMode) {
                val cappedThreads = (safeCores / 4).coerceIn(1, minOf(2, safeCores))
                return ProcessingPowerProfile(
                    powerSaveEnabled = true,
                    workerThreadCount = cappedThreads,
                    totalCpuCores = safeCores,
                    threadNicePriority = ANDROID_PRIORITY_LOWEST,
                    javaThreadPriority = Thread.MIN_PRIORITY,
                    priorityLabel = "Lowest (+19)",
                    encoderNonRealtimePriority = true,
                    encoderOperatingRateCapFps = POWER_SAVE_OPERATING_RATE_FPS,
                    useLightweightGpuKernel = true,
                    extraFrameCooldownMs = POWER_SAVE_EXTRA_COOLDOWN_MS
                )
            }
            return when (performanceMode) {
                PerformanceMode.ECO_COOL -> ProcessingPowerProfile(
                    powerSaveEnabled = false,
                    workerThreadCount = minOf(2, safeCores).coerceAtLeast(1),
                    totalCpuCores = safeCores,
                    threadNicePriority = ANDROID_PRIORITY_LOWEST,
                    javaThreadPriority = Thread.MIN_PRIORITY,
                    priorityLabel = "Lowest (+19)",
                    encoderNonRealtimePriority = true,
                    encoderOperatingRateCapFps = null,
                    useLightweightGpuKernel = true,
                    extraFrameCooldownMs = 0L
                )
                PerformanceMode.BALANCED -> ProcessingPowerProfile(
                    powerSaveEnabled = false,
                    workerThreadCount = (safeCores / 2).coerceIn(minOf(2, safeCores), minOf(4, safeCores)),
                    totalCpuCores = safeCores,
                    threadNicePriority = ANDROID_PRIORITY_BACKGROUND,
                    javaThreadPriority = (Thread.NORM_PRIORITY - 2).coerceAtLeast(Thread.MIN_PRIORITY),
                    priorityLabel = "Background (+10)",
                    encoderNonRealtimePriority = true,
                    encoderOperatingRateCapFps = null,
                    useLightweightGpuKernel = false,
                    extraFrameCooldownMs = 0L
                )
                PerformanceMode.MAX_SPEED -> ProcessingPowerProfile(
                    powerSaveEnabled = false,
                    workerThreadCount = safeCores.coerceIn(1, 8),
                    totalCpuCores = safeCores,
                    threadNicePriority = ANDROID_PRIORITY_DEFAULT,
                    javaThreadPriority = Thread.NORM_PRIORITY,
                    priorityLabel = "Normal (0)",
                    encoderNonRealtimePriority = false,
                    encoderOperatingRateCapFps = null,
                    useLightweightGpuKernel = false,
                    extraFrameCooldownMs = 0L
                )
            }
        }
    }
}

enum class ClarityTier(val label: String) {
    SOFT("Soft / Blurry"),
    MODERATE("Moderate Clarity"),
    SHARP("Sharp"),
    ULTRA_CRISP("Ultra Crisp")
}

data class FrameClarityAnalysis(
    val clarityScore: Int,
    val tier: ClarityTier,
    val recommendedUnsharp: Float,
    val laplacianVariance: Double,
    val edgeEnergy: Double,
    val noiseLevel: Double,
    val framesSampled: Int,
    val summary: String
)

sealed interface ClarityAnalysisState {
    data object Idle : ClarityAnalysisState
    data object Analyzing : ClarityAnalysisState
    data class Completed(val analysis: FrameClarityAnalysis) : ClarityAnalysisState
    data class Failed(val reason: String) : ClarityAnalysisState
}

enum class CropPreset(val label: String, val ratio: Float?) {
    ORIGINAL("Free", null),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_1_1("1:1", 1f),
    RATIO_4_5("4:5", 4f / 5f),
    RATIO_4_3("4:3", 4f / 3f);

    fun computeCenteredRect(sourceWidth: Int, sourceHeight: Int): CropRect {
        val targetRatio = ratio ?: return CropRect()
        if (sourceWidth <= 0 || sourceHeight <= 0) return CropRect()
        val srcRatio = sourceWidth.toFloat() / sourceHeight.toFloat()
        return if (srcRatio > targetRatio) {
            val widthFrac = (targetRatio / srcRatio).coerceIn(0.15f, 1f)
            val margin = (1f - widthFrac) / 2f
            CropRect(left = margin, top = 0f, right = 1f - margin, bottom = 1f)
        } else {
            val heightFrac = (srcRatio / targetRatio).coerceIn(0.15f, 1f)
            val margin = (1f - heightFrac) / 2f
            CropRect(left = 0f, top = margin, right = 1f, bottom = 1f - margin)
        }
    }
}

/**
 * Normalized top-down crop rectangle in [0f..1f] space.
 */
data class CropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val widthFraction: Float get() = (right - left).coerceIn(0.1f, 1f)
    val heightFraction: Float get() = (bottom - top).coerceIn(0.1f, 1f)
    val isCropped: Boolean
        get() = left > 0.005f || top > 0.005f || right < 0.995f || bottom < 0.995f
}

/**
 * Editable MP4 & Gallery metadata tags embedded on export.
 */
data class VideoMetadataEdit(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val year: String = "",
    val comment: String = ""
) {
    val hasAnyMetadata: Boolean
        get() = title.isNotBlank() || artist.isNotBlank() || album.isNotBlank() ||
            year.isNotBlank() || comment.isNotBlank()
}

/**
 * Supported standalone lossless container formats for stream-copy remuxing without re-encoding.
 */
enum class VideoContainerFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val subtitle: String
) {
    MP4(
        label = "MP4",
        extension = "mp4",
        mimeType = "video/mp4",
        subtitle = "Universal ISO container"
    ),
    MOV(
        label = "MOV",
        extension = "mov",
        mimeType = "video/quicktime",
        subtitle = "Apple QuickTime container"
    ),
    WEBM(
        label = "WebM",
        extension = "webm",
        mimeType = "video/webm",
        subtitle = "Open VP8/VP9/AV1 web container"
    );

    companion object {
        fun fromFormatLabel(formatLabel: String): VideoContainerFormat? {
            return when (formatLabel.uppercase(java.util.Locale.US)) {
                "MP4", "M4V" -> MP4
                "MOV", "QUICKTIME" -> MOV
                "WEBM" -> WEBM
                else -> null
            }
        }
    }
}

data class SourceTrackCodecs(
    val videoMime: String?,
    val audioMime: String?,
    val videoCodecLabel: String,
    val audioCodecLabel: String?,
    val rotationDegrees: Int = 0
)

data class ContainerCompatibility(
    val isCompatible: Boolean,
    val requiresAudioMute: Boolean = false,
    val statusLabel: String,
    val reason: String? = null
)

data class ContainerRemuxResult(
    val outputFile: File,
    val targetFormat: VideoContainerFormat,
    val outputSizeBytes: Long,
    val durationMs: Long,
    val processingTimeMs: Long,
    val videoCodecLabel: String,
    val audioCodecLabel: String?,
    val savedToGallery: Boolean = false,
    val savedLocationLabel: String? = null
)

data class ContainerRemuxUiState(
    val isInspecting: Boolean = false,
    val trackCodecs: SourceTrackCodecs? = null,
    val selectedTarget: VideoContainerFormat = VideoContainerFormat.MOV,
    val includeAudio: Boolean = true,
    val applyTrim: Boolean = false,
    val isRemuxing: Boolean = false,
    val progressPercent: Int = 0,
    val stageLabel: String = "",
    val result: ContainerRemuxResult? = null,
    val isSaving: Boolean = false,
    val errorMessage: String? = null
)

enum class AudioNormalizationMode(
    val label: String,
    val subtitle: String,
    val targetRmsDbfs: Float,
    val maxAutoBoostDb: Float
) {
    OFF(
        label = "Off",
        subtitle = "Manual gain",
        targetRmsDbfs = -14f,
        maxAutoBoostDb = 0f
    ),
    STANDARD(
        label = "Balanced",
        subtitle = "-14 dB auto",
        targetRmsDbfs = -14f,
        maxAutoBoostDb = 16f
    ),
    LOUD(
        label = "Boosted",
        subtitle = "-10 dB loud",
        targetRmsDbfs = -10f,
        maxAutoBoostDb = 20f
    )
}

/**
 * Multi-band adaptive audio noise-reduction profiles targeting wind/rumble (<120 Hz),
 * room/AC hum (120–450 Hz), background clutter (450–4.5 kHz), and tape/mic hiss (>4.5 kHz).
 */
enum class AudioDenoiseMode(
    val label: String,
    val subtitle: String,
    val reductionStrength: Float,
    val highPassCutoffHz: Float,
    val maxBandAttenuationDb: Float
) {
    OFF(
        label = "Off",
        subtitle = "Bypassed",
        reductionStrength = 0f,
        highPassCutoffHz = 0f,
        maxBandAttenuationDb = 0f
    ),
    LIGHT(
        label = "Light",
        subtitle = "Hiss trim",
        reductionStrength = 0.48f,
        highPassCutoffHz = 70f,
        maxBandAttenuationDb = 9f
    ),
    BALANCED(
        label = "Balanced",
        subtitle = "Room & wind",
        reductionStrength = 0.74f,
        highPassCutoffHz = 95f,
        maxBandAttenuationDb = 15f
    ),
    STUDIO(
        label = "Studio",
        subtitle = "Deep 4-band",
        reductionStrength = 0.94f,
        highPassCutoffHz = 115f,
        maxBandAttenuationDb = 22f
    )
}

/**
 * Vocal clarity enhancer profiles combining boxiness/mud cleanup (~280 Hz),
 * formant presence boost (~2.4 kHz), airy harmonic lift (~8 kHz), and dynamic de-essing (~6.5 kHz).
 */
enum class VocalClarityMode(
    val label: String,
    val subtitle: String,
    val mudCutDb: Float,
    val presenceBoostDb: Float,
    val airBoostDb: Float,
    val deEssStrength: Float
) {
    OFF(
        label = "Off",
        subtitle = "Flat EQ",
        mudCutDb = 0f,
        presenceBoostDb = 0f,
        airBoostDb = 0f,
        deEssStrength = 0f
    ),
    NATURAL(
        label = "Natural",
        subtitle = "+2.5 dB voice",
        mudCutDb = -1.4f,
        presenceBoostDb = 2.6f,
        airBoostDb = 1.2f,
        deEssStrength = 0.25f
    ),
    CRISP(
        label = "Crisp",
        subtitle = "+4.2 dB dialog",
        mudCutDb = -2.4f,
        presenceBoostDb = 4.2f,
        airBoostDb = 2.2f,
        deEssStrength = 0.45f
    ),
    BROADCAST(
        label = "Broadcast",
        subtitle = "+6.0 dB studio",
        mudCutDb = -3.4f,
        presenceBoostDb = 6.0f,
        airBoostDb = 3.0f,
        deEssStrength = 0.62f
    )
}

/**
 * One-tap audio cleanup profiles combining 4-band background noise reduction,
 * automatic loudness normalization, and vocal clarity EQ for enhanced videos.
 */
enum class AudioCleanupPreset(
    val label: String,
    val subtitle: String,
    val denoiseMode: AudioDenoiseMode,
    val normalizationMode: AudioNormalizationMode,
    val vocalClarityMode: VocalClarityMode
) {
    ORIGINAL(
        label = "Off",
        subtitle = "Original",
        denoiseMode = AudioDenoiseMode.OFF,
        normalizationMode = AudioNormalizationMode.OFF,
        vocalClarityMode = VocalClarityMode.OFF
    ),
    CLEAN_SPEECH(
        label = "Speech",
        subtitle = "Clear voice",
        denoiseMode = AudioDenoiseMode.BALANCED,
        normalizationMode = AudioNormalizationMode.STANDARD,
        vocalClarityMode = VocalClarityMode.NATURAL
    ),
    OUTDOOR_WIND(
        label = "Outdoor",
        subtitle = "Wind & hiss",
        denoiseMode = AudioDenoiseMode.STUDIO,
        normalizationMode = AudioNormalizationMode.STANDARD,
        vocalClarityMode = VocalClarityMode.CRISP
    ),
    PODCAST_LOUD(
        label = "Broadcast",
        subtitle = "-10 dB loud",
        denoiseMode = AudioDenoiseMode.BALANCED,
        normalizationMode = AudioNormalizationMode.LOUD,
        vocalClarityMode = VocalClarityMode.BROADCAST
    );

    fun applyTo(config: EnhancementConfig): EnhancementConfig = config.copy(
        preserveAudio = true,
        audioDenoise = denoiseMode,
        audioNormalization = normalizationMode,
        vocalClarity = vocalClarityMode,
        audioGainDb = 0f
    )

    fun matches(config: EnhancementConfig): Boolean =
        config.audioDenoise == denoiseMode &&
            config.audioNormalization == normalizationMode &&
            config.vocalClarity == vocalClarityMode &&
            kotlin.math.abs(config.audioGainDb) < 0.25f

    companion object {
        fun matchConfig(config: EnhancementConfig): AudioCleanupPreset? =
            entries.firstOrNull { it.matches(config) }
    }
}

/**
 * FFmpeg 'deshake'-style video stabilization intensity profiles.
 * Controls trajectory smoothing, max jitter compensation range, and border-safe crop zoom.
 */
enum class StabilizationMode(
    val label: String,
    val subtitle: String,
    val smoothingAlpha: Float,
    val maxShiftFraction: Float,
    val cropZoomScale: Float
) {
    OFF(
        label = "Off",
        subtitle = "No stabilization",
        smoothingAlpha = 1.0f,
        maxShiftFraction = 0.0f,
        cropZoomScale = 1.0f
    ),
    LIGHT(
        label = "Soft",
        subtitle = "6% border crop",
        smoothingAlpha = 0.24f,
        maxShiftFraction = 0.03f,
        cropZoomScale = 0.94f
    ),
    STANDARD(
        label = "Balanced",
        subtitle = "9% border crop",
        smoothingAlpha = 0.14f,
        maxShiftFraction = 0.045f,
        cropZoomScale = 0.91f
    ),
    STRONG(
        label = "Strong",
        subtitle = "13% border crop",
        smoothingAlpha = 0.08f,
        maxShiftFraction = 0.065f,
        cropZoomScale = 0.87f
    )
}

/**
 * Motion-adaptive de-blurring intensity profiles targeting handheld camera smear
 * via directional multi-radius unsharp / PSF deconvolution refinement.
 */
enum class DeblurMode(
    val label: String,
    val subtitle: String,
    val baseIntensity: Float
) {
    OFF(
        label = "Off",
        subtitle = "Disabled",
        baseIntensity = 0f
    ),
    SUBTLE(
        label = "Soft",
        subtitle = "Light motion crisp",
        baseIntensity = 0.42f
    ),
    BALANCED(
        label = "Balanced",
        subtitle = "Handheld de-blur",
        baseIntensity = 0.72f
    ),
    STRONG(
        label = "Strong",
        subtitle = "Heavy motion fix",
        baseIntensity = 1.0f
    )
}

/**
 * Deterministic 3x3 color matrix + split-tone + 5-point luminance tone curve +
 * 5-point luminance saturation curve + filmic S-curve + matte lift LUT descriptor
 * shared identically across OpenGL ES 2.0 video export, EGL single-frame quick preview,
 * CPU thumbnail/preview rendering, and real-time Exposure Scopes.
 */
data class CinemaLutParams(
    val row0: FloatArray,
    val row1: FloatArray,
    val row2: FloatArray,
    val shadowTint: FloatArray,
    val highlightTint: FloatArray,
    val fadeLift: Float,
    val sCurveStrength: Float,
    val lutSaturation: Float,
    val swatchColors: List<Long>,
    val toneCurve: FloatArray = IDENTITY_TONE_CURVE.copyOf(),
    val saturationCurve: FloatArray = IDENTITY_SAT_CURVE.copyOf()
) {
    fun hasCustomToneCurve(): Boolean =
        toneCurve.size >= 5 && (0 until 5).any { kotlin.math.abs(toneCurve[it] - IDENTITY_TONE_CURVE[it]) > 0.005f }

    fun hasCustomSaturationCurve(): Boolean =
        saturationCurve.size >= 5 && (0 until 5).any { kotlin.math.abs(saturationCurve[it] - IDENTITY_SAT_CURVE[it]) > 0.01f }

    fun copyWith(
        row0: FloatArray = this.row0.copyOf(),
        row1: FloatArray = this.row1.copyOf(),
        row2: FloatArray = this.row2.copyOf(),
        shadowTint: FloatArray = this.shadowTint.copyOf(),
        highlightTint: FloatArray = this.highlightTint.copyOf(),
        fadeLift: Float = this.fadeLift,
        sCurveStrength: Float = this.sCurveStrength,
        lutSaturation: Float = this.lutSaturation,
        swatchColors: List<Long> = this.swatchColors,
        toneCurve: FloatArray = this.toneCurve.copyOf(),
        saturationCurve: FloatArray = this.saturationCurve.copyOf()
    ): CinemaLutParams = CinemaLutParams(
        row0 = row0,
        row1 = row1,
        row2 = row2,
        shadowTint = shadowTint,
        highlightTint = highlightTint,
        fadeLift = fadeLift,
        sCurveStrength = sCurveStrength,
        lutSaturation = lutSaturation,
        swatchColors = swatchColors,
        toneCurve = toneCurve,
        saturationCurve = saturationCurve
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CinemaLutParams) return false
        return fadeLift == other.fadeLift &&
            sCurveStrength == other.sCurveStrength &&
            lutSaturation == other.lutSaturation &&
            swatchColors == other.swatchColors &&
            row0.contentEquals(other.row0) &&
            row1.contentEquals(other.row1) &&
            row2.contentEquals(other.row2) &&
            shadowTint.contentEquals(other.shadowTint) &&
            highlightTint.contentEquals(other.highlightTint) &&
            toneCurve.contentEquals(other.toneCurve) &&
            saturationCurve.contentEquals(other.saturationCurve)
    }

    override fun hashCode(): Int {
        var result = row0.contentHashCode()
        result = 31 * result + row1.contentHashCode()
        result = 31 * result + row2.contentHashCode()
        result = 31 * result + shadowTint.contentHashCode()
        result = 31 * result + highlightTint.contentHashCode()
        result = 31 * result + fadeLift.hashCode()
        result = 31 * result + sCurveStrength.hashCode()
        result = 31 * result + lutSaturation.hashCode()
        result = 31 * result + swatchColors.hashCode()
        result = 31 * result + toneCurve.contentHashCode()
        result = 31 * result + saturationCurve.contentHashCode()
        return result
    }

    companion object {
        val IDENTITY_TONE_CURVE = floatArrayOf(0f, 0.25f, 0.50f, 0.75f, 1.0f)
        val IDENTITY_SAT_CURVE = floatArrayOf(1f, 1f, 1f, 1f, 1f)

        fun identity(): CinemaLutParams = CinemaLutParams(
            row0 = floatArrayOf(1f, 0f, 0f),
            row1 = floatArrayOf(0f, 1f, 0f),
            row2 = floatArrayOf(0f, 0f, 1f),
            shadowTint = floatArrayOf(0f, 0f, 0f),
            highlightTint = floatArrayOf(0f, 0f, 0f),
            fadeLift = 0f,
            sCurveStrength = 0f,
            lutSaturation = 1f,
            swatchColors = listOf(0xFF283747, 0xFF00D2E6, 0xFFB8F1ED),
            toneCurve = IDENTITY_TONE_CURVE.copyOf(),
            saturationCurve = IDENTITY_SAT_CURVE.copyOf()
        )
    }
}

/**
 * User-created personalized 3D LUT preset saved locally and usable across Quick Preview,
 * Live Scopes, Color Grading, and full 2K/4K export.
 */
data class CustomCinemaLutPreset(
    val id: String,
    val name: String,
    val tagline: String = "Custom 3D LUT",
    val params: CinemaLutParams,
    val createdAtMs: Long = 0L,
    val cubeFilePath: String? = null,
    val cubeSize: Int = 0
) {
    val isCubeLut: Boolean
        get() = !cubeFilePath.isNullOrBlank() && cubeSize >= 2
}

enum class CinemaLutPreset(
    val label: String,
    val tagline: String,
    val params: CinemaLutParams
) {
    NONE(
        label = "Original",
        tagline = "Neutral",
        params = CinemaLutParams(
            row0 = floatArrayOf(1f, 0f, 0f),
            row1 = floatArrayOf(0f, 1f, 0f),
            row2 = floatArrayOf(0f, 0f, 1f),
            shadowTint = floatArrayOf(0f, 0f, 0f),
            highlightTint = floatArrayOf(0f, 0f, 0f),
            fadeLift = 0f,
            sCurveStrength = 0f,
            lutSaturation = 1f,
            swatchColors = listOf(0xFF90A4AE, 0xFFCFD8DC, 0xFF546E7A)
        )
    ),
    TEAL_ORANGE(
        label = "Teal & Orange",
        tagline = "Hollywood",
        params = CinemaLutParams(
            row0 = floatArrayOf(1.09f, -0.02f, -0.05f),
            row1 = floatArrayOf(-0.02f, 1.02f, 0.01f),
            row2 = floatArrayOf(-0.08f, 0.05f, 1.04f),
            shadowTint = floatArrayOf(-0.08f, 0.04f, 0.11f),
            highlightTint = floatArrayOf(0.14f, 0.04f, -0.10f),
            fadeLift = 0.01f,
            sCurveStrength = 0.24f,
            lutSaturation = 1.12f,
            swatchColors = listOf(0xFF00839E, 0xFF26C6DA, 0xFFFF8A50)
        )
    ),
    KODAK_2383(
        label = "Kodak 2383",
        tagline = "Print Film",
        params = CinemaLutParams(
            row0 = floatArrayOf(1.06f, 0.02f, -0.04f),
            row1 = floatArrayOf(-0.01f, 1.03f, -0.01f),
            row2 = floatArrayOf(-0.03f, 0.03f, 0.98f),
            shadowTint = floatArrayOf(-0.02f, 0.01f, 0.03f),
            highlightTint = floatArrayOf(0.07f, 0.04f, -0.05f),
            fadeLift = 0.025f,
            sCurveStrength = 0.30f,
            lutSaturation = 1.08f,
            swatchColors = listOf(0xFF1B3A4B, 0xFFCA8A3E, 0xFFF2CC8F)
        )
    ),
    FUJI_ETERNA(
        label = "Eterna Soft",
        tagline = "Cinema Log",
        params = CinemaLutParams(
            row0 = floatArrayOf(0.96f, 0.04f, 0.00f),
            row1 = floatArrayOf(0.01f, 1.00f, 0.02f),
            row2 = floatArrayOf(0.00f, 0.04f, 0.97f),
            shadowTint = floatArrayOf(-0.03f, 0.02f, 0.04f),
            highlightTint = floatArrayOf(0.04f, 0.03f, 0.00f),
            fadeLift = 0.035f,
            sCurveStrength = 0.10f,
            lutSaturation = 0.86f,
            swatchColors = listOf(0xFF3A5A6B, 0xFF6F9398, 0xFFD9C7B0)
        )
    ),
    NOIR_MONO(
        label = "Film Noir",
        tagline = "B&W Silver",
        params = CinemaLutParams(
            row0 = floatArrayOf(0.30f, 0.59f, 0.11f),
            row1 = floatArrayOf(0.30f, 0.59f, 0.11f),
            row2 = floatArrayOf(0.30f, 0.59f, 0.11f),
            shadowTint = floatArrayOf(-0.01f, 0.00f, 0.02f),
            highlightTint = floatArrayOf(0.02f, 0.02f, 0.01f),
            fadeLift = 0.015f,
            sCurveStrength = 0.38f,
            lutSaturation = 0.0f,
            swatchColors = listOf(0xFF141619, 0xFF70757D, 0xFFE5E7EB)
        )
    ),
    BLEACH_BYPASS(
        label = "Bleach Bypass",
        tagline = "Silver Grit",
        params = CinemaLutParams(
            row0 = floatArrayOf(0.62f, 0.32f, 0.06f),
            row1 = floatArrayOf(0.16f, 0.78f, 0.06f),
            row2 = floatArrayOf(0.16f, 0.32f, 0.52f),
            shadowTint = floatArrayOf(-0.02f, 0.00f, 0.03f),
            highlightTint = floatArrayOf(0.02f, 0.02f, 0.00f),
            fadeLift = 0.005f,
            sCurveStrength = 0.42f,
            lutSaturation = 0.58f,
            swatchColors = listOf(0xFF20252B, 0xFF6B7785, 0xFFCBD5E1)
        )
    ),
    CYBER_NEON(
        label = "Cyber Neon",
        tagline = "Night Split",
        params = CinemaLutParams(
            row0 = floatArrayOf(1.06f, -0.05f, 0.04f),
            row1 = floatArrayOf(-0.03f, 0.99f, 0.06f),
            row2 = floatArrayOf(0.05f, 0.04f, 1.09f),
            shadowTint = floatArrayOf(-0.09f, 0.05f, 0.14f),
            highlightTint = floatArrayOf(0.12f, -0.04f, 0.13f),
            fadeLift = 0.005f,
            sCurveStrength = 0.22f,
            lutSaturation = 1.22f,
            swatchColors = listOf(0xFF00B8D4, 0xFF6C63FF, 0xFFFF2A85)
        )
    ),
    GOLDEN_HOUR(
        label = "Golden Hour",
        tagline = "Amber Glow",
        params = CinemaLutParams(
            row0 = floatArrayOf(1.08f, 0.05f, -0.06f),
            row1 = floatArrayOf(0.03f, 1.02f, -0.03f),
            row2 = floatArrayOf(-0.05f, -0.02f, 0.92f),
            shadowTint = floatArrayOf(0.04f, 0.01f, -0.04f),
            highlightTint = floatArrayOf(0.15f, 0.08f, -0.09f),
            fadeLift = 0.02f,
            sCurveStrength = 0.16f,
            lutSaturation = 1.12f,
            swatchColors = listOf(0xFF8C4A19, 0xFFE69F3E, 0xFFFFE082)
        )
    ),
    VINTAGE_70S(
        label = "Retro 70s",
        tagline = "Matte Warm",
        params = CinemaLutParams(
            row0 = floatArrayOf(0.98f, 0.07f, -0.03f),
            row1 = floatArrayOf(0.02f, 0.99f, 0.00f),
            row2 = floatArrayOf(-0.04f, 0.03f, 0.89f),
            shadowTint = floatArrayOf(0.04f, 0.02f, -0.03f),
            highlightTint = floatArrayOf(0.09f, 0.05f, -0.06f),
            fadeLift = 0.055f,
            sCurveStrength = 0.12f,
            lutSaturation = 0.84f,
            swatchColors = listOf(0xFF6E5740, 0xFFB8926A, 0xFFEAD4B4)
        )
    )
}

object CinemaLutEngine {

    /**
     * Evaluates a smooth cubic-Hermite 5-point curve defined at knots [0.00, 0.25, 0.50, 0.75, 1.00].
     * Mirrors the exact GLSL eval5PointCurve() shader function.
     */
    fun eval5PointCurve(
        x: Float,
        knots: FloatArray,
        minY: Float,
        maxY: Float
    ): Float {
        if (knots.size < 5) return x.coerceIn(minY, maxY)
        val cx = x.coerceIn(0f, 1f)
        val scaled = cx * 4f
        val idx = scaled.toInt().coerceIn(0, 3)
        val u = (scaled - idx).coerceIn(0f, 1f)

        val prev = knots[(idx - 1).coerceAtLeast(0)]
        val a = knots[idx]
        val b = knots[idx + 1]
        val next = knots[(idx + 2).coerceAtMost(4)]

        val m0 = if (idx == 0) (b - a) else 0.5f * (b - prev)
        val m1 = if (idx == 3) (b - a) else 0.5f * (next - a)

        val u2 = u * u
        val u3 = u2 * u
        val h00 = 2f * u3 - 3f * u2 + 1f
        val h10 = u3 - 2f * u2 + u
        val h01 = -2f * u3 + 3f * u2
        val h11 = u3 - u2
        return (h00 * a + h10 * m0 + h01 * b + h11 * m1).coerceIn(minY, maxY)
    }

    /**
     * Derives representative shadow, midtone, and highlight swatch ARGB colors from [params]
     * for displaying a personalized custom LUT badge.
     */
    fun computeSwatchColors(params: CinemaLutParams): List<Long> {
        val out = FloatArray(3)
        val samples = listOf(
            floatArrayOf(0.18f, 0.22f, 0.30f),
            floatArrayOf(0.55f, 0.50f, 0.45f),
            floatArrayOf(0.88f, 0.80f, 0.68f)
        )
        return samples.map { s ->
            applyLutToRgb(s[0], s[1], s[2], params, 1f, out)
            val r = (out[0] * 255f).roundToInt().coerceIn(0, 255)
            val g = (out[1] * 255f).roundToInt().coerceIn(0, 255)
            val b = (out[2] * 255f).roundToInt().coerceIn(0, 255)
            ((0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong())
        }
    }

    /**
     * Generates a standard Adobe .cube 3D LUT lattice string (e.g. 17x17x17) from [params].
     */
    fun generateCube3dLutText(
        title: String,
        params: CinemaLutParams,
        gridSize: Int = 17
    ): String {
        val n = gridSize.coerceIn(5, 33)
        val out = FloatArray(3)
        return buildString {
            appendLine("TITLE \"${title.replace("\"", "")}\"")
            appendLine("LUT_3D_SIZE $n")
            appendLine("DOMAIN_MIN 0.0 0.0 0.0")
            appendLine("DOMAIN_MAX 1.0 1.0 1.0")
            for (bIdx in 0 until n) {
                val b = bIdx.toFloat() / (n - 1).toFloat()
                for (gIdx in 0 until n) {
                    val g = gIdx.toFloat() / (n - 1).toFloat()
                    for (rIdx in 0 until n) {
                        val r = rIdx.toFloat() / (n - 1).toFloat()
                        applyLutToRgb(r, g, b, params, 1f, out)
                        append(String.format(java.util.Locale.US, "%.5f %.5f %.5f", out[0], out[1], out[2]))
                        append('\n')
                    }
                }
            }
        }
    }

    /**
     * Applies [preset] at normalized [intensity] (0f..1f) onto normalized RGB values (0f..1f).
     */
    fun applyLutToRgb(
        r: Float,
        g: Float,
        b: Float,
        preset: CinemaLutPreset,
        intensity: Float,
        outRgb: FloatArray
    ) {
        if (preset == CinemaLutPreset.NONE) {
            outRgb[0] = r.coerceIn(0f, 1f)
            outRgb[1] = g.coerceIn(0f, 1f)
            outRgb[2] = b.coerceIn(0f, 1f)
            return
        }
        applyLutToRgb(r, g, b, preset.params, intensity, outRgb)
    }

    /**
     * Applies arbitrary [CinemaLutParams] (3x3 color matrix, split-tone, luma saturation curve,
     * 5-point tone curve, S-curve, matte lift) at [intensity] (0f..1f) onto normalized RGB.
     * Mirrors the exact GLSL pipeline in UltraEnhanceGlEffect.ENHANCE_FRAGMENT_SHADER.
     */
    fun applyLutToRgb(
        r: Float,
        g: Float,
        b: Float,
        params: CinemaLutParams,
        intensity: Float,
        outRgb: FloatArray
    ) {
        val alpha = intensity.coerceIn(0f, 1f)
        if (alpha <= 0.005f) {
            outRgb[0] = r.coerceIn(0f, 1f)
            outRgb[1] = g.coerceIn(0f, 1f)
            outRgb[2] = b.coerceIn(0f, 1f)
            return
        }

        val cr = r.coerceIn(0f, 1f)
        val cg = g.coerceIn(0f, 1f)
        val cb = b.coerceIn(0f, 1f)
        val luma = cr * 0.2126f + cg * 0.7152f + cb * 0.0722f

        val row0 = params.row0
        val row1 = params.row1
        val row2 = params.row2
        var gr = (row0[0] * cr + row0[1] * cg + row0[2] * cb).coerceIn(0f, 1f)
        var gg = (row1[0] * cr + row1[1] * cg + row1[2] * cb).coerceIn(0f, 1f)
        var gb = (row2[0] * cr + row2[1] * cg + row2[2] * cb).coerceIn(0f, 1f)

        val invLuma = 1f - luma
        val shW = invLuma * invLuma
        val hiW = luma * luma
        gr += params.shadowTint[0] * shW + params.highlightTint[0] * hiW
        gg += params.shadowTint[1] * shW + params.highlightTint[1] * hiW
        gb += params.shadowTint[2] * shW + params.highlightTint[2] * hiW

        gr = gr.coerceIn(0f, 1f)
        gg = gg.coerceIn(0f, 1f)
        gb = gb.coerceIn(0f, 1f)

        val gLuma = gr * 0.2126f + gg * 0.7152f + gb * 0.0722f
        val satCurveMult = if (params.hasCustomSaturationCurve()) {
            eval5PointCurve(gLuma, params.saturationCurve, 0f, 2f)
        } else 1f
        val sat = (params.lutSaturation * satCurveMult).coerceIn(0f, 2.2f)
        gr = (gLuma + (gr - gLuma) * sat).coerceIn(0f, 1f)
        gg = (gLuma + (gg - gLuma) * sat).coerceIn(0f, 1f)
        gb = (gLuma + (gb - gLuma) * sat).coerceIn(0f, 1f)

        if (params.hasCustomToneCurve()) {
            gr = eval5PointCurve(gr, params.toneCurve, 0f, 1f)
            gg = eval5PointCurve(gg, params.toneCurve, 0f, 1f)
            gb = eval5PointCurve(gb, params.toneCurve, 0f, 1f)
        }

        val curveAmt = params.sCurveStrength
        if (curveAmt > 0.001f) {
            val invCurve = 1f - curveAmt
            gr = gr * invCurve + (gr * gr * (3f - 2f * gr)) * curveAmt
            gg = gg * invCurve + (gg * gg * (3f - 2f * gg)) * curveAmt
            gb = gb * invCurve + (gb * gb * (3f - 2f * gb)) * curveAmt
        }

        val lift = params.fadeLift
        if (lift > 0.0001f) {
            val invLift = 1f - lift
            gr = (gr * invLift + lift).coerceIn(0f, 1f)
            gg = (gg * invLift + lift).coerceIn(0f, 1f)
            gb = (gb * invLift + lift).coerceIn(0f, 1f)
        }

        val invAlpha = 1f - alpha
        outRgb[0] = (cr * invAlpha + gr * alpha).coerceIn(0f, 1f)
        outRgb[1] = (cg * invAlpha + gg * alpha).coerceIn(0f, 1f)
        outRgb[2] = (cb * invAlpha + gb * alpha).coerceIn(0f, 1f)
    }

    /**
     * Generates a graded copy of [source] with [preset] applied at [intensity].
     */
    fun applyLutToBitmap(
        source: Bitmap,
        preset: CinemaLutPreset,
        intensity: Float
    ): Bitmap {
        if (preset == CinemaLutPreset.NONE) {
            val w = source.width.coerceAtLeast(1)
            val h = source.height.coerceAtLeast(1)
            val pixels = IntArray(w * h)
            source.getPixels(pixels, 0, w, 0, 0, w, h)
            return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        }
        return applyLutToBitmap(source, preset.params, intensity)
    }

    /**
     * Generates a graded copy of [source] with custom [params] applied at [intensity].
     */
    fun applyLutToBitmap(
        source: Bitmap,
        params: CinemaLutParams,
        intensity: Float
    ): Bitmap {
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val alpha = intensity.coerceIn(0f, 1f)
        if (alpha > 0.005f) {
            val rgb = FloatArray(3)
            for (i in pixels.indices) {
                val c = pixels[i]
                val a = (c ushr 24) and 0xFF
                val r = ((c shr 16) and 0xFF) / 255f
                val g = ((c shr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                applyLutToRgb(r, g, b, params, alpha, rgb)
                val ir = (rgb[0] * 255f).roundToInt().coerceIn(0, 255)
                val ig = (rgb[1] * 255f).roundToInt().coerceIn(0, 255)
                val ib = (rgb[2] * 255f).roundToInt().coerceIn(0, 255)
                pixels[i] = (a shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Applies either an imported `.cube` 3D LUT or a parametric [CustomCinemaLutPreset] to [source].
     */
    fun applyCustomLutToBitmap(
        source: Bitmap,
        preset: CustomCinemaLutPreset,
        intensity: Float
    ): Bitmap {
        val cubeLut = if (preset.isCubeLut) {
            CubeLutRegistry.getOrLoad(preset.cubeFilePath, preset.name)
        } else {
            null
        }
        return if (cubeLut != null) {
            cubeLut.applyToBitmap(source, intensity)
        } else {
            applyLutToBitmap(source, preset.params, intensity)
        }
    }
}

/**
 * Precision trim range in milliseconds for cutting the beginning and/or end of a video.
 * [endMs] == null represents the full duration of the video.
 */
data class TrimRange(
    val startMs: Long = 0L,
    val endMs: Long? = null
) {
    fun effectiveStartMs(totalDurationMs: Long): Long {
        if (totalDurationMs <= 0L) return 0L
        val minDur = minOf(MIN_TRIM_DURATION_MS, totalDurationMs)
        val maxStart = (totalDurationMs - minDur).coerceAtLeast(0L)
        return startMs.coerceIn(0L, maxStart)
    }

    fun effectiveEndMs(totalDurationMs: Long): Long {
        if (totalDurationMs <= 0L) return 0L
        val effStart = effectiveStartMs(totalDurationMs)
        val minDur = minOf(MIN_TRIM_DURATION_MS, totalDurationMs)
        val rawEnd = (endMs ?: totalDurationMs).coerceIn(0L, totalDurationMs)
        val minEnd = (effStart + minDur).coerceAtMost(totalDurationMs)
        return rawEnd.coerceAtLeast(minEnd)
    }

    fun effectiveDurationMs(totalDurationMs: Long): Long {
        if (totalDurationMs <= 0L) return 0L
        return (effectiveEndMs(totalDurationMs) - effectiveStartMs(totalDurationMs)).coerceAtLeast(0L)
    }

    fun isTrimmed(totalDurationMs: Long): Boolean {
        if (totalDurationMs <= 0L) return false
        val effStart = effectiveStartMs(totalDurationMs)
        val effEnd = effectiveEndMs(totalDurationMs)
        return effStart >= TRIM_EPSILON_MS || (totalDurationMs - effEnd) >= TRIM_EPSILON_MS
    }

    val hasActiveTrim: Boolean
        get() = startMs >= TRIM_EPSILON_MS || endMs != null

    companion object {
        const val MIN_TRIM_DURATION_MS = 500L
        const val TRIM_EPSILON_MS = 50L

        fun formatPreciseTimecode(ms: Long): String {
            val safe = ms.coerceAtLeast(0L)
            val totalSeconds = safe / 1000L
            val minutes = totalSeconds / 60L
            val seconds = totalSeconds % 60L
            val hundredths = (safe % 1000L) / 10L
            return String.format(java.util.Locale.US, "%02d:%02d.%02d", minutes, seconds, hundredths)
        }
    }
}

data class EnhancementConfig(
    val strength: Float = 0.75f,
    val lanczosEnabled: Boolean = true,
    val stabilizationMode: StabilizationMode = StabilizationMode.OFF,
    val deblurMode: DeblurMode = DeblurMode.OFF,
    val autoUnsharpEnabled: Boolean = true,
    val sharpenAmount: Float = 0.55f,
    val denoiseAmount: Float = 0.30f,
    val temporalDenoiseAmount: Float = 0f,
    val temporalDenoisePreviewEnabled: Boolean = true,
    val contrastDelta: Float = 0.08f,
    val saturationDelta: Float = 0.10f,
    val brightnessDelta: Float = 0.02f,
    val warmthDelta: Float = 0f,
    val cinemaLut: CinemaLutPreset = CinemaLutPreset.NONE,
    val activeCustomLut: CustomCinemaLutPreset? = null,
    val cinemaLutIntensity: Float = 0.85f,
    val trimRange: TrimRange = TrimRange(),
    val playbackSpeed: Float = 1.0f,
    val preserveAudioPitch: Boolean = true,
    val cropPreset: CropPreset = CropPreset.ORIGINAL,
    val cropRect: CropRect = CropRect(),
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val audioGainDb: Float = 0f,
    val audioNormalization: AudioNormalizationMode = AudioNormalizationMode.OFF,
    val audioDenoise: AudioDenoiseMode = AudioDenoiseMode.OFF,
    val vocalClarity: VocalClarityMode = VocalClarityMode.OFF,
    val metadataEdit: VideoMetadataEdit = VideoMetadataEdit(),
    val exportQuality: ExportQuality = ExportQuality.HIGH,
    val customBitrateMbps: Float? = null,
    val exportAudioCodec: ExportAudioCodec = ExportAudioCodec.AAC,
    val exportContainerFormat: ExportContainerFormat = ExportContainerFormat.MP4,
    val exportVideoCodec: ExportVideoCodec = ExportVideoCodec.H264,
    val hardwareMode: OfflineHardwareMode = OfflineHardwareMode.GPU,
    val targetFrameRate: ExportFrameRate = ExportFrameRate.FPS_30,
    val frameInterpolationMode: FrameInterpolationMode = FrameInterpolationMode.OPTICAL_FLOW,
    val preserveAudio: Boolean = true,
    val performanceMode: PerformanceMode = PerformanceMode.BALANCED,
    val powerSaveMode: Boolean = false,
    val autoThermalGuard: Boolean = true
) {
    fun resolvePowerProfile(
        totalCpuCores: Int = Runtime.getRuntime().availableProcessors()
    ): ProcessingPowerProfile = ProcessingPowerProfile.resolve(
        powerSaveMode = powerSaveMode,
        performanceMode = performanceMode,
        totalCpuCores = totalCpuCores
    )

    val effectivePowerLabel: String
        get() = if (powerSaveMode) {
            "Power Save (${resolvePowerProfile().workerThreadCount}T)"
        } else {
            performanceMode.label
        }

    fun effectiveVideoBitrateMbps(target: TargetResolution): Float {
        val raw = customBitrateMbps ?: exportQuality.mbpsFor(target)
        return raw.coerceIn(minBitrateMbpsFor(target), maxBitrateMbpsFor(target))
    }

    fun effectiveVideoBitrateBps(target: TargetResolution): Int =
        (effectiveVideoBitrateMbps(target) * 1_000_000f).roundToInt()

    fun isCustomBitrateActive(target: TargetResolution): Boolean {
        val mbps = customBitrateMbps ?: return false
        return ExportQuality.entries.none { kotlin.math.abs(it.mbpsFor(target) - mbps) < 0.25f }
    }

    fun effectiveExportContainer(): ExportContainerFormat =
        if (exportAudioCodec == ExportAudioCodec.PCM && preserveAudio) {
            ExportContainerFormat.MKV
        } else {
            exportContainerFormat
        }

    fun effectiveExportVideoCodec(): ExportVideoCodec =
        if (effectiveExportContainer() == ExportContainerFormat.MKV) {
            ExportVideoCodec.H264
        } else {
            exportVideoCodec
        }

    fun estimatedAudioBitrateBps(hasAudio: Boolean): Long =
        if (!preserveAudio || !hasAudio) 0L else exportAudioCodec.nominalBitrateBps

    fun estimateOutputSizeBytes(
        target: TargetResolution,
        outputDurationMs: Long,
        hasAudio: Boolean
    ): Long {
        if (outputDurationMs <= 0L) return 0L
        val durationSec = outputDurationMs.toDouble() / 1000.0
        val totalBps = effectiveVideoBitrateBps(target).toLong() + estimatedAudioBitrateBps(hasAudio)
        val rawBytes = ((totalBps.toDouble() / 8.0) * durationSec).roundToLong()
        return rawBytes.coerceAtLeast(1L)
    }
    /** Effective sharpening intensity scaled by master strength. */
    val effectiveSharpen: Float
        get() = (sharpenAmount * strength).coerceIn(0f, 1.2f)

    /** Effective directional motion de-blur intensity scaled gently by master strength. */
    val effectiveDeblur: Float
        get() = if (deblurMode == DeblurMode.OFF) {
            0f
        } else {
            (deblurMode.baseIntensity * strength.coerceAtLeast(0.50f)).coerceIn(0f, 1.0f)
        }

    /** Effective spatial denoise intensity scaled by master strength. */
    val effectiveDenoise: Float
        get() = (denoiseAmount * strength).coerceIn(0f, 1.0f)

    /** Effective AI motion-adaptive temporal denoise intensity for low-light grain suppression. */
    val effectiveTemporalDenoise: Float
        get() = if (temporalDenoiseAmount <= 0.005f) {
            0f
        } else {
            (temporalDenoiseAmount * strength.coerceAtLeast(0.45f)).coerceIn(0f, 1.0f)
        }

    /** Human-readable intensity tier for low-light temporal denoising. */
    val temporalDenoiseTierLabel: String
        get() = when {
            temporalDenoiseAmount <= 0.01f -> "Off"
            temporalDenoiseAmount < 0.35f -> "Light Grain"
            temporalDenoiseAmount < 0.70f -> "Low-Light"
            else -> "Max Clean"
        }

    /** Effective contrast multiplier (1.0 = neutral). */
    val effectiveContrast: Float
        get() = (1f + contrastDelta * strength.coerceAtLeast(0.35f)).coerceIn(0.55f, 1.65f)

    /** Effective saturation multiplier (1.0 = neutral). */
    val effectiveSaturation: Float
        get() = (1f + saturationDelta * strength.coerceAtLeast(0.35f)).coerceIn(0.30f, 1.75f)

    /** Effective brightness additive offset (0.0 = neutral). */
    val effectiveBrightness: Float
        get() = (brightnessDelta * strength.coerceAtLeast(0.35f)).coerceIn(-0.30f, 0.30f)

    /** Effective color temperature warmth (-0.30 cool to +0.30 warm). */
    val effectiveWarmth: Float
        get() = warmthDelta.coerceIn(-0.30f, 0.30f)

    /** Effective cinema LUT blend intensity (0.0 = bypass, 1.0 = full grade). */
    val effectiveLutIntensity: Float
        get() = if (activeCustomLut == null && cinemaLut == CinemaLutPreset.NONE) {
            0f
        } else {
            cinemaLutIntensity.coerceIn(0f, 1f)
        }

    val isLutActive: Boolean
        get() = (activeCustomLut != null || cinemaLut != CinemaLutPreset.NONE) && effectiveLutIntensity > 0.005f

    val activeLutParams: CinemaLutParams
        get() = activeCustomLut?.params ?: cinemaLut.params

    val activeCubeLut: CubeLut3D?
        get() {
            val custom = activeCustomLut ?: return null
            if (!custom.isCubeLut) return null
            return CubeLutRegistry.getOrLoad(custom.cubeFilePath, custom.name)
        }

    val activeLutLabel: String
        get() = activeCustomLut?.name ?: cinemaLut.label

    val activeLutTagline: String
        get() = activeCustomLut?.tagline ?: cinemaLut.tagline

    val effectivePlaybackSpeed: Float
        get() = playbackSpeed.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED)

    val hasTrimEdits: Boolean
        get() = trimRange.hasActiveTrim

    val hasSpeedEdits: Boolean
        get() = kotlin.math.abs(effectivePlaybackSpeed - 1.0f) >= SPEED_EPSILON

    val hasGeometryEdits: Boolean
        get() = cropRect.isCropped || (rotationDegrees % 360 != 0) || flipHorizontal || flipVertical

    val hasColorEdits: Boolean
        get() = kotlin.math.abs(brightnessDelta - 0.02f) > 0.005f ||
            kotlin.math.abs(contrastDelta - 0.08f) > 0.005f ||
            kotlin.math.abs(saturationDelta - 0.10f) > 0.005f ||
            kotlin.math.abs(warmthDelta) > 0.005f ||
            isLutActive

    val hasAudioEdits: Boolean
        get() = !preserveAudio ||
            audioNormalization != AudioNormalizationMode.OFF ||
            audioDenoise != AudioDenoiseMode.OFF ||
            vocalClarity != VocalClarityMode.OFF ||
            kotlin.math.abs(audioGainDb) > 0.2f

    /**
     * Computes final output duration after applying both trim range and playback speed time-stretching.
     */
    fun computeOutputDurationMs(sourceDurationMs: Long): Long {
        if (sourceDurationMs <= 0L) return 0L
        val trimmedMs = if (trimRange.isTrimmed(sourceDurationMs)) {
            trimRange.effectiveDurationMs(sourceDurationMs)
        } else {
            sourceDurationMs
        }
        val speed = effectivePlaybackSpeed.toDouble()
        return (trimmedMs.toDouble() / speed).roundToLong().coerceAtLeast(1L)
    }

    /**
     * Computes cropped and rotated source dimensions before final 2K/4K upscaling.
     */
    fun computeEditedSourceDimensions(sourceWidth: Int, sourceHeight: Int): Pair<Int, Int> {
        val croppedW = (sourceWidth * cropRect.widthFraction).roundToInt().coerceAtLeast(2)
        val croppedH = (sourceHeight * cropRect.heightFraction).roundToInt().coerceAtLeast(2)
        val normalizedRot = ((rotationDegrees % 360) + 360) % 360
        return if (normalizedRot == 90 || normalizedRot == 270) {
            croppedH to croppedW
        } else {
            croppedW to croppedH
        }
    }

    fun activeFilterSummary(): List<String> = buildList {
        if (trimRange.hasActiveTrim) add("Trimmed")
        if (hasSpeedEdits) add("Speed ${formatSpeedLabel(effectivePlaybackSpeed)}")
        if (cropRect.isCropped) {
            add(if (cropPreset != CropPreset.ORIGINAL) "Crop ${cropPreset.label}" else "Cropped")
        }
        val normRot = ((rotationDegrees % 360) + 360) % 360
        if (normRot != 0) add("${normRot}°")
        if (flipHorizontal) add("Flip H")
        if (flipVertical) add("Flip V")
        if (lanczosEnabled) add("Lanczos")
        if (stabilizationMode != StabilizationMode.OFF) add("Deshake ${stabilizationMode.label}")
        if (deblurMode != DeblurMode.OFF) add("De-Blur ${deblurMode.label}")
        if (effectiveSharpen > 0.02f) {
            val tag = if (autoUnsharpEnabled) "Auto Sharp" else "Sharp"
            add("$tag ${(effectiveSharpen * 100).roundToInt()}%")
        }
        if (effectiveDenoise > 0.02f) add("Denoise")
        if (effectiveTemporalDenoise > 0.02f) {
            add("AI Temp NR ${(temporalDenoiseAmount * 100f).roundToInt()}%")
        }
        if (kotlin.math.abs(contrastDelta) > 0.005f) add("Contrast")
        if (kotlin.math.abs(saturationDelta) > 0.005f) add("Saturation")
        if (kotlin.math.abs(brightnessDelta) > 0.005f) add("Brightness")
        if (kotlin.math.abs(warmthDelta) > 0.005f) add("Warmth")
        if (isLutActive) {
            add("LUT $activeLutLabel")
        }
        ColorGradingPreset.matchConfig(this@EnhancementConfig)?.let { grade ->
            add("Grade ${grade.label}")
        }
        if (!preserveAudio) {
            add("Muted")
        } else {
            if (audioDenoise != AudioDenoiseMode.OFF) {
                add("Audio NR ${audioDenoise.label}")
            }
            if (vocalClarity != VocalClarityMode.OFF) {
                add("Voice ${vocalClarity.label}")
            }
            if (audioNormalization != AudioNormalizationMode.OFF) {
                add("Norm ${audioNormalization.label}")
            }
            if (kotlin.math.abs(audioGainDb) >= 0.5f) {
                val sign = if (audioGainDb > 0f) "+" else ""
                add("Audio ${sign}${audioGainDb.roundToInt()}dB")
            }
        }
        if (hardwareMode != OfflineHardwareMode.GPU) {
            add(hardwareMode.badge)
        }
        if (targetFrameRate != ExportFrameRate.FPS_30) {
            add(targetFrameRate.label)
            if (frameInterpolationMode != FrameInterpolationMode.BLEND) {
                add(frameInterpolationMode.label)
            }
        }
        if (effectiveExportVideoCodec() == ExportVideoCodec.H265) {
            add("HEVC")
        }
        if (metadataEdit.hasAnyMetadata) add("Tags")
    }

    companion object {
        const val MIN_PLAYBACK_SPEED = 0.25f
        const val MAX_PLAYBACK_SPEED = 4.0f
        const val SPEED_EPSILON = 0.02f

        /**
         * Deterministic motion-adaptive, shadow-boosted temporal denoise weight helper
         * shared by CPU/RAM pipelines and unit tests (mirrors UltraEnhanceGlEffect GLSL math).
         */
        fun computeTemporalBlendWeight(
            currLuma: Float,
            prevLuma: Float,
            chromaDeltaSq: Float,
            amount: Float
        ): Float {
            if (amount <= 0.005f) return 0f
            val a = amount.coerceIn(0f, 1f)
            val shadowBoost = (1f + (1f - currLuma.coerceIn(0f, 1f)).let { it * it } * 1.15f)
            val dL = currLuma - prevLuma
            val sigmaL = (0.0018f + a * 0.0115f) * shadowBoost
            val sigmaC = (0.0035f + a * 0.0180f) * shadowBoost
            val dist = (dL * dL) / sigmaL + chromaDeltaSq / sigmaC
            val motionGate = kotlin.math.exp(-dist).coerceIn(0f, 1f)
            val maxBlend = (0.18f + a * 0.64f).coerceIn(0f, 0.82f)
            return motionGate * maxBlend
        }

        fun minBitrateMbpsFor(target: TargetResolution): Float = when (target) {
            TargetResolution.RES_2K -> 6f
            TargetResolution.RES_4K -> 12f
        }

        fun maxBitrateMbpsFor(target: TargetResolution): Float = when (target) {
            TargetResolution.RES_2K -> 50f
            TargetResolution.RES_4K -> 80f
        }

        fun formatBitrateMbps(mbps: Float): String {
            val rounded = mbps.roundToInt()
            return if (kotlin.math.abs(mbps - rounded) < 0.05f) {
                "$rounded Mbps"
            } else {
                String.format(java.util.Locale.US, "%.1f Mbps", mbps)
            }
        }

        fun formatSpeedLabel(speed: Float): String {
            val clamped = speed.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED)
            val roundedHundredths = (clamped * 100f).roundToInt()
            return when {
                roundedHundredths % 100 == 0 -> "${roundedHundredths / 100}x"
                roundedHundredths % 10 == 0 -> String.format(java.util.Locale.US, "%.1fx", roundedHundredths / 100f)
                else -> String.format(java.util.Locale.US, "%.2fx", roundedHundredths / 100f)
            }
        }

        fun speedCategoryLabel(speed: Float): String {
            val clamped = speed.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED)
            return when {
                clamped <= 1.0f - SPEED_EPSILON -> "Slow-Mo"
                clamped >= 1.0f + SPEED_EPSILON -> "Fast-Forward"
                else -> "Normal Speed"
            }
        }
    }
}

data class VideoMetadata(
    val uri: Uri,
    val displayName: String,
    val formatLabel: String,
    val mimeType: String,
    val rawWidth: Int,
    val rawHeight: Int,
    val rotationDegrees: Int,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val bitrateBps: Long,
    val hasAudio: Boolean,
    val warningMessage: String? = null
) {
    val displayWidth: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) rawHeight else rawWidth

    val displayHeight: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) rawWidth else rawHeight

    val aspectRatio: Float
        get() = if (displayHeight > 0) displayWidth.toFloat() / displayHeight.toFloat() else 16f / 9f

    val resolutionText: String
        get() = "$displayWidth × $displayHeight"
}

data class EnhancedVideoResult(
    val outputFile: File,
    val outputUri: Uri,
    val targetResolution: TargetResolution,
    val outputWidth: Int,
    val outputHeight: Int,
    val outputSizeBytes: Long,
    val durationMs: Long,
    val processingTimeMs: Long,
    val appliedConfig: EnhancementConfig,
    val savedToGallery: Boolean = false,
    val savedLocationLabel: String? = null,
    val historyId: Long? = null,
    val originalAvailable: Boolean = true
) {
    val resolutionText: String
        get() = "$outputWidth × $outputHeight"
}

enum class BatchItemStatus {
    PENDING,
    ANALYZING,
    PROCESSING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class BatchQueueItem(
    val id: String,
    val source: VideoMetadata,
    val status: BatchItemStatus = BatchItemStatus.PENDING,
    val progressPercent: Int = 0,
    val stageLabel: String = "",
    val clarityScore: Int? = null,
    val appliedUnsharpPercent: Int? = null,
    val result: EnhancedVideoResult? = null,
    val errorMessage: String? = null
)

sealed interface EnhanceUiState {
    data class Empty(
        val errorMessage: String? = null
    ) : EnhanceUiState

    data class Ready(
        val source: VideoMetadata,
        val config: EnhancementConfig,
        val clarityState: ClarityAnalysisState = ClarityAnalysisState.Idle,
        val inlineNotice: String? = null
    ) : EnhanceUiState

    data class Processing(
        val source: VideoMetadata,
        val target: TargetResolution,
        val config: EnhancementConfig,
        val targetWidth: Int,
        val targetHeight: Int,
        val progressPercent: Int,
        val stageLabel: String,
        val elapsedMs: Long,
        val estimatedRemainingMs: Long?,
        val thermalSnapshot: ThermalSnapshot = ThermalSnapshot()
    ) : EnhanceUiState

    data class Completed(
        val source: VideoMetadata,
        val result: EnhancedVideoResult,
        val config: EnhancementConfig,
        val isSaving: Boolean = false,
        val fromBatchQueue: Boolean = false
    ) : EnhanceUiState

    data class BatchQueue(
        val items: List<BatchQueueItem>,
        val config: EnhancementConfig,
        val targetResolution: TargetResolution = TargetResolution.RES_4K,
        val isRunning: Boolean = false,
        val isFinished: Boolean = false,
        val isSavingAll: Boolean = false,
        val activeIndex: Int = -1,
        val autoSaveToGallery: Boolean = true,
        val elapsedMs: Long = 0L,
        val thermalSnapshot: ThermalSnapshot = ThermalSnapshot(),
        val noticeMessage: String? = null
    ) : EnhanceUiState {
        val totalCount: Int get() = items.size
        val completedCount: Int get() = items.count { it.status == BatchItemStatus.COMPLETED }
        val failedCount: Int get() = items.count { it.status == BatchItemStatus.FAILED }
        val cancelledCount: Int get() = items.count { it.status == BatchItemStatus.CANCELLED }
        val pendingCount: Int get() = items.count { it.status == BatchItemStatus.PENDING }
        val unsavedCompletedCount: Int
            get() = items.count { it.status == BatchItemStatus.COMPLETED && it.result?.savedToGallery != true }

        val overallProgressFraction: Float
            get() {
                if (items.isEmpty()) return 0f
                val sum = items.sumOf { item ->
                    when (item.status) {
                        BatchItemStatus.COMPLETED, BatchItemStatus.FAILED -> 1.0
                        BatchItemStatus.PROCESSING -> (item.progressPercent.coerceIn(0, 100) / 100.0)
                        BatchItemStatus.ANALYZING -> 0.04
                        BatchItemStatus.PENDING, BatchItemStatus.CANCELLED -> 0.0
                    }
                }
                return (sum / items.size.toDouble()).toFloat().coerceIn(0f, 1f)
            }
    }

    data class Error(
        val source: VideoMetadata?,
        val config: EnhancementConfig,
        val failedTarget: TargetResolution?,
        val title: String,
        val details: String
    ) : EnhanceUiState
}

/**
 * One-tap preset enhancement profiles combining upscaling, sharpening, spatial/temporal
 * denoising, color grading, stabilization, de-blur, and recommended target resolution/FPS.
 */
enum class EnhancementPresetProfile(
    val title: String,
    val subtitle: String,
    val badge: String,
    val recommendedTarget: TargetResolution,
    val strength: Float,
    val lanczosEnabled: Boolean,
    val sharpenAmount: Float,
    val denoiseAmount: Float,
    val temporalDenoiseAmount: Float,
    val contrastDelta: Float,
    val saturationDelta: Float,
    val brightnessDelta: Float,
    val warmthDelta: Float,
    val cinemaLut: CinemaLutPreset,
    val cinemaLutIntensity: Float,
    val stabilizationMode: StabilizationMode,
    val deblurMode: DeblurMode,
    val exportQuality: ExportQuality,
    val targetFrameRate: ExportFrameRate?,
    val accentHex: Long
) {
    CINEMATIC_4K(
        title = "Cinematic 4K",
        subtitle = "Film LUT • Rich depth",
        badge = "4K • LUT",
        recommendedTarget = TargetResolution.RES_4K,
        strength = 0.85f,
        lanczosEnabled = true,
        sharpenAmount = 0.48f,
        denoiseAmount = 0.18f,
        temporalDenoiseAmount = 0.22f,
        contrastDelta = 0.12f,
        saturationDelta = 0.08f,
        brightnessDelta = 0.01f,
        warmthDelta = 0.04f,
        cinemaLut = CinemaLutPreset.KODAK_2383,
        cinemaLutIntensity = 0.85f,
        stabilizationMode = StabilizationMode.OFF,
        deblurMode = DeblurMode.OFF,
        exportQuality = ExportQuality.HIGH,
        targetFrameRate = null,
        accentHex = 0xFFE5A445
    ),
    ANIME_UPSCALE(
        title = "Anime Upscale",
        subtitle = "Crisp lines • Clean flats",
        badge = "4K • SHARP",
        recommendedTarget = TargetResolution.RES_4K,
        strength = 0.92f,
        lanczosEnabled = true,
        sharpenAmount = 0.78f,
        denoiseAmount = 0.42f,
        temporalDenoiseAmount = 0.35f,
        contrastDelta = 0.10f,
        saturationDelta = 0.20f,
        brightnessDelta = 0.02f,
        warmthDelta = 0f,
        cinemaLut = CinemaLutPreset.NONE,
        cinemaLutIntensity = 0.85f,
        stabilizationMode = StabilizationMode.OFF,
        deblurMode = DeblurMode.SUBTLE,
        exportQuality = ExportQuality.HIGH,
        targetFrameRate = null,
        accentHex = 0xFF38BDF8
    ),
    OLD_FOOTAGE(
        title = "Old Footage Restoration",
        subtitle = "De-grain • De-blur • Warm",
        badge = "NR 72%",
        recommendedTarget = TargetResolution.RES_2K,
        strength = 0.88f,
        lanczosEnabled = true,
        sharpenAmount = 0.42f,
        denoiseAmount = 0.58f,
        temporalDenoiseAmount = 0.72f,
        contrastDelta = 0.14f,
        saturationDelta = 0.12f,
        brightnessDelta = 0.05f,
        warmthDelta = 0.06f,
        cinemaLut = CinemaLutPreset.NONE,
        cinemaLutIntensity = 0.85f,
        stabilizationMode = StabilizationMode.LIGHT,
        deblurMode = DeblurMode.BALANCED,
        exportQuality = ExportQuality.HIGH,
        targetFrameRate = null,
        accentHex = 0xFFD97757
    ),
    NIGHT_CLEAN(
        title = "Night Low-Light",
        subtitle = "Deep grain clean • Lift",
        badge = "NR 85%",
        recommendedTarget = TargetResolution.RES_4K,
        strength = 0.82f,
        lanczosEnabled = true,
        sharpenAmount = 0.36f,
        denoiseAmount = 0.52f,
        temporalDenoiseAmount = 0.85f,
        contrastDelta = 0.06f,
        saturationDelta = 0.04f,
        brightnessDelta = 0.08f,
        warmthDelta = 0.01f,
        cinemaLut = CinemaLutPreset.NONE,
        cinemaLutIntensity = 0.85f,
        stabilizationMode = StabilizationMode.OFF,
        deblurMode = DeblurMode.OFF,
        exportQuality = ExportQuality.HIGH,
        targetFrameRate = null,
        accentHex = 0xFFA78BFA
    ),
    ACTION_CRISP(
        title = "Action Crisp",
        subtitle = "Stabilize • De-blur • 60fps",
        badge = "60 FPS",
        recommendedTarget = TargetResolution.RES_2K,
        strength = 0.85f,
        lanczosEnabled = true,
        sharpenAmount = 0.65f,
        denoiseAmount = 0.18f,
        temporalDenoiseAmount = 0.12f,
        contrastDelta = 0.10f,
        saturationDelta = 0.10f,
        brightnessDelta = 0.02f,
        warmthDelta = 0f,
        cinemaLut = CinemaLutPreset.NONE,
        cinemaLutIntensity = 0.85f,
        stabilizationMode = StabilizationMode.STANDARD,
        deblurMode = DeblurMode.STRONG,
        exportQuality = ExportQuality.HIGH,
        targetFrameRate = ExportFrameRate.FPS_60,
        accentHex = 0xFF34D399
    ),
    NATURAL_CLEAN(
        title = "Natural Clean",
        subtitle = "Balanced • True color",
        badge = "BALANCED",
        recommendedTarget = TargetResolution.RES_2K,
        strength = 0.65f,
        lanczosEnabled = true,
        sharpenAmount = 0.40f,
        denoiseAmount = 0.22f,
        temporalDenoiseAmount = 0.15f,
        contrastDelta = 0.04f,
        saturationDelta = 0.03f,
        brightnessDelta = 0.01f,
        warmthDelta = 0f,
        cinemaLut = CinemaLutPreset.NONE,
        cinemaLutIntensity = 0.85f,
        stabilizationMode = StabilizationMode.OFF,
        deblurMode = DeblurMode.OFF,
        exportQuality = ExportQuality.BALANCED,
        targetFrameRate = null,
        accentHex = 0xFF94A3B8
    );

    /**
     * Applies this preset's enhancement parameters onto [base] while preserving
     * clip-specific edits (trim, crop, rotation, speed, audio, hardware, and metadata).
     */
    fun applyTo(base: EnhancementConfig): EnhancementConfig = base.copy(
        strength = strength,
        lanczosEnabled = lanczosEnabled,
        autoUnsharpEnabled = false,
        sharpenAmount = sharpenAmount,
        denoiseAmount = denoiseAmount,
        temporalDenoiseAmount = temporalDenoiseAmount,
        contrastDelta = contrastDelta,
        saturationDelta = saturationDelta,
        brightnessDelta = brightnessDelta,
        warmthDelta = warmthDelta,
        cinemaLut = cinemaLut,
        activeCustomLut = null,
        cinemaLutIntensity = cinemaLutIntensity,
        stabilizationMode = stabilizationMode,
        deblurMode = deblurMode,
        exportQuality = exportQuality,
        customBitrateMbps = null,
        targetFrameRate = targetFrameRate ?: base.targetFrameRate
    )

    fun matches(config: EnhancementConfig): Boolean {
        val eps = 0.02f
        return config.activeCustomLut == null &&
            config.cinemaLut == cinemaLut &&
            config.lanczosEnabled == lanczosEnabled &&
            config.stabilizationMode == stabilizationMode &&
            config.deblurMode == deblurMode &&
            kotlin.math.abs(config.strength - strength) <= eps &&
            kotlin.math.abs(config.sharpenAmount - sharpenAmount) <= eps &&
            kotlin.math.abs(config.denoiseAmount - denoiseAmount) <= eps &&
            kotlin.math.abs(config.temporalDenoiseAmount - temporalDenoiseAmount) <= eps &&
            kotlin.math.abs(config.contrastDelta - contrastDelta) <= eps &&
            kotlin.math.abs(config.saturationDelta - saturationDelta) <= eps &&
            kotlin.math.abs(config.brightnessDelta - brightnessDelta) <= eps &&
            kotlin.math.abs(config.warmthDelta - warmthDelta) <= eps
    }

    companion object {
        fun matchConfig(config: EnhancementConfig): EnhancementPresetProfile? =
            entries.firstOrNull { it.matches(config) }
    }
}

/**
 * One-tap cinematic color grading presets (Cinematic, Warm, Cool, Vivid) applied inside the
 * Edit → Adjust color tab and Enhancement Filters panel without altering non-color edits.
 */
enum class ColorGradingPreset(
    val label: String,
    val subtitle: String,
    val contrastDelta: Float,
    val saturationDelta: Float,
    val brightnessDelta: Float,
    val warmthDelta: Float,
    val cinemaLut: CinemaLutPreset,
    val cinemaLutIntensity: Float,
    val swatchColors: List<Long>
) {
    CINEMATIC(
        label = "Cinematic",
        subtitle = "Film depth & teal-amber",
        contrastDelta = 0.16f,
        saturationDelta = -0.04f,
        brightnessDelta = -0.02f,
        warmthDelta = 0.04f,
        cinemaLut = CinemaLutPreset.TEAL_ORANGE,
        cinemaLutIntensity = 0.65f,
        swatchColors = listOf(0xFF0E4D64L, 0xFF26A69AL, 0xFFE59852L)
    ),
    WARM(
        label = "Warm",
        subtitle = "Golden sunlit tone",
        contrastDelta = 0.06f,
        saturationDelta = 0.10f,
        brightnessDelta = 0.03f,
        warmthDelta = 0.22f,
        cinemaLut = CinemaLutPreset.GOLDEN_HOUR,
        cinemaLutIntensity = 0.45f,
        swatchColors = listOf(0xFF7C3F1CL, 0xFFE58E35L, 0xFFFFD580L)
    ),
    COOL(
        label = "Cool",
        subtitle = "Crisp steel blue",
        contrastDelta = 0.08f,
        saturationDelta = -0.02f,
        brightnessDelta = 0.02f,
        warmthDelta = -0.22f,
        cinemaLut = CinemaLutPreset.NONE,
        cinemaLutIntensity = 0f,
        swatchColors = listOf(0xFF1D3557L, 0xFF457B9DL, 0xFF90E0EFL)
    ),
    VIVID(
        label = "Vivid",
        subtitle = "Bold punchy color",
        contrastDelta = 0.18f,
        saturationDelta = 0.34f,
        brightnessDelta = 0.04f,
        warmthDelta = 0.02f,
        cinemaLut = CinemaLutPreset.NONE,
        cinemaLutIntensity = 0f,
        swatchColors = listOf(0xFF00C853L, 0xFF00E5FFL, 0xFFFF4081L)
    );

    /**
     * Applies this color grade onto [base] while preserving upscaling, sharpening, denoising,
     * trim, crop, speed, audio, and export settings.
     */
    fun applyTo(base: EnhancementConfig): EnhancementConfig = base.copy(
        contrastDelta = contrastDelta,
        saturationDelta = saturationDelta,
        brightnessDelta = brightnessDelta,
        warmthDelta = warmthDelta,
        cinemaLut = cinemaLut,
        activeCustomLut = null,
        cinemaLutIntensity = cinemaLutIntensity
    )

    fun matches(config: EnhancementConfig): Boolean {
        val eps = 0.015f
        val lutMatches = config.activeCustomLut == null &&
            config.cinemaLut == cinemaLut &&
            (cinemaLut == CinemaLutPreset.NONE ||
                kotlin.math.abs(config.cinemaLutIntensity - cinemaLutIntensity) <= 0.03f)
        return lutMatches &&
            kotlin.math.abs(config.contrastDelta - contrastDelta) <= eps &&
            kotlin.math.abs(config.saturationDelta - saturationDelta) <= eps &&
            kotlin.math.abs(config.brightnessDelta - brightnessDelta) <= eps &&
            kotlin.math.abs(config.warmthDelta - warmthDelta) <= eps
    }

    companion object {
        fun matchConfig(config: EnhancementConfig): ColorGradingPreset? =
            entries.firstOrNull { it.matches(config) }
    }
}
