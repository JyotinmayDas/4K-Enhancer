package com.example

import com.example.engine.FrameClarityAnalyzer
import com.example.engine.Mp4MetadataWriter
import com.example.model.ClarityTier
import com.example.model.CropPreset
import com.example.model.EnhancementConfig
import com.example.model.TargetResolution
import com.example.model.VideoMetadataEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

class ExampleUnitTest {

    @Test
    fun `only 2K and 4K resolution targets exist`() {
        val targets = TargetResolution.entries
        assertEquals(2, targets.size)
        assertEquals(TargetResolution.RES_2K, targets[0])
        assertEquals(TargetResolution.RES_4K, targets[1])
    }

    @Test
    fun `aspect ratio preserved without stretching for landscape and portrait`() {
        val (w2kLand, h2kLand) = TargetResolution.RES_2K.computeOutputDimensions(1280, 720)
        assertEquals(2560, w2kLand)
        assertEquals(1440, h2kLand)

        val (w4kPort, h4kPort) = TargetResolution.RES_4K.computeOutputDimensions(720, 1280)
        assertEquals(2160, w4kPort)
        assertEquals(3840, h4kPort)

        val (w4kSquare, h4kSquare) = TargetResolution.RES_4K.computeOutputDimensions(1080, 1080)
        assertEquals(2160, w4kSquare)
        assertEquals(2160, h4kSquare)
        assertTrue(w4kSquare % 2 == 0 && h4kSquare % 2 == 0)
    }

    @Test
    fun `crop preset and 90-degree rotation produce accurate output dimensions`() {
        val squareCrop = CropPreset.RATIO_1_1.computeCenteredRect(1920, 1080)
        val cfgSquare = EnhancementConfig(cropPreset = CropPreset.RATIO_1_1, cropRect = squareCrop)
        val (ew, eh) = cfgSquare.computeEditedSourceDimensions(1920, 1080)
        assertEquals(1080, ew)
        assertEquals(1080, eh)
        val (outW, outH) = TargetResolution.RES_4K.computeOutputDimensions(ew, eh)
        assertEquals(2160, outW)
        assertEquals(2160, outH)

        val cfgRotated = EnhancementConfig(rotationDegrees = 90)
        val (rw, rh) = cfgRotated.computeEditedSourceDimensions(1920, 1080)
        assertEquals(1080, rw)
        assertEquals(1920, rh)
    }

    @Test
    fun `mp4 metadata writer appends valid udta box into trailing moov atom`() {
        val tempFile = File.createTempFile("meta_test_", ".mp4")
        try {
            // Minimal synthetic MP4 with ftyp(16) + mdat(16) + moov(16)
            val ftyp = ByteBuffer.allocate(16).putInt(16).put("ftyp".toByteArray()).put("isom0000".toByteArray()).array()
            val mdat = ByteBuffer.allocate(16).putInt(16).put("mdat".toByteArray()).put(ByteArray(8)).array()
            val moov = ByteBuffer.allocate(16).putInt(16).put("moov".toByteArray()).put(ByteArray(8)).array()
            tempFile.writeBytes(ftyp + mdat + moov)

            val meta = VideoMetadataEdit(
                title = "Sunset Trip",
                artist = "Creator",
                album = "Travel",
                year = "2026",
                comment = "4K Master"
            )
            val wrote = Mp4MetadataWriter.writeMetadata(tempFile, meta)
            assertTrue(wrote)

            val bytes = tempFile.readBytes()
            val updatedMoovSize = ByteBuffer.wrap(bytes, 32, 4).int
            assertEquals(bytes.size - 32, updatedMoovSize)
            val asString = String(bytes, StandardCharsets.ISO_8859_1)
            assertTrue(asString.contains("udta"))
            assertTrue(asString.contains("ilst"))
            assertTrue(asString.contains("Sunset Trip"))
            assertTrue(asString.contains("Creator"))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `soft frames recommend higher unsharp intensity than crisp frames`() {
        val soft = FrameClarityAnalyzer.computeAnalysisFromMetrics(
            laplacianVariance = 24.0,
            sobelEdgeEnergy = 4.5,
            noiseEstimate = 1.4,
            framesSampled = 5
        )
        val crisp = FrameClarityAnalyzer.computeAnalysisFromMetrics(
            laplacianVariance = 680.0,
            sobelEdgeEnergy = 28.0,
            noiseEstimate = 1.5,
            framesSampled = 5
        )

        assertEquals(ClarityTier.SOFT, soft.tier)
        assertEquals(ClarityTier.ULTRA_CRISP, crisp.tier)
        assertTrue(soft.clarityScore < crisp.clarityScore)
        assertTrue(soft.recommendedUnsharp > crisp.recommendedUnsharp)
        assertTrue(soft.recommendedUnsharp >= 0.70f)
        assertTrue(crisp.recommendedUnsharp <= 0.35f)
    }

    @Test
    fun `high frame noise caps auto unsharp intensity to avoid grain amplification`() {
        val noisySoft = FrameClarityAnalyzer.computeAnalysisFromMetrics(
            laplacianVariance = 20.0,
            sobelEdgeEnergy = 4.0,
            noiseEstimate = 6.5,
            framesSampled = 5
        )
        assertTrue(noisySoft.recommendedUnsharp <= 0.74f)
    }

    @Test
    fun `audio normalizer boosts quiet audio and soft limiter prevents harsh clipping`() {
        // 1. Quiet 0.5s 1 kHz tone (~0.05 amplitude = ~-26 dBFS) normalized toward -14 dBFS
        val quietSamples = ShortArray(24000) { i ->
            val sine = kotlin.math.sin(2.0 * Math.PI * 1000.0 * i / 48000.0)
            (sine * 0.05 * 32767.0).toInt().toShort()
        }
        val state = com.example.engine.AudioVolumeNormalizerProcessor.ProcessorDspState(
            smoothedRms = com.example.engine.AudioVolumeNormalizerProcessor.UNSEEDED_RMS,
            currentAutoGain = 1.0
        )
        com.example.engine.AudioVolumeNormalizerProcessor.processPcm16Samples(
            samples = quietSamples,
            channelCount = 1,
            sampleRateHz = 48000,
            manualLinearGain = 1.0,
            normalize = true,
            targetRmsLinear = com.example.engine.AudioVolumeNormalizerProcessor.dbToLinear(-14f),
            maxAutoLinearGain = com.example.engine.AudioVolumeNormalizerProcessor.dbToLinear(16f),
            state = state
        )
        // Tail block should be clearly lifted above the original ~1638 peak toward -14 dBFS (~9200 peak)
        val tailPeak = quietSamples.takeLast(480).maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("Expected quiet audio to be normalized upward, peak was $tailPeak", tailPeak > 6000)

        // 2. Loud sample boosted +18 dB must stay smoothly bounded within Short range
        val limited = com.example.engine.AudioVolumeNormalizerProcessor.applySoftLimiter(5.0)
        assertTrue(limited > 0.90 && limited < 1.0)
    }

    @Test
    fun `trim range enforces bounds, minimum clip duration, and precise timecode formatting`() {
        val full = com.example.model.TrimRange()
        assertEquals(false, full.isTrimmed(10_000L))
        assertEquals(10_000L, full.effectiveDurationMs(10_000L))

        val trimmed = com.example.model.TrimRange(startMs = 2_250L, endMs = 7_750L)
        assertTrue(trimmed.isTrimmed(10_000L))
        assertEquals(2_250L, trimmed.effectiveStartMs(10_000L))
        assertEquals(7_750L, trimmed.effectiveEndMs(10_000L))
        assertEquals(5_500L, trimmed.effectiveDurationMs(10_000L))

        // Overlapping start/end must preserve at least MIN_TRIM_DURATION_MS (500ms)
        val tooTight = com.example.model.TrimRange(startMs = 6_000L, endMs = 6_100L)
        assertEquals(500L, tooTight.effectiveDurationMs(10_000L))

        assertEquals("01:04.25", com.example.model.TrimRange.formatPreciseTimecode(64_250L))
    }

    @Test
    fun `deshake estimator tracks synthetic handheld jitter and stabilizes frame offset`() {
        val w = com.example.engine.DeshakeMotionEstimator.DEFAULT_GRID_WIDTH
        val h = com.example.engine.DeshakeMotionEstimator.DEFAULT_GRID_HEIGHT
        val estimator = com.example.engine.DeshakeMotionEstimator(
            mode = com.example.model.StabilizationMode.STRONG,
            gridWidth = w,
            gridHeight = h
        )

        // Helper generating a rich high-contrast 2D textured scene shifted by (shiftX, shiftY) pixels
        fun renderShiftedScene(shiftX: Int, shiftY: Int): ByteArray {
            val luma = ByteArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val sx = x - shiftX
                    val sy = y - shiftY
                    val pattern = (
                        kotlin.math.sin(sx * 0.42) * 55.0 +
                            kotlin.math.cos(sy * 0.48) * 55.0 +
                            kotlin.math.sin((sx + sy) * 0.31) * 35.0 +
                            128.0
                        ).toInt().coerceIn(0, 255)
                    luma[y * w + x] = pattern.toByte()
                }
            }
            return luma
        }

        // Simulate handheld alternating jitter of +/- 3px in X and +/- 2px in Y over 16 frames
        val jitterX = intArrayOf(0, 3, -3, 2, -2, 3, -3, 2, -3, 3, -2, 2, -3, 3, -2, 0)
        val jitterY = intArrayOf(0, -2, 2, -1, 2, -2, 1, -2, 2, -2, 2, -1, 2, -2, 1, 0)

        var rawEnergy = 0.0
        var residualEnergy = 0.0
        for (i in jitterX.indices) {
            val frame = renderShiftedScene(jitterX[i], jitterY[i])
            val transform = estimator.processLumaFrame(frame)
            // Borders must never exceed border-safe maxShiftFraction
            assertTrue(kotlin.math.abs(transform.offsetU) <= com.example.model.StabilizationMode.STRONG.maxShiftFraction + 1e-5f)
            assertTrue(kotlin.math.abs(transform.offsetV) <= com.example.model.StabilizationMode.STRONG.maxShiftFraction + 1e-5f)
            assertEquals(com.example.model.StabilizationMode.STRONG.cropZoomScale, transform.zoomScale, 1e-4f)

            if (i >= 2) {
                val rawU = jitterX[i].toDouble() / w.toDouble()
                val rawV = jitterY[i].toDouble() / h.toDouble()
                // Stabilized apparent position = raw content shift - sampled UV offset
                val residualU = rawU - transform.offsetU.toDouble()
                val residualV = rawV - transform.offsetV.toDouble()
                rawEnergy += rawU * rawU + rawV * rawV
                residualEnergy += residualU * residualU + residualV * residualV
            }
        }

        // Residual jitter energy must be reduced by >75% compared to unstabilized raw shake
        assertTrue(
            "Expected deshake to cut jitter energy dramatically (raw=$rawEnergy, residual=$residualEnergy)",
            residualEnergy < rawEnergy * 0.25
        )
    }

    @Test
    fun `deblur motion tracker detects handheld smear direction while keeping stabilization neutral when off`() {
        val w = com.example.engine.DeshakeMotionEstimator.DEFAULT_GRID_WIDTH
        val h = com.example.engine.DeshakeMotionEstimator.DEFAULT_GRID_HEIGHT
        val tracker = com.example.engine.DeshakeMotionEstimator(
            mode = com.example.model.StabilizationMode.OFF,
            trackMotionForDeblur = true,
            gridWidth = w,
            gridHeight = h
        )

        fun renderScene(shiftX: Int, shiftY: Int): ByteArray {
            val luma = ByteArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val sx = x - shiftX
                    val sy = y - shiftY
                    val pattern = (
                        kotlin.math.sin(sx * 0.42) * 55.0 +
                            kotlin.math.cos(sy * 0.48) * 55.0 +
                            kotlin.math.sin((sx + sy) * 0.31) * 35.0 +
                            128.0
                        ).toInt().coerceIn(0, 255)
                    luma[y * w + x] = pattern.toByte()
                }
            }
            return luma
        }

        // Feed a crisp horizontal pan/jolt (+4 px per frame in X, 0 in Y)
        tracker.processLumaFrame(renderScene(0, 0))
        val t1 = tracker.processLumaFrame(renderScene(4, 0))
        val t2 = tracker.processLumaFrame(renderScene(8, 0))

        // Stabilization must remain strictly neutral (zero offset, 1.0 zoom)
        assertEquals(0f, t2.offsetU, 1e-5f)
        assertEquals(0f, t2.offsetV, 1e-5f)
        assertEquals(1f, t2.zoomScale, 1e-5f)

        // Motion-blur direction must align along horizontal X axis with strong magnitude
        assertTrue("Expected horizontal smear axis, got dirU=${t2.motionDirU}", kotlin.math.abs(t2.motionDirU) > 0.90f)
        assertTrue("Expected near-zero vertical smear, got dirV=${t2.motionDirV}", kotlin.math.abs(t2.motionDirV) < 0.25f)
        assertTrue("Expected strong motion magnitude, got ${t2.motionMagnitude}", t2.motionMagnitude > 0.55f && t1.motionMagnitude > 0.30f)
    }

    @Test
    fun `playback speed time-stretching computes output duration with trim, clamping, and speed labels`() {
        val normal = EnhancementConfig(playbackSpeed = 1.0f)
        assertEquals(false, normal.hasSpeedEdits)
        assertEquals(12_000L, normal.computeOutputDurationMs(12_000L))
        assertEquals("1x", EnhancementConfig.formatSpeedLabel(1.0f))

        // 0.5x slow-motion doubles clip duration
        val slowMo = EnhancementConfig(playbackSpeed = 0.5f)
        assertTrue(slowMo.hasSpeedEdits)
        assertEquals(24_000L, slowMo.computeOutputDurationMs(12_000L))
        assertEquals("0.5x", EnhancementConfig.formatSpeedLabel(0.5f))
        assertEquals("Slow-Mo", EnhancementConfig.speedCategoryLabel(0.5f))
        assertTrue(slowMo.activeFilterSummary().contains("Speed 0.5x"))

        // 2x fast-forward halves trimmed clip duration (6s trimmed -> 3s output)
        val fastTrimmed = EnhancementConfig(
            trimRange = com.example.model.TrimRange(startMs = 2_000L, endMs = 8_000L),
            playbackSpeed = 2.0f
        )
        assertTrue(fastTrimmed.hasSpeedEdits)
        assertEquals(3_000L, fastTrimmed.computeOutputDurationMs(12_000L))
        assertEquals("2x", EnhancementConfig.formatSpeedLabel(2.0f))
        assertEquals("Fast-Forward", EnhancementConfig.speedCategoryLabel(2.0f))
        assertTrue(fastTrimmed.activeFilterSummary().contains("Speed 2x"))

        // Out-of-range values clamp cleanly to [0.25x, 4.0x]
        val clampedLow = EnhancementConfig(playbackSpeed = 0.05f)
        assertEquals(0.25f, clampedLow.effectivePlaybackSpeed, 1e-4f)
        assertEquals(40_000L, clampedLow.computeOutputDurationMs(10_000L))

        val clampedHigh = EnhancementConfig(playbackSpeed = 10.0f)
        assertEquals(4.0f, clampedHigh.effectivePlaybackSpeed, 1e-4f)
        assertEquals(2_500L, clampedHigh.computeOutputDurationMs(10_000L))
        assertEquals("1.25x", EnhancementConfig.formatSpeedLabel(1.25f))
    }

    @Test
    fun `container remux compatibility accurately validates lossless MP4, MOV, and WebM codecs`() {
        // H.264 + AAC remuxes losslessly between MP4 and MOV, but cannot be stream-copied into WebM
        val avcToMov = com.example.engine.ContainerRemuxer.evaluateCompatibility(
            target = com.example.model.VideoContainerFormat.MOV,
            videoMime = "video/avc",
            audioMime = "audio/mp4a-latm",
            includeAudio = true,
            sdkInt = 34
        )
        assertTrue(avcToMov.isCompatible)

        val avcToWebm = com.example.engine.ContainerRemuxer.evaluateCompatibility(
            target = com.example.model.VideoContainerFormat.WEBM,
            videoMime = "video/avc",
            audioMime = "audio/mp4a-latm",
            includeAudio = true,
            sdkInt = 34
        )
        assertEquals(false, avcToWebm.isCompatible)
        assertEquals(false, avcToWebm.requiresAudioMute)

        // VP9 + Opus remuxes losslessly between WebM and MP4 (API 29+)
        val vp9OpusToMp4 = com.example.engine.ContainerRemuxer.evaluateCompatibility(
            target = com.example.model.VideoContainerFormat.MP4,
            videoMime = "video/x-vnd.on2.vp9",
            audioMime = "audio/opus",
            includeAudio = true,
            sdkInt = 29
        )
        assertTrue(vp9OpusToMp4.isCompatible)

        // VP9 + AAC into WebM flags audio incompatibility, and becomes compatible when audio is muted
        val vp9AacToWebm = com.example.engine.ContainerRemuxer.evaluateCompatibility(
            target = com.example.model.VideoContainerFormat.WEBM,
            videoMime = "video/x-vnd.on2.vp9",
            audioMime = "audio/mp4a-latm",
            includeAudio = true,
            sdkInt = 34
        )
        assertEquals(false, vp9AacToWebm.isCompatible)
        assertTrue(vp9AacToWebm.requiresAudioMute)

        val vp9MutedToWebm = com.example.engine.ContainerRemuxer.evaluateCompatibility(
            target = com.example.model.VideoContainerFormat.WEBM,
            videoMime = "video/x-vnd.on2.vp9",
            audioMime = "audio/mp4a-latm",
            includeAudio = false,
            sdkInt = 34
        )
        assertTrue(vp9MutedToWebm.isCompatible)
    }

    @Test
    fun `quicktime ftyp patcher converts ISO major brand to qt without shifting offsets`() {
        val tempMov = File.createTempFile("remux_mov_test_", ".mov")
        try {
            val ftyp = ByteBuffer.allocate(24)
                .putInt(24)
                .put("ftyp".toByteArray())
                .put("mp42".toByteArray())
                .putInt(0)
                .put("isom".toByteArray())
                .put("mp42".toByteArray())
                .array()
            val mdat = ByteBuffer.allocate(16)
                .putInt(16)
                .put("mdat".toByteArray())
                .put(ByteArray(8))
                .array()
            val original = ftyp + mdat
            tempMov.writeBytes(original)

            val patched = com.example.engine.ContainerRemuxer.patchQuickTimeFtypBox(tempMov)
            assertTrue(patched)

            val bytes = tempMov.readBytes()
            assertEquals(original.size, bytes.size)
            assertEquals("ftyp", String(bytes, 4, 4, StandardCharsets.US_ASCII))
            assertEquals("qt  ", String(bytes, 8, 4, StandardCharsets.US_ASCII))
            assertEquals("qt  ", String(bytes, 16, 4, StandardCharsets.US_ASCII))
            assertEquals("mdat", String(bytes, 28, 4, StandardCharsets.US_ASCII))
        } finally {
            tempMov.delete()
        }
    }

    @Test
    fun `quick preview dimensions preserve aspect ratio with even bounds for 2K and 4K`() {
        val (w4kLand, h4kLand) = com.example.engine.SingleFramePreviewRenderer.computePreviewDimensions(
            targetWidth = 3840,
            targetHeight = 2160,
            targetResolution = TargetResolution.RES_4K
        )
        assertEquals(1920, w4kLand)
        assertEquals(1080, h4kLand)
        assertTrue(w4kLand % 2 == 0 && h4kLand % 2 == 0)

        val (w4kPort, h4kPort) = com.example.engine.SingleFramePreviewRenderer.computePreviewDimensions(
            targetWidth = 2160,
            targetHeight = 3840,
            targetResolution = TargetResolution.RES_4K
        )
        assertEquals(1080, w4kPort)
        assertEquals(1920, h4kPort)

        val (w2kLand, h2kLand) = com.example.engine.SingleFramePreviewRenderer.computePreviewDimensions(
            targetWidth = 2560,
            targetHeight = 1440,
            targetResolution = TargetResolution.RES_2K
        )
        assertEquals(1440, w2kLand)
        assertEquals(810, h2kLand)
        assertTrue(w2kLand % 2 == 0 && h2kLand % 2 == 0)
    }

    @Test
    fun `quick preview CPU filter pass sharpens edges and applies color warmth accurately`() {
        // 3x3 image with bright center pixel surrounded by mid-gray neighbors
        val mid = (0xFF shl 24) or (100 shl 16) or (100 shl 8) or 100
        val bright = (0xFF shl 24) or (160 shl 16) or (160 shl 8) or 160
        val pixels = IntArray(9) { mid }.apply { this[4] = bright }

        val config = EnhancementConfig(
            strength = 1.0f,
            sharpenAmount = 0.8f,
            brightnessDelta = 0.05f,
            contrastDelta = 0.1f,
            saturationDelta = 0f,
            warmthDelta = 0.2f
        )
        val enhanced = com.example.engine.SingleFramePreviewRenderer.applyCpuFilterPass(
            pixels = pixels,
            width = 3,
            height = 3,
            config = config
        )
        val center = enhanced[4]
        val r = (center shr 16) and 0xFF
        val g = (center shr 8) and 0xFF
        val b = center and 0xFF

        // Sharpening + brightness + contrast must lift center luma well above original 160
        assertTrue("Expected sharpened bright center red > 180, got $r", r > 180)
        // Positive warmth (+0.20) adds +0.032 to red and -0.032 to blue (~16 levels separation)
        assertTrue("Expected warm shift R > B (r=$r, b=$b)", r > b + 12)
        // Alpha must remain opaque
        assertEquals(0xFF, (center ushr 24) and 0xFF)
    }

    @Test
    fun `power save mode reduces worker thread count and enforces lowest priority and thermal caps`() {
        val maxProfile = EnhancementConfig(
            powerSaveMode = false,
            performanceMode = com.example.model.PerformanceMode.MAX_SPEED
        ).resolvePowerProfile(totalCpuCores = 8)
        val balancedProfile = EnhancementConfig(
            powerSaveMode = false,
            performanceMode = com.example.model.PerformanceMode.BALANCED
        ).resolvePowerProfile(totalCpuCores = 8)
        val powerSave8Core = EnhancementConfig(
            powerSaveMode = true,
            performanceMode = com.example.model.PerformanceMode.MAX_SPEED
        ).resolvePowerProfile(totalCpuCores = 8)
        val powerSave4Core = EnhancementConfig(
            powerSaveMode = true,
            performanceMode = com.example.model.PerformanceMode.BALANCED
        ).resolvePowerProfile(totalCpuCores = 4)

        // Worker thread count must strictly decrease in Power Save
        assertEquals(8, maxProfile.workerThreadCount)
        assertEquals(4, balancedProfile.workerThreadCount)
        assertEquals(2, powerSave8Core.workerThreadCount)
        assertEquals(1, powerSave4Core.workerThreadCount)
        assertTrue(powerSave8Core.workerThreadCount < balancedProfile.workerThreadCount)

        // Background task priority must be lowered to lowest nice (+19) and Thread.MIN_PRIORITY
        assertEquals(com.example.model.ProcessingPowerProfile.ANDROID_PRIORITY_LOWEST, powerSave8Core.threadNicePriority)
        assertEquals(Thread.MIN_PRIORITY, powerSave8Core.javaThreadPriority)
        assertTrue(powerSave8Core.threadNicePriority > balancedProfile.threadNicePriority)
        assertTrue(balancedProfile.threadNicePriority > maxProfile.threadNicePriority)

        // Thermal protection flags: non-realtime encoder + 24fps rate cap + eco GPU kernel + extra cooldown
        assertTrue(powerSave8Core.encoderNonRealtimePriority)
        assertEquals(24, powerSave8Core.encoderOperatingRateCapFps)
        assertTrue(powerSave8Core.useLightweightGpuKernel)
        assertTrue(powerSave8Core.extraFrameCooldownMs > 0L)
        assertEquals(false, maxProfile.useLightweightGpuKernel)
        assertEquals(null, maxProfile.encoderOperatingRateCapFps)
    }

    @Test
    fun `technical metadata inspector accurately estimates fps from reordered B-frame timestamps and formats specs`() {
        // Out-of-order 30fps (33,333 us step) presentation timestamps simulating H.264 B-frames
        val bFramePts = listOf(0L, 99_999L, 33_333L, 66_666L, 199_998L, 133_332L, 166_665L)
        val estimated30 = com.example.engine.VideoTechnicalMetadataInspector.estimateFpsFromSampleTimestampsUs(bFramePts)
        assertTrue("Expected ~30fps, got $estimated30", estimated30 != null && kotlin.math.abs(estimated30 - 30f) < 0.1f)
        assertEquals("30 fps", com.example.engine.VideoTechnicalMetadataInspector.formatFrameRate(estimated30))
        assertEquals("29.97 fps", com.example.engine.VideoTechnicalMetadataInspector.formatFrameRate(29.97f))

        assertEquals("40.00 Mbps", com.example.engine.VideoTechnicalMetadataInspector.formatBitrate(40_000_000L))
        assertEquals("192 kbps", com.example.engine.VideoTechnicalMetadataInspector.formatBitrate(192_000L))
        assertEquals("16:9", com.example.engine.VideoTechnicalMetadataInspector.formatAspectRatio(3840, 2160))
        assertEquals("9:16", com.example.engine.VideoTechnicalMetadataInspector.formatAspectRatio(1080, 1920))
        assertEquals("48 kHz", com.example.engine.VideoTechnicalMetadataInspector.formatSampleRate(48000))
        assertEquals("44.1 kHz", com.example.engine.VideoTechnicalMetadataInspector.formatSampleRate(44100))

        // Pixel format & color space resolution
        val sdr8Bit = com.example.engine.VideoTechnicalMetadataInspector.resolvePixelFormat(
            mime = "video/avc",
            profile = null,
            colorFormat = null,
            colorTransfer = null,
            bitDepthHint = 8
        )
        assertEquals("YUV 4:2:0 8-bit (yuv420p)", sdr8Bit)

        val hdr10Bit = com.example.engine.VideoTechnicalMetadataInspector.resolvePixelFormat(
            mime = "video/hevc",
            profile = null,
            colorFormat = null,
            colorTransfer = null,
            bitDepthHint = 10
        )
        assertEquals("YUV 4:2:0 10-bit (yuv420p10le)", hdr10Bit)

        val sampleOriginal = com.example.engine.VideoTechnicalMetadata(
            displayName = "clip.mp4",
            containerFormat = "MP4 (ISO BMFF)",
            containerMimeType = "video/mp4",
            fileSizeBytes = 12_000_000L,
            durationMs = 10_000L,
            overallBitrateBps = 9_600_000L,
            videoCodecName = "H.264 / AVC",
            videoCodecMime = "video/avc",
            codecProfileLevel = "High @ L4.0",
            displayWidth = 1280,
            displayHeight = 720,
            codedWidth = 1280,
            codedHeight = 720,
            rotationDegrees = 0,
            aspectRatioLabel = "16:9",
            videoBitrateBps = 9_400_000L,
            frameRateFps = 30f,
            frameCount = 300L,
            pixelFormatLabel = sdr8Bit,
            colorSpaceLabel = "BT.709 • SDR",
            hasAudio = true,
            audioCodecName = "AAC-LC",
            audioCodecMime = "audio/mp4a-latm",
            audioBitrateBps = 192_000L,
            audioSampleRateHz = 48_000,
            audioChannelCount = 2,
            audioChannelLayout = "Stereo (2 ch)"
        )
        val sampleEnhanced = sampleOriginal.copy(
            displayName = "4KUltraEnhance.mp4",
            displayWidth = 3840,
            displayHeight = 2160,
            codedWidth = 3840,
            codedHeight = 2160,
            videoBitrateBps = 40_000_000L
        )
        val report = com.example.engine.VideoTechnicalMetadataInspector.buildPlainTextReport(sampleOriginal, sampleEnhanced)
        assertTrue(report.contains("[ORIGINAL VIDEO]"))
        assertTrue(report.contains("[ENHANCED VIDEO]"))
        assertTrue(report.contains("3840 × 2160"))
        assertTrue(report.contains("yuv420p"))
    }

    @Test
    fun `video storage repository resolves accurate MIME types for share intents`() {
        assertEquals("video/mp4", com.example.engine.VideoStorageRepository.resolveVideoMimeType("/data/4KUltraEnhance.mp4"))
        assertEquals("video/quicktime", com.example.engine.VideoStorageRepository.resolveVideoMimeType("/data/clip.MOV"))
        assertEquals("video/webm", com.example.engine.VideoStorageRepository.resolveVideoMimeType("/data/clip.webm"))
        assertEquals("video/mp4", com.example.engine.VideoStorageRepository.resolveVideoMimeType("/data/clip_no_ext"))
    }

    @Test
    fun `cinema LUT presets cover all 9 looks with identity for NONE and valid params`() {
        val presets = com.example.model.CinemaLutPreset.entries
        assertEquals(9, presets.size)
        assertEquals(com.example.model.CinemaLutPreset.NONE, presets.first())
        presets.forEach { preset ->
            assertEquals(3, preset.params.row0.size)
            assertEquals(3, preset.params.row1.size)
            assertEquals(3, preset.params.row2.size)
            assertEquals(3, preset.params.shadowTint.size)
            assertEquals(3, preset.params.highlightTint.size)
            assertEquals(3, preset.params.swatchColors.size)
        }
    }

    @Test
    fun `cinema LUT engine preserves neutral identity and applies Noir, Teal Orange, and Cyber Neon color transforms`() {
        val out = FloatArray(3)

        // 1. NONE or 0% intensity preserves exact input RGB
        com.example.model.CinemaLutEngine.applyLutToRgb(
            0.42f, 0.61f, 0.28f,
            com.example.model.CinemaLutPreset.NONE,
            1.0f,
            out
        )
        assertEquals(0.42f, out[0], 1e-4f)
        assertEquals(0.61f, out[1], 1e-4f)
        assertEquals(0.28f, out[2], 1e-4f)

        com.example.model.CinemaLutEngine.applyLutToRgb(
            0.42f, 0.61f, 0.28f,
            com.example.model.CinemaLutPreset.TEAL_ORANGE,
            0.0f,
            out
        )
        assertEquals(0.42f, out[0], 1e-4f)
        assertEquals(0.61f, out[1], 1e-4f)
        assertEquals(0.28f, out[2], 1e-4f)

        // 2. NOIR_MONO produces monochrome output at full intensity
        com.example.model.CinemaLutEngine.applyLutToRgb(
            0.85f, 0.45f, 0.15f,
            com.example.model.CinemaLutPreset.NOIR_MONO,
            1.0f,
            out
        )
        assertTrue("Expected near-monochrome R≈G≈B, got (${out[0]}, ${out[1]}, ${out[2]})",
            kotlin.math.abs(out[0] - out[1]) < 0.03f && kotlin.math.abs(out[1] - out[2]) < 0.03f
        )

        // 3. TEAL_ORANGE cools dark shadows (B > R) and warms bright highlights (R > B)
        com.example.model.CinemaLutEngine.applyLutToRgb(
            0.15f, 0.15f, 0.15f,
            com.example.model.CinemaLutPreset.TEAL_ORANGE,
            1.0f,
            out
        )
        assertTrue("Expected cool shadows B > R, got R=${out[0]}, B=${out[2]}", out[2] > out[0] + 0.05f)

        com.example.model.CinemaLutEngine.applyLutToRgb(
            0.82f, 0.82f, 0.82f,
            com.example.model.CinemaLutPreset.TEAL_ORANGE,
            1.0f,
            out
        )
        assertTrue("Expected warm highlights R > B, got R=${out[0]}, B=${out[2]}", out[0] > out[2] + 0.08f)

        // 4. CYBER_NEON output remains cleanly bounded in [0, 1]
        com.example.model.CinemaLutEngine.applyLutToRgb(
            0.90f, 0.25f, 0.92f,
            com.example.model.CinemaLutPreset.CYBER_NEON,
            1.0f,
            out
        )
        assertTrue(out.all { it in 0f..1f })
    }

    @Test
    fun `enhancement config tracks cinema LUT state and CPU preview pass applies LUT`() {
        val disabledLut = EnhancementConfig(
            cinemaLut = com.example.model.CinemaLutPreset.TEAL_ORANGE,
            cinemaLutIntensity = 0f
        )
        assertEquals(0f, disabledLut.effectiveLutIntensity, 1e-4f)
        assertEquals(false, disabledLut.hasColorEdits)

        val activeLut = EnhancementConfig(
            cinemaLut = com.example.model.CinemaLutPreset.NOIR_MONO,
            cinemaLutIntensity = 1.0f,
            sharpenAmount = 0f,
            denoiseAmount = 0f
        )
        assertTrue(activeLut.hasColorEdits)
        assertTrue(activeLut.activeFilterSummary().contains("LUT Film Noir"))

        val coloredPixel = (0xFF shl 24) or (220 shl 16) or (110 shl 8) or 40
        val pixels = IntArray(9) { coloredPixel }
        val graded = com.example.engine.SingleFramePreviewRenderer.applyCpuFilterPass(
            pixels = pixels,
            width = 3,
            height = 3,
            config = activeLut
        )
        val center = graded[4]
        val r = (center shr 16) and 0xFF
        val g = (center shr 8) and 0xFF
        val b = center and 0xFF
        assertTrue("Expected NOIR_MONO CPU pass to desaturate RGB, got ($r, $g, $b)",
            kotlin.math.abs(r - g) <= 8 && kotlin.math.abs(g - b) <= 8
        )
    }

    @Test
    fun `theme mode enum defines DAY and NIGHT modes`() {
        val modes = com.example.model.AppThemeMode.entries
        assertEquals(2, modes.size)
        assertEquals(com.example.model.AppThemeMode.DAY, modes[0])
        assertEquals(com.example.model.AppThemeMode.NIGHT, modes[1])
    }

    @Test
    fun `custom export bitrate, audio codec and container size estimates behave accurately`() {
        val defaultCfg = EnhancementConfig(exportQuality = com.example.model.ExportQuality.HIGH, customBitrateMbps = null)
        assertEquals(40_000_000, defaultCfg.effectiveVideoBitrateBps(TargetResolution.RES_4K))
        assertEquals(20_000_000, defaultCfg.effectiveVideoBitrateBps(TargetResolution.RES_2K))

        val custom4K = EnhancementConfig(customBitrateMbps = 64f)
        assertEquals(64_000_000, custom4K.effectiveVideoBitrateBps(TargetResolution.RES_4K))
        assertTrue(custom4K.isCustomBitrateActive(TargetResolution.RES_4K))

        // Out-of-range custom bitrate clamps cleanly per resolution
        val clamped2K = EnhancementConfig(customBitrateMbps = 80f)
        assertEquals(50_000_000, clamped2K.effectiveVideoBitrateBps(TargetResolution.RES_2K))

        val aacCfg = EnhancementConfig(
            customBitrateMbps = 20f,
            exportAudioCodec = com.example.model.ExportAudioCodec.AAC,
            exportContainerFormat = com.example.model.ExportContainerFormat.MP4
        )
        val pcmCfg = aacCfg.copy(
            exportAudioCodec = com.example.model.ExportAudioCodec.PCM,
            exportContainerFormat = com.example.model.ExportContainerFormat.MKV
        )
        val aacSize = aacCfg.estimateOutputSizeBytes(TargetResolution.RES_2K, 10_000L, hasAudio = true)
        val pcmSize = pcmCfg.estimateOutputSizeBytes(TargetResolution.RES_2K, 10_000L, hasAudio = true)
        assertTrue("Expected PCM export estimate ($pcmSize) > AAC ($aacSize)", pcmSize > aacSize)
    }

    @Test
    fun `export container and audio codec pairing keeps MP4 and MKV valid`() {
        val (mkvFromPcm, pcmNote) = com.example.model.ExportContainerFormat.resolveWithAudioSelection(
            currentContainer = com.example.model.ExportContainerFormat.MP4,
            desiredAudio = com.example.model.ExportAudioCodec.PCM
        )
        assertEquals(com.example.model.ExportContainerFormat.MKV, mkvFromPcm)
        assertTrue(!pcmNote.isNullOrBlank())

        val (aacFromMp4, mp4Note) = com.example.model.ExportContainerFormat.resolveWithContainerSelection(
            desiredContainer = com.example.model.ExportContainerFormat.MP4,
            currentAudio = com.example.model.ExportAudioCodec.PCM
        )
        assertEquals(com.example.model.ExportAudioCodec.AAC, aacFromMp4)
        assertTrue(!mp4Note.isNullOrBlank())

        val (mkvSame, noNote) = com.example.model.ExportContainerFormat.resolveWithAudioSelection(
            currentContainer = com.example.model.ExportContainerFormat.MKV,
            desiredAudio = com.example.model.ExportAudioCodec.AAC
        )
        assertEquals(com.example.model.ExportContainerFormat.MKV, mkvSame)
        assertEquals(null, noNote)

        assertEquals("video/x-matroska", com.example.engine.VideoStorageRepository.resolveVideoMimeType("/data/out.mkv"))
    }

    @Test
    fun `matroska muxer builds valid EBML header, avcC record, length-prefixed NALUs and PCM tracks`() {
        val ebml = com.example.engine.MatroskaMkvMuxer.buildEbmlHeader()
        assertEquals(0x1A.toByte(), ebml[0])
        assertEquals(0x45.toByte(), ebml[1])
        assertEquals(0xDF.toByte(), ebml[2])
        assertEquals(0xA3.toByte(), ebml[3])
        assertTrue(String(ebml, Charsets.US_ASCII).contains("matroska"))

        // Annex-B SPS (NAL type 7: 0x67 0x64 0x00 0x33) + PPS (NAL type 8: 0x68 0xEE 0x3C 0x80)
        val csd0 = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x67, 0x64, 0x00, 0x33, 0xAC.toByte())
        val csd1 = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x68, 0xEE.toByte(), 0x3C, 0x80.toByte())
        val avcC = com.example.engine.MatroskaMkvMuxer.buildAvcDecoderConfigRecord(csd0, csd1)
        assertTrue(avcC != null && avcC.size >= 11)
        assertEquals(1.toByte(), avcC!![0]) // configurationVersion = 1
        assertEquals(0x64.toByte(), avcC[1]) // High profile
        assertEquals(0x33.toByte(), avcC[3]) // Level 5.1
        assertEquals(0xFF.toByte(), avcC[4]) // 4-byte lengthSizeMinusOne

        // Annex-B IDR sample conversion -> 4-byte big-endian length prefix
        val annexB = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(), 0x84.toByte())
        val avccSample = com.example.engine.MatroskaMkvMuxer.convertAnnexBToAvccLengthPrefixed(annexB)
        assertEquals(7, avccSample.size)
        assertEquals(0.toByte(), avccSample[0])
        assertEquals(0.toByte(), avccSample[1])
        assertEquals(0.toByte(), avccSample[2])
        assertEquals(3.toByte(), avccSample[3]) // 3-byte NALU payload
        assertEquals(0x65.toByte(), avccSample[4])

        // Tracks element contains H.264 + A_PCM/INT/LIT when PCM selected
        val pcmTracks = com.example.engine.MatroskaMkvMuxer.buildTracksElement(
            codedW = 3840,
            codedH = 2160,
            displayW = 3840,
            displayH = 2160,
            avcCodecPrivate = avcC,
            includeAudio = true,
            audioCodec = com.example.model.ExportAudioCodec.PCM,
            audioSampleRate = 48_000,
            audioChannels = 2,
            aacCodecPrivate = null
        )
        val ascii = String(pcmTracks, Charsets.US_ASCII)
        assertTrue(ascii.contains("V_MPEG4/ISO/AVC"))
        assertTrue(ascii.contains("A_PCM/INT/LIT"))
    }

    @Test
    fun `before after split comparison math computes vertical and horizontal clip bounds and percentages accurately`() {
        val vCenter = com.example.ui.components.SplitComparisonMath.computeEnhancedClipRect(
            widthPx = 1000,
            heightPx = 600,
            splitFraction = 0.5f,
            orientation = com.example.ui.components.SplitOrientation.VERTICAL,
            holdOriginal = false
        )
        assertEquals(com.example.ui.components.SplitClipRect(500, 0, 1000, 600), vCenter)
        assertEquals(50, com.example.ui.components.SplitComparisonMath.beforePercent(0.5f))
        assertEquals(50, com.example.ui.components.SplitComparisonMath.afterPercent(0.5f))

        // Hold Original collapses Enhanced clip bounds so 100% original shows through
        val vHold = com.example.ui.components.SplitComparisonMath.computeEnhancedClipRect(
            widthPx = 1000,
            heightPx = 600,
            splitFraction = 0.3f,
            orientation = com.example.ui.components.SplitOrientation.VERTICAL,
            holdOriginal = true
        )
        assertTrue(vHold.isEmpty)

        // Horizontal orientation splits Top (Before) and Bottom (After)
        val hQuarter = com.example.ui.components.SplitComparisonMath.computeEnhancedClipRect(
            widthPx = 1080,
            heightPx = 1920,
            splitFraction = 0.25f,
            orientation = com.example.ui.components.SplitOrientation.HORIZONTAL,
            holdOriginal = false
        )
        assertEquals(com.example.ui.components.SplitClipRect(0, 480, 1080, 1920), hQuarter)
        assertEquals(25, com.example.ui.components.SplitComparisonMath.beforePercent(0.25f))
        assertEquals(75, com.example.ui.components.SplitComparisonMath.afterPercent(0.25f))

        // Clamping, drag delta, and tap mapping
        assertEquals(0.5f, com.example.ui.components.SplitComparisonMath.clampFraction(Float.NaN), 1e-4f)
        assertEquals(1.0f, com.example.ui.components.SplitComparisonMath.applyDragDelta(0.8f, 400f, 1000f), 1e-4f)
        assertEquals(0.0f, com.example.ui.components.SplitComparisonMath.applyDragDelta(0.2f, -500f, 1000f), 1e-4f)
        assertEquals(0.35f, com.example.ui.components.SplitComparisonMath.pointerPositionToFraction(350f, 1000f), 1e-4f)

        // Synchronized Before/After timestamp mapping respects speed edits (2x & 0.5x)
        assertEquals(4_000L, com.example.ui.components.SplitComparisonMath.mapEnhancedToOriginalPositionMs(2_000L, 2.0f))
        assertEquals(1_000L, com.example.ui.components.SplitComparisonMath.mapEnhancedToOriginalPositionMs(2_000L, 0.5f))
    }

    @Test
    fun `color scope analyzer computes accurate RGB histogram, spatial luma waveform, and grading shifts`() {
        val w = 32
        val h = 16
        // Left-to-right linear luminance gradient (0 -> 255)
        val gradient = IntArray(w * h) { idx ->
            val x = idx % w
            val v = (x * 255) / (w - 1)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val neutralCfg = EnhancementConfig(
            brightnessDelta = 0f,
            contrastDelta = 0f,
            saturationDelta = 0f,
            warmthDelta = 0f,
            strength = 1.0f
        )

        val baseScope = com.example.engine.ColorScopeAnalyzer.analyzePixels(
            sourcePixels = gradient,
            width = w,
            height = h,
            config = neutralCfg,
            histogramBins = 64,
            waveformCols = 16,
            waveformRows = 16
        )
        assertEquals(w * h, baseScope.sampleCount)
        assertTrue("Expected mid-range ~50 IRE on linear gradient, got ${baseScope.averageIre}", baseScope.averageIre in 46..54)
        assertTrue("Expected wide dynamic range >= 80 IRE, got ${baseScope.dynamicRangeIre}", baseScope.dynamicRangeIre >= 80)

        // Leftmost waveform column must light bottom row (0 IRE); rightmost must light top row (100 IRE)
        assertTrue(baseScope.waveformIntensities[0 * 16 + 0] > 0.5f)
        assertTrue(baseScope.waveformIntensities[15 * 16 + 15] > 0.5f)
        assertEquals(0f, baseScope.waveformIntensities[0 * 16 + 15], 1e-4f)

        // Lifting brightness shifts average IRE up and triggers highlight clipping
        val brightScope = com.example.engine.ColorScopeAnalyzer.analyzePixels(
            sourcePixels = gradient,
            width = w,
            height = h,
            config = neutralCfg.copy(brightnessDelta = 0.28f),
            histogramBins = 64,
            waveformCols = 16,
            waveformRows = 16
        )
        assertTrue(brightScope.averageIre > baseScope.averageIre + 15)
        assertTrue(brightScope.highlightClipPercent > baseScope.highlightClipPercent)

        // Dropping brightness lowers IRE and increases shadow crush
        val darkScope = com.example.engine.ColorScopeAnalyzer.analyzePixels(
            sourcePixels = gradient,
            width = w,
            height = h,
            config = neutralCfg.copy(brightnessDelta = -0.28f),
            histogramBins = 64,
            waveformCols = 16,
            waveformRows = 16
        )
        assertTrue(darkScope.averageIre < baseScope.averageIre - 15)
        assertTrue(darkScope.shadowClipPercent > baseScope.shadowClipPercent)

        // Applying NOIR_MONO LUT to saturated red-orange frame collapses R/G/B histograms together
        val warmOrangePixel = (0xFF shl 24) or (230 shl 16) or (120 shl 8) or 35
        val saturatedFrame = IntArray(w * h) { warmOrangePixel }
        val noirScope = com.example.engine.ColorScopeAnalyzer.analyzePixels(
            sourcePixels = saturatedFrame,
            width = w,
            height = h,
            config = neutralCfg.copy(
                cinemaLut = com.example.model.CinemaLutPreset.NOIR_MONO,
                cinemaLutIntensity = 1.0f
            ),
            histogramBins = 32,
            waveformCols = 8,
            waveformRows = 8
        )
        val maxChannelSpread = (0 until 32).maxOf { i ->
            maxOf(
                kotlin.math.abs(noirScope.redBins[i] - noirScope.greenBins[i]),
                kotlin.math.abs(noirScope.greenBins[i] - noirScope.blueBins[i])
            )
        }
        assertTrue("Expected NOIR_MONO LUT to equalize R/G/B histograms, max spread=$maxChannelSpread", maxChannelSpread < 0.05f)

        // Empty input safely returns zeroed telemetry
        val empty = com.example.engine.ColorScopeAnalyzer.analyzePixels(IntArray(0), 0, 0, neutralCfg)
        assertEquals(0, empty.sampleCount)
        assertEquals(0, empty.averageIre)
    }

    @Test
    fun `custom 3d lut curve evaluator, matrix transform, cube export, and codec serialize accurately`() {
        val idTone = com.example.model.CinemaLutParams.IDENTITY_TONE_CURVE
        assertEquals(0.0f, com.example.model.CinemaLutEngine.eval5PointCurve(0.0f, idTone, 0f, 1f), 1e-4f)
        assertEquals(0.25f, com.example.model.CinemaLutEngine.eval5PointCurve(0.25f, idTone, 0f, 1f), 1e-4f)
        assertEquals(0.50f, com.example.model.CinemaLutEngine.eval5PointCurve(0.50f, idTone, 0f, 1f), 1e-4f)
        assertEquals(0.75f, com.example.model.CinemaLutEngine.eval5PointCurve(0.75f, idTone, 0f, 1f), 1e-4f)
        assertEquals(1.0f, com.example.model.CinemaLutEngine.eval5PointCurve(1.0f, idTone, 0f, 1f), 1e-4f)

        // Lifted black point + midtone saturation boost + red-to-blue matrix swap test
        val customParams = com.example.model.CinemaLutParams(
            row0 = floatArrayOf(1.15f, 0.0f, -0.05f),
            row1 = floatArrayOf(0.0f, 1.0f, 0.0f),
            row2 = floatArrayOf(0.0f, 0.05f, 0.90f),
            shadowTint = floatArrayOf(-0.02f, 0.01f, 0.04f),
            highlightTint = floatArrayOf(0.06f, 0.02f, -0.05f),
            fadeLift = 0.02f,
            sCurveStrength = 0.15f,
            lutSaturation = 1.0f,
            swatchColors = listOf(0xFF102030, 0xFF00D2E6, 0xFFFFD180),
            toneCurve = floatArrayOf(0.06f, 0.28f, 0.54f, 0.78f, 0.98f),
            saturationCurve = floatArrayOf(0.40f, 0.85f, 1.45f, 1.15f, 0.75f)
        )
        val out = FloatArray(3)
        // Pure black input lifts noticeably due to toneCurve[0]=0.06 & fadeLift=0.02
        com.example.model.CinemaLutEngine.applyLutToRgb(0f, 0f, 0f, customParams, 1.0f, out)
        assertTrue("Expected lifted black R > 0.06, got ${out[0]}", out[0] > 0.06f)
        assertTrue("Expected cool shadow tint on black B > R, got R=${out[0]}, B=${out[2]}", out[2] > out[0])

        // .cube 3D LUT lattice contains header and exact 5^3 = 125 color rows
        val cubeText = com.example.model.CinemaLutEngine.generateCube3dLutText("Midnight \"Mood\"", customParams, gridSize = 5)
        assertTrue(cubeText.contains("TITLE \"Midnight Mood\""))
        assertTrue(cubeText.contains("LUT_3D_SIZE 5"))
        val dataLines = cubeText.lines().filter { line ->
            val t = line.trim()
            t.isNotEmpty() && !t.startsWith("TITLE") && !t.startsWith("LUT_3D_SIZE") && !t.startsWith("DOMAIN_")
        }
        assertEquals(125, dataLines.size)

        // EnhancementConfig gives priority to activeCustomLut over built-in preset
        val savedPreset = com.example.model.CustomCinemaLutPreset(
            id = "lut_test_1",
            name = "Moody \"Cyan\" Film",
            tagline = "Tone • Matrix",
            params = customParams,
            createdAtMs = 1_700_000_000_000L
        )
        val cfg = EnhancementConfig(
            cinemaLut = com.example.model.CinemaLutPreset.NOIR_MONO,
            activeCustomLut = savedPreset,
            cinemaLutIntensity = 0.90f
        )
        assertTrue(cfg.isLutActive)
        assertEquals("Moody \"Cyan\" Film", cfg.activeLutLabel)
        assertTrue(cfg.activeFilterSummary().contains("LUT Moody \"Cyan\" Film"))

        // JSON persistence codec preserves all curves, matrix rows, and escaped quotes cleanly
        val encoded = com.example.model.CustomLutCodec.encodeList(listOf(savedPreset))
        val decoded = com.example.model.CustomLutCodec.decodeList(encoded)
        assertEquals(1, decoded.size)
        val restored = decoded.first()
        assertEquals(savedPreset.id, restored.id)
        assertEquals(savedPreset.name, restored.name)
        assertEquals(savedPreset.tagline, restored.tagline)
        assertEquals(savedPreset.createdAtMs, restored.createdAtMs)
        assertEquals(customParams.row0[0], restored.params.row0[0], 1e-4f)
        assertEquals(customParams.toneCurve[0], restored.params.toneCurve[0], 1e-4f)
        assertEquals(customParams.toneCurve[2], restored.params.toneCurve[2], 1e-4f)
        assertEquals(customParams.saturationCurve[2], restored.params.saturationCurve[2], 1e-4f)
        assertEquals(customParams.fadeLift, restored.params.fadeLift, 1e-4f)
        assertEquals(customParams.sCurveStrength, restored.params.sCurveStrength, 1e-4f)
        assertEquals(customParams.swatchColors, restored.params.swatchColors)
    }

    @Test
    fun `multi-band audio denoiser suppresses rumble and hiss while vocal clarity enhances 2_4kHz presence`() {
        val sampleRate = 48_000

        fun rmsOf(samples: ShortArray, fromIdx: Int, toIdx: Int): Double {
            var sumSq = 0.0
            val count = (toIdx - fromIdx).coerceAtLeast(1)
            for (i in fromIdx until toIdx) {
                val v = samples[i].toDouble() / 32768.0
                sumSq += v * v
            }
            return kotlin.math.sqrt(sumSq / count)
        }

        // 1. Stationary 60 Hz rumble + 7.5 kHz hiss for 0.5s -> STUDIO denoiser should attenuate heavily
        val noiseOnly = ShortArray(24_000) { i ->
            val rumble = kotlin.math.sin(2.0 * Math.PI * 60.0 * i / sampleRate) * 0.08
            val hiss = kotlin.math.sin(2.0 * Math.PI * 7500.0 * i / sampleRate) * 0.06
            ((rumble + hiss) * 32767.0).toInt().toShort()
        }
        val inputNoiseRms = rmsOf(noiseOnly, 14_400, 24_000)
        val denoiseState = com.example.engine.MultiBandAudioDenoiserProcessor.MultiBandDspState(
            sampleRateHz = sampleRate,
            channelCount = 1,
            denoiseMode = com.example.model.AudioDenoiseMode.STUDIO,
            vocalClarityMode = com.example.model.VocalClarityMode.OFF
        )
        com.example.engine.MultiBandAudioDenoiserProcessor.processPcm16Samples(
            samples = noiseOnly,
            channelCount = 1,
            sampleRateHz = sampleRate,
            denoiseMode = com.example.model.AudioDenoiseMode.STUDIO,
            vocalClarityMode = com.example.model.VocalClarityMode.OFF,
            state = denoiseState
        )
        val outputNoiseRms = rmsOf(noiseOnly, 14_400, 24_000)
        assertTrue(
            "Expected multi-band STUDIO denoiser to slash rumble+hiss RMS (in=$inputNoiseRms, out=$outputNoiseRms)",
            outputNoiseRms < inputNoiseRms * 0.38
        )

        // 2. Vocal clarity BROADCAST cuts 280Hz boxiness mud and boosts 2.4kHz vocal formants
        val mudTone = ShortArray(12_000) { i ->
            (kotlin.math.sin(2.0 * Math.PI * 280.0 * i / sampleRate) * 0.22 * 32767.0).toInt().toShort()
        }
        val inputMudRms = rmsOf(mudTone, 4_800, 12_000)
        val clarityMudState = com.example.engine.MultiBandAudioDenoiserProcessor.MultiBandDspState(
            sampleRateHz = sampleRate,
            channelCount = 1,
            denoiseMode = com.example.model.AudioDenoiseMode.OFF,
            vocalClarityMode = com.example.model.VocalClarityMode.BROADCAST
        )
        com.example.engine.MultiBandAudioDenoiserProcessor.processPcm16Samples(
            samples = mudTone,
            channelCount = 1,
            sampleRateHz = sampleRate,
            denoiseMode = com.example.model.AudioDenoiseMode.OFF,
            vocalClarityMode = com.example.model.VocalClarityMode.BROADCAST,
            state = clarityMudState
        )
        val outputMudRms = rmsOf(mudTone, 4_800, 12_000)
        assertTrue(
            "Expected BROADCAST clarity to cut 280Hz mud (in=$inputMudRms, out=$outputMudRms)",
            outputMudRms < inputMudRms * 0.85
        )

        val vocalFormant = ShortArray(12_000) { i ->
            (kotlin.math.sin(2.0 * Math.PI * 2400.0 * i / sampleRate) * 0.14 * 32767.0).toInt().toShort()
        }
        val inputVocalRms = rmsOf(vocalFormant, 4_800, 12_000)
        val clarityVocalState = com.example.engine.MultiBandAudioDenoiserProcessor.MultiBandDspState(
            sampleRateHz = sampleRate,
            channelCount = 1,
            denoiseMode = com.example.model.AudioDenoiseMode.OFF,
            vocalClarityMode = com.example.model.VocalClarityMode.BROADCAST
        )
        com.example.engine.MultiBandAudioDenoiserProcessor.processPcm16Samples(
            samples = vocalFormant,
            channelCount = 1,
            sampleRateHz = sampleRate,
            denoiseMode = com.example.model.AudioDenoiseMode.OFF,
            vocalClarityMode = com.example.model.VocalClarityMode.BROADCAST,
            state = clarityVocalState
        )
        val outputVocalRms = rmsOf(vocalFormant, 4_800, 12_000)
        assertTrue(
            "Expected BROADCAST clarity to boost 2.4kHz vocal formant (in=$inputVocalRms, out=$outputVocalRms)",
            outputVocalRms > inputVocalRms * 1.45
        )

        // 3. Config tracking & filter summary tags
        val cfg = EnhancementConfig(
            audioDenoise = com.example.model.AudioDenoiseMode.BALANCED,
            vocalClarity = com.example.model.VocalClarityMode.CRISP
        )
        assertTrue(cfg.hasAudioEdits)
        val summary = cfg.activeFilterSummary()
        assertTrue(summary.contains("Audio NR Balanced"))
        assertTrue(summary.contains("Voice Crisp"))
    }

    @Test
    fun `offline hardware modes, RAM cache budgets, and 30-60-120 fps frame pacing compute accurately`() {
        // Strictly 3 hardware backends: GPU, CPU, RAM
        val hwModes = com.example.model.OfflineHardwareMode.entries
        assertEquals(3, hwModes.size)
        assertEquals(com.example.model.OfflineHardwareMode.GPU, hwModes[0])
        assertEquals(com.example.model.OfflineHardwareMode.CPU, hwModes[1])
        assertEquals(com.example.model.OfflineHardwareMode.RAM, hwModes[2])

        // Strictly 3 export frame rate options: 30, 60, 120 FPS
        val fpsOptions = com.example.model.ExportFrameRate.entries
        assertEquals(3, fpsOptions.size)
        assertEquals(listOf(30, 60, 120), fpsOptions.map { it.fps })
        assertEquals(33_333L, com.example.model.FramePacingMath.frameIntervalUs(30))
        assertEquals(16_666L, com.example.model.FramePacingMath.frameIntervalUs(60))
        assertEquals(8_333L, com.example.model.FramePacingMath.frameIntervalUs(120))

        // RAM cache budget and ring frame slots stay safely bounded for 2K & 4K ARGB frames
        val budgetMb = com.example.model.HardwareComputeCapabilities.computeRamCacheBudgetMb(
            maxHeapMb = 512L,
            availableRamMb = 2048L
        )
        assertEquals(128, budgetMb)
        val slots4k = com.example.model.HardwareComputeCapabilities.computeMaxCachedFrames(3840, 2160, budgetMb)
        assertTrue("Expected 4K RAM ring slots in 2..8, got $slots4k", slots4k in 2..8)

        // Frame count scaling across 30 / 60 / 120 FPS over 1.0 second
        val count30 = com.example.model.FramePacingMath.computeExpectedOutputFrameCount(1_000_000L, 30)
        val count60 = com.example.model.FramePacingMath.computeExpectedOutputFrameCount(1_000_000L, 60)
        val count120 = com.example.model.FramePacingMath.computeExpectedOutputFrameCount(1_000_000L, 120)
        assertTrue(count30 in 30..32)
        assertTrue(count60 in 60..62)
        assertTrue(count120 in 120..122)

        // Temporal interpolation alpha halfway between two 30fps frames (0us -> 33,333us) for 60fps midpoint
        val alphaMid = com.example.model.FramePacingMath.computeInterpolationAlpha(
            targetPtsUs = 16_666L,
            prevPtsUs = 0L,
            currPtsUs = 33_333L
        )
        assertEquals(0.5f, alphaMid, 0.02f)

        // Config summary appends non-default hardware & FPS badges
        val defaultCfg = EnhancementConfig()
        assertEquals(com.example.model.OfflineHardwareMode.GPU, defaultCfg.hardwareMode)
        assertEquals(com.example.model.ExportFrameRate.FPS_30, defaultCfg.targetFrameRate)

        val ram120Cfg = EnhancementConfig(
            hardwareMode = com.example.model.OfflineHardwareMode.RAM,
            targetFrameRate = com.example.model.ExportFrameRate.FPS_120
        )
        val summary = ram120Cfg.activeFilterSummary()
        assertTrue(summary.contains(com.example.model.OfflineHardwareMode.RAM.badge))
        assertTrue(summary.contains("120 FPS"))
    }

    @Test
    fun `hardware telemetry math computes CPU, GPU duty, RAM, thermal severity, and sparkline history`() {
        // /proc/stat delta: total +400 ticks, idle +100 ticks -> 75% busy
        val sysCpu = com.example.model.HardwareTelemetryMath.computeProcStatCpuPercent(
            prevTotalTicks = 1000L,
            prevIdleTicks = 400L,
            currTotalTicks = 1400L,
            currIdleTicks = 500L
        )
        org.junit.Assert.assertNotNull(sysCpu)
        assertEquals(75f, sysCpu!!, 0.1f)

        // Process CPU delta: 800ms CPU across 4 cores in 400ms wall time -> 50%
        val procCpu = com.example.model.HardwareTelemetryMath.computeProcessCpuPercent(
            prevCpuMs = 1200L,
            currCpuMs = 2000L,
            prevWallMs = 5000L,
            currWallMs = 5400L,
            cpuCores = 4
        )
        org.junit.Assert.assertNotNull(procCpu)
        assertEquals(50f, procCpu!!, 0.1f)

        // GPU duty cycle at 60 FPS (16.67ms budget): 10ms frame -> ~60% GPU duty; CPU mode is low offload
        val gpuDuty = com.example.model.HardwareTelemetryMath.computeGpuDutyPercent(
            avgFrameTimeMs = 10f,
            targetFps = 60,
            hardwareMode = com.example.model.OfflineHardwareMode.GPU
        )
        assertEquals(60f, gpuDuty, 1.0f)

        val cpuModeGpuDuty = com.example.model.HardwareTelemetryMath.computeGpuDutyPercent(
            avgFrameTimeMs = 10f,
            targetFps = 60,
            hardwareMode = com.example.model.OfflineHardwareMode.CPU
        )
        assertTrue(cpuModeGpuDuty < 15f)

        // RAM utilization & formatting
        val ramPct = com.example.model.HardwareTelemetryMath.computeRamUtilizationPercent(
            usedMb = 6144L,
            totalMb = 8192L
        )
        assertEquals(75f, ramPct, 0.1f)
        assertEquals("6.0 GB", com.example.model.HardwareTelemetryMath.formatGbFromMb(6144L))
        assertEquals("256M", com.example.model.HardwareTelemetryMath.formatCompactMbOrGb(256L))
        assertEquals("1.5G", com.example.model.HardwareTelemetryMath.formatCompactMbOrGb(1536L))

        // Thermal severity escalates smoothly from cool -> critical
        val coolSev = com.example.model.HardwareTelemetryMath.computeThermalSeverityFraction(
            com.example.model.ThermalSnapshot(
                temperatureCelsius = 30f,
                thermalLevel = com.example.model.ThermalLevel.COOL
            )
        )
        val hotSev = com.example.model.HardwareTelemetryMath.computeThermalSeverityFraction(
            com.example.model.ThermalSnapshot(
                temperatureCelsius = 42f,
                thermalLevel = com.example.model.ThermalLevel.HOT
            )
        )
        assertTrue(hotSev > coolSev)

        // Rolling history buffer clamps size & values
        var buf = emptyList<Float>()
        for (i in 1..10) {
            buf = com.example.model.HardwareTelemetryMath.appendSample(buf, i * 15f, capacity = 5)
        }
        assertEquals(5, buf.size)
        assertEquals(100f, buf.last(), 0.01f)
    }

    @Test
    fun `temporal denoise blend weight rejects motion and boosts shadow grain removal`() {
        val zeroWeight = EnhancementConfig.computeTemporalBlendWeight(
            currLuma = 0.1f,
            prevLuma = 0.1f,
            chromaDeltaSq = 0f,
            amount = 0f
        )
        assertEquals(0f, zeroWeight, 0.0001f)

        val shadowWeight = EnhancementConfig.computeTemporalBlendWeight(
            currLuma = 0.12f,
            prevLuma = 0.15f,
            chromaDeltaSq = 0.001f,
            amount = 0.8f
        )
        val brightWeight = EnhancementConfig.computeTemporalBlendWeight(
            currLuma = 0.85f,
            prevLuma = 0.88f,
            chromaDeltaSq = 0.001f,
            amount = 0.8f
        )
        assertTrue(shadowWeight > brightWeight)

        val highMotionWeight = EnhancementConfig.computeTemporalBlendWeight(
            currLuma = 0.2f,
            prevLuma = 0.7f,
            chromaDeltaSq = 0.2f,
            amount = 0.8f
        )
        assertTrue(highMotionWeight < 0.05f)
        assertTrue(shadowWeight > 0.2f)
    }

    @Test
    fun `temporal denoise tiers and active summary update cleanly`() {
        assertEquals("Off", EnhancementConfig(temporalDenoiseAmount = 0f).temporalDenoiseTierLabel)
        assertEquals("Light Grain", EnhancementConfig(temporalDenoiseAmount = 0.25f).temporalDenoiseTierLabel)
        assertEquals("Low-Light", EnhancementConfig(temporalDenoiseAmount = 0.6f).temporalDenoiseTierLabel)
        assertEquals("Max Clean", EnhancementConfig(temporalDenoiseAmount = 0.9f).temporalDenoiseTierLabel)

        val cfg = EnhancementConfig(temporalDenoiseAmount = 0.65f, temporalDenoisePreviewEnabled = true)
        assertTrue(cfg.activeFilterSummary().any { it.contains("AI Temp NR 65%") })
    }

    @Test
    fun `saved project record preserves config settings and stable id`() {
        val id1 = com.example.data.local.SavedProjectRecord.stableIdForUri("content://media/video/123")
        val id2 = com.example.data.local.SavedProjectRecord.stableIdForUri("content://media/video/123")
        val id3 = com.example.data.local.SavedProjectRecord.stableIdForUri("content://media/video/456")
        assertEquals(id1, id2)
        assertTrue(id1 != id3)

        val record = com.example.data.local.SavedProjectRecord(
            id = id1,
            title = "Night Street",
            sourceUriString = "content://media/video/123",
            originalFormat = "MP4",
            width = 1920,
            height = 1080,
            durationMs = 15_000L,
            fileSizeBytes = 25_000_000L,
            hasAudio = true,
            cinemaLutName = com.example.model.CinemaLutPreset.KODAK_2383.name,
            temporalDenoiseAmount = 0.72f,
            targetFps = 60,
            status = com.example.data.local.ProjectStatus.DRAFT
        )
        val restored = record.applyToConfig(EnhancementConfig())
        assertEquals(com.example.model.CinemaLutPreset.KODAK_2383, restored.cinemaLut)
        assertEquals(0.72f, restored.temporalDenoiseAmount, 0.001f)
        assertEquals(60, restored.targetFrameRate.fps)
    }

    @Test
    fun `temp storage manager classifies only disposable artifacts`() {
        assertTrue(com.example.engine.MobileTempStorageManager.isTempArtifact("clip_stage1.mp4"))
        assertTrue(com.example.engine.MobileTempStorageManager.isTempArtifact("audio_pcm.raw"))
        assertTrue(com.example.engine.MobileTempStorageManager.isTempArtifact("projects.json.tmp"))
        assertTrue(com.example.engine.MobileTempStorageManager.isTempArtifact("render.part"))
        assertTrue(!com.example.engine.MobileTempStorageManager.isTempArtifact("4KUltraEnhance_4K_20261220.mp4"))
    }

    @Test
    fun `enhancement preset profiles apply one-tap settings and preserve clip edits`() {
        val base = EnhancementConfig(
            playbackSpeed = 1.5f,
            rotationDegrees = 90,
            hardwareMode = com.example.model.OfflineHardwareMode.CPU,
            trimRange = com.example.model.TrimRange(startMs = 2000L, endMs = 12000L)
        )

        val cinematic = com.example.model.EnhancementPresetProfile.CINEMATIC_4K.applyTo(base)
        assertEquals(com.example.model.CinemaLutPreset.KODAK_2383, cinematic.cinemaLut)
        assertEquals(1.5f, cinematic.playbackSpeed, 0.001f)
        assertEquals(90, cinematic.rotationDegrees)
        assertEquals(com.example.model.OfflineHardwareMode.CPU, cinematic.hardwareMode)
        assertEquals(2000L, cinematic.trimRange.startMs)
        assertEquals(
            com.example.model.EnhancementPresetProfile.CINEMATIC_4K,
            com.example.model.EnhancementPresetProfile.matchConfig(cinematic)
        )

        val anime = com.example.model.EnhancementPresetProfile.ANIME_UPSCALE.applyTo(base)
        assertTrue(anime.sharpenAmount > cinematic.sharpenAmount)
        assertEquals(
            com.example.model.EnhancementPresetProfile.ANIME_UPSCALE,
            com.example.model.EnhancementPresetProfile.matchConfig(anime)
        )

        val oldFootage = com.example.model.EnhancementPresetProfile.OLD_FOOTAGE.applyTo(base)
        assertTrue(oldFootage.temporalDenoiseAmount >= 0.70f)
        assertEquals(com.example.model.DeblurMode.BALANCED, oldFootage.deblurMode)
        assertEquals(
            com.example.model.EnhancementPresetProfile.OLD_FOOTAGE,
            com.example.model.EnhancementPresetProfile.matchConfig(oldFootage)
        )

        val customized = oldFootage.copy(sharpenAmount = 0.99f)
        assertEquals(null, com.example.model.EnhancementPresetProfile.matchConfig(customized))
    }

    @Test
    fun `audio cleanup presets configure noise reduction and normalization while preserving video settings`() {
        val base = EnhancementConfig(
            preserveAudio = false,
            audioGainDb = 6f,
            sharpenAmount = 0.8f,
            cinemaLut = com.example.model.CinemaLutPreset.KODAK_2383
        )

        val speech = com.example.model.AudioCleanupPreset.CLEAN_SPEECH.applyTo(base)
        assertTrue(speech.preserveAudio)
        assertEquals(com.example.model.AudioDenoiseMode.BALANCED, speech.audioDenoise)
        assertEquals(com.example.model.AudioNormalizationMode.STANDARD, speech.audioNormalization)
        assertEquals(com.example.model.VocalClarityMode.NATURAL, speech.vocalClarity)
        assertEquals(0f, speech.audioGainDb, 0.001f)
        assertEquals(0.8f, speech.sharpenAmount, 0.001f)
        assertEquals(com.example.model.CinemaLutPreset.KODAK_2383, speech.cinemaLut)
        assertEquals(
            com.example.model.AudioCleanupPreset.CLEAN_SPEECH,
            com.example.model.AudioCleanupPreset.matchConfig(speech)
        )

        val outdoor = com.example.model.AudioCleanupPreset.OUTDOOR_WIND.applyTo(speech)
        assertEquals(com.example.model.AudioDenoiseMode.STUDIO, outdoor.audioDenoise)
        assertEquals(
            com.example.model.AudioCleanupPreset.OUTDOOR_WIND,
            com.example.model.AudioCleanupPreset.matchConfig(outdoor)
        )

        val off = com.example.model.AudioCleanupPreset.ORIGINAL.applyTo(outdoor)
        assertEquals(com.example.model.AudioDenoiseMode.OFF, off.audioDenoise)
        assertEquals(com.example.model.AudioNormalizationMode.OFF, off.audioNormalization)
        assertEquals(com.example.model.VocalClarityMode.OFF, off.vocalClarity)
        assertEquals(
            com.example.model.AudioCleanupPreset.ORIGINAL,
            com.example.model.AudioCleanupPreset.matchConfig(off)
        )

        val custom = speech.copy(audioGainDb = 4f)
        assertEquals(null, com.example.model.AudioCleanupPreset.matchConfig(custom))
    }

    @Test
    fun `cube LUT parser handles identity 3D LUT, trilinear sampling, and atlas RGBA sizing`() {
        val identityCube = """
            # Identity 2x2x2 cube
            TITLE "Test Identity"
            LUT_3D_SIZE 2
            0.0 0.0 0.0
            1.0 0.0 0.0
            0.0 1.0 0.0
            1.0 1.0 0.0
            0.0 0.0 1.0
            1.0 0.0 1.0
            0.0 1.0 1.0
            1.0 1.0 1.0
        """.trimIndent()

        val lut = com.example.model.CubeLutParser.parseCube(identityCube)
        assertEquals("Test Identity", lut.title)
        assertEquals(2, lut.size)

        val out = FloatArray(3)
        lut.sampleRgb(0.25f, 0.5f, 0.75f, out)
        assertEquals(0.25f, out[0], 1e-4f)
        assertEquals(0.50f, out[1], 1e-4f)
        assertEquals(0.75f, out[2], 1e-4f)

        val atlas = lut.toAtlasRgbaBuffer()
        assertEquals(2 * 2 * 2 * 4, atlas.remaining())
        assertEquals(3, lut.extractSwatchColors().size)
    }

    @Test
    fun `cube LUT parser applies DOMAIN_MIN and DOMAIN_MAX and blends by intensity`() {
        val domainCube = """
            TITLE "Warm Domain"
            DOMAIN_MIN 0.1 0.1 0.1
            DOMAIN_MAX 0.9 0.9 0.9
            LUT_3D_SIZE 2
            0.0 0.0 0.0
            1.0 0.2 0.0
            0.0 1.0 0.0
            1.0 1.0 0.0
            0.0 0.0 0.8
            1.0 0.0 0.8
            0.0 1.0 0.8
            1.0 1.0 0.8
        """.trimIndent()

        val lut = com.example.model.CubeLutParser.parseCube(domainCube)
        val out = FloatArray(3)

        // At domainMin (0.1, 0.1, 0.1), maps to lattice (0, 0, 0) -> (0, 0, 0)
        lut.sampleRgb(0.1f, 0.1f, 0.1f, out)
        assertEquals(0f, out[0], 1e-4f)
        assertEquals(0f, out[1], 1e-4f)
        assertEquals(0f, out[2], 1e-4f)

        // Halfway intensity blends original (0.9, 0.1, 0.1) with LUT (1.0, 0.2, 0.0)
        lut.applyToRgb(0.9f, 0.1f, 0.1f, 0.5f, out)
        assertEquals(0.95f, out[0], 1e-4f)
        assertEquals(0.15f, out[1], 1e-4f)
        assertEquals(0.05f, out[2], 1e-4f)

        // Zero intensity returns clamped original unchanged
        lut.applyToRgb(0.33f, 0.44f, 0.55f, 0.0f, out)
        assertEquals(0.33f, out[0], 1e-4f)
        assertEquals(0.44f, out[1], 1e-4f)
        assertEquals(0.55f, out[2], 1e-4f)
    }

    @Test
    fun `cube LUT parser converts 1D LUT to 17x17x17 3D LUT and downsamples cleanly`() {
        val cube1d = """
            TITLE "Lift 1D"
            LUT_1D_SIZE 3
            0.1 0.0 0.0
            0.5 0.5 0.5
            1.0 0.9 0.8
        """.trimIndent()

        val lut = com.example.model.CubeLutParser.parseCube(cube1d)
        assertEquals(17, lut.size)
        val out = FloatArray(3)
        lut.sampleRgb(0f, 0f, 0f, out)
        assertEquals(0.1f, out[0], 1e-3f)
        assertEquals(0.0f, out[1], 1e-3f)
        assertEquals(0.0f, out[2], 1e-3f)

        lut.sampleRgb(1f, 1f, 1f, out)
        assertEquals(1.0f, out[0], 1e-3f)
        assertEquals(0.9f, out[1], 1e-3f)
        assertEquals(0.8f, out[2], 1e-3f)

        val downsampled = com.example.model.CubeLutParser.downsample(lut, 9)
        assertEquals(9, downsampled.size)
        assertEquals(9 * 9 * 9 * 3, downsampled.rgbTable.size)
        assertEquals(9 * 9 * 9 * 4, downsampled.toAtlasRgbaBuffer().remaining())
    }

    @Test
    fun `cube LUT parser rejects empty, missing header, and incomplete tables`() {
        fun assertThrowsIae(block: () -> Unit) {
            var threw = false
            try {
                block()
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue("Expected IllegalArgumentException", threw)
        }

        assertThrowsIae { com.example.model.CubeLutParser.parseCube("   ") }
        assertThrowsIae { com.example.model.CubeLutParser.parseCube("TITLE \"No Size\"\n0 0 0\n1 1 1") }
        assertThrowsIae {
            com.example.model.CubeLutParser.parseCube("LUT_3D_SIZE 2\n0 0 0\n1 0 0\n")
        }
    }

    @Test
    fun `custom LUT codec roundtrips cubeFilePath and cubeSize`() {
        val cubePreset = com.example.model.CustomCinemaLutPreset(
            id = "cube_123",
            name = "Fuji Eterna",
            tagline = "Imported .cube 3D LUT (33³)",
            params = com.example.model.CinemaLutParams.identity(),
            createdAtMs = 1_700_000_000_000L,
            cubeFilePath = "/data/user/0/com.example/files/custom_luts/cube_123.cube",
            cubeSize = 33
        )
        val encoded = com.example.model.CustomLutCodec.encodeList(listOf(cubePreset))
        val decoded = com.example.model.CustomLutCodec.decodeList(encoded)
        assertEquals(1, decoded.size)
        assertEquals(cubePreset.id, decoded[0].id)
        assertEquals(cubePreset.name, decoded[0].name)
        assertEquals(cubePreset.cubeFilePath, decoded[0].cubeFilePath)
        assertEquals(33, decoded[0].cubeSize)
        assertTrue(decoded[0].isCubeLut)
    }

    @Test
    fun `optical flow estimator tracks moving texture direction and synthesizes centered midpoint frame`() {
        val w = 32
        val h = 24
        fun renderShiftedTexture(shiftX: Int, shiftY: Int): IntArray {
            return IntArray(w * h) { idx ->
                val x = idx % w - shiftX
                val y = idx / w - shiftY
                val luma = (
                    kotlin.math.sin(x * 0.55) * 60.0 +
                        kotlin.math.cos(y * 0.55) * 60.0 +
                        kotlin.math.sin((x + y) * 0.35) * 35.0 +
                        128.0
                    ).toInt().coerceIn(0, 255)
                (0xFF shl 24) or (luma shl 16) or (luma shl 8) or luma
            }
        }

        // Shift scene +4 px horizontally between prev and curr
        val prevPixels = renderShiftedTexture(0, 0)
        val currPixels = renderShiftedTexture(4, 0)
        val prevLuma = com.example.engine.OpticalFlowEstimator.extractLumaGrid(prevPixels, w, h, w, h)
        val currLuma = com.example.engine.OpticalFlowEstimator.extractLumaGrid(currPixels, w, h, w, h)

        val flow = com.example.engine.OpticalFlowEstimator.estimateMotionField(
            prevLuma = prevLuma,
            currLuma = currLuma,
            gridWidth = w,
            gridHeight = h,
            mode = com.example.model.FrameInterpolationMode.OPTICAL_FLOW_HQ
        )
        assertEquals(false, flow.isSceneCut)
        assertTrue("Expected non-zero motion magnitude, got ${flow.averageMotionMagnitudePx}", flow.averageMotionMagnitudePx > 1.5f)

        // Check center interior vector aligns with +X forward shift and -X backward shift
        val centerIdx = (h / 2) * w + (w / 2)
        assertTrue("Expected positive fwdU, got ${flow.fwdU[centerIdx]}", flow.fwdU[centerIdx] > 0.05f)
        assertTrue("Expected negative bwdU, got ${flow.bwdU[centerIdx]}", flow.bwdU[centerIdx] < -0.05f)
        assertTrue("Expected near-zero fwdV, got ${flow.fwdV[centerIdx]}", kotlin.math.abs(flow.fwdV[centerIdx]) < 0.05f)

        // Midpoint frame (alpha=0.5) should match ground-truth +2px shifted scene much closer than naive 50/50 blend
        val groundTruthMid = renderShiftedTexture(2, 0)
        val warpedMid = IntArray(w * h)
        com.example.engine.OpticalFlowEstimator.warpAndBlendFrames(
            prevPixels = prevPixels,
            currPixels = currPixels,
            width = w,
            height = h,
            flow = flow,
            alpha = 0.5f,
            dstPixels = warpedMid
        )

        var warpErr = 0.0
        var blendErr = 0.0
        for (y in 4 until h - 4) {
            for (x in 6 until w - 6) {
                val i = y * w + x
                val gt = groundTruthMid[i] and 0xFF
                val wp = warpedMid[i] and 0xFF
                val bl = ((prevPixels[i] and 0xFF) + (currPixels[i] and 0xFF)) / 2
                warpErr += kotlin.math.abs(gt - wp)
                blendErr += kotlin.math.abs(gt - bl)
            }
        }
        assertTrue(
            "Expected optical flow midpoint error ($warpErr) < naive frame blend error ($blendErr)",
            warpErr < blendErr * 0.55
        )
    }

    @Test
    fun `optical flow flags hard scene cuts and falls back to nearest frame without ghosting`() {
        val w = 16
        val h = 16
        val black = IntArray(w * h) { (0xFF shl 24) }
        val white = IntArray(w * h) { (0xFF shl 24) or 0xFFFFFF }
        val blackLuma = com.example.engine.OpticalFlowEstimator.extractLumaGrid(black, w, h, w, h)
        val whiteLuma = com.example.engine.OpticalFlowEstimator.extractLumaGrid(white, w, h, w, h)

        val flow = com.example.engine.OpticalFlowEstimator.estimateMotionField(
            prevLuma = blackLuma,
            currLuma = whiteLuma,
            gridWidth = w,
            gridHeight = h
        )
        assertTrue(flow.isSceneCut)

        val outEarly = IntArray(w * h)
        com.example.engine.OpticalFlowEstimator.warpAndBlendFrames(black, white, w, h, flow, 0.25f, outEarly)
        assertEquals(0, outEarly[0] and 0xFF)

        val outLate = IntArray(w * h)
        com.example.engine.OpticalFlowEstimator.warpAndBlendFrames(black, white, w, h, flow, 0.75f, outLate)
        assertEquals(255, outLate[0] and 0xFF)
    }

    @Test
    fun `enhancement config summarizes optical flow mode at 60fps and 120fps`() {
        val cfg60 = EnhancementConfig(
            targetFrameRate = com.example.model.ExportFrameRate.FPS_60,
            frameInterpolationMode = com.example.model.FrameInterpolationMode.OPTICAL_FLOW
        )
        assertTrue(cfg60.activeFilterSummary().contains("60 FPS"))
        assertTrue(cfg60.activeFilterSummary().contains("Optical Flow"))

        val cfg120Hq = EnhancementConfig(
            targetFrameRate = com.example.model.ExportFrameRate.FPS_120,
            frameInterpolationMode = com.example.model.FrameInterpolationMode.OPTICAL_FLOW_HQ
        )
        assertTrue(cfg120Hq.activeFilterSummary().contains("120 FPS"))
        assertTrue(cfg120Hq.activeFilterSummary().contains("Optical Flow HQ"))

        val cfgBlend = EnhancementConfig(
            targetFrameRate = com.example.model.ExportFrameRate.FPS_60,
            frameInterpolationMode = com.example.model.FrameInterpolationMode.BLEND
        )
        assertTrue(cfgBlend.activeFilterSummary().contains("60 FPS"))
        assertEquals(false, cfgBlend.activeFilterSummary().contains("Optical Flow"))
    }

    @Test
    fun `mobile storage manager breaks down cache, temp exports, drafts, LUTs, and cleans safely`() {
        val root = java.nio.file.Files.createTempDirectory("ultra_storage_test").toFile()
        try {
            val cacheDir = File(root, "cache").apply { mkdirs() }
            val exportsDir = File(root, "enhanced_exports").apply { mkdirs() }
            val projectDir = File(root, "project_history").apply { mkdirs() }
            val historyDir = File(root, "enhanced_history").apply { mkdirs() }
            val lutsDir = File(root, "custom_luts").apply { mkdirs() }

            File(cacheDir, "thumb_1.jpg").writeBytes(ByteArray(1000))
            File(exportsDir, "clip_stage1.mp4").writeBytes(ByteArray(2000))
            File(exportsDir, "clip_audio_tmp.mp4").writeBytes(ByteArray(500))
            File(exportsDir, "final_4k.mp4").writeBytes(ByteArray(4000))
            File(projectDir, "draft_temp.tmp").writeBytes(ByteArray(300))
            File(projectDir, "projects.json").writeBytes(ByteArray(200))
            File(historyDir, "rendered_master.mp4").writeBytes(ByteArray(5000))
            File(lutsDir, "cinema.cube").writeBytes(ByteArray(600))

            val before = com.example.engine.MobileTempStorageManager.inspectDirectories(
                cacheDir = cacheDir,
                exportsDir = exportsDir,
                projectDir = projectDir,
                historyDir = historyDir,
                customLutsDir = lutsDir,
                availableDeviceBytes = 50_000L,
                totalDeviceBytes = 100_000L
            )
            assertEquals(1000L, before.previewCacheBytes)
            assertEquals(1, before.previewCacheFileCount)
            assertEquals(2800L, before.tempExportBytes)
            assertEquals(3, before.tempExportFileCount)
            assertEquals(3800L, before.reclaimableBytes)
            assertEquals(200L, before.projectDraftBytes)
            assertEquals(600L, before.customLutBytes)
            assertEquals(9000L, before.renderedOutputsBytes)
            assertEquals(13600L, before.totalAppBytes)
            assertEquals(0.5f, before.deviceUsedRatio, 1e-4f)
            assertEquals(5, before.categories.size)

            val reclaimed = com.example.engine.MobileTempStorageManager.clearTempDirectories(
                cacheDir = cacheDir,
                exportsDir = exportsDir,
                projectDir = projectDir,
                skipActiveExportFiles = false
            )
            assertEquals(3800L, reclaimed)

            val after = com.example.engine.MobileTempStorageManager.inspectDirectories(
                cacheDir = cacheDir,
                exportsDir = exportsDir,
                projectDir = projectDir,
                historyDir = historyDir,
                customLutsDir = lutsDir
            )
            assertEquals(0L, after.previewCacheBytes)
            assertEquals(0L, after.tempExportBytes)
            assertEquals(0L, after.reclaimableBytes)
            assertEquals(200L, after.projectDraftBytes)
            assertEquals(600L, after.customLutBytes)
            assertEquals(9000L, after.renderedOutputsBytes)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `export video codec supports H264 and HEVC with safe MP4 and MKV pairing rules`() {
        assertEquals("video/avc", com.example.model.ExportVideoCodec.H264.mimeType)
        assertEquals("video/hevc", com.example.model.ExportVideoCodec.H265.mimeType)
        assertEquals("H.264", com.example.model.ExportVideoCodec.H264.shortLabel)
        assertEquals("HEVC", com.example.model.ExportVideoCodec.H265.shortLabel)

        // Selecting HEVC with MKV switches container to MP4
        val (containerForHevc, hevcNote) = com.example.model.ExportContainerFormat.resolveWithVideoCodecSelection(
            currentContainer = com.example.model.ExportContainerFormat.MKV,
            desiredVideo = com.example.model.ExportVideoCodec.H265
        )
        assertEquals(com.example.model.ExportContainerFormat.MP4, containerForHevc)
        org.junit.Assert.assertNotNull(hevcNote)

        // Selecting HEVC when already on MP4 keeps MP4 without warning
        val (stayMp4, stayNote) = com.example.model.ExportContainerFormat.resolveWithVideoCodecSelection(
            currentContainer = com.example.model.ExportContainerFormat.MP4,
            desiredVideo = com.example.model.ExportVideoCodec.H265
        )
        assertEquals(com.example.model.ExportContainerFormat.MP4, stayMp4)
        org.junit.Assert.assertNull(stayNote)

        // Selecting MKV while HEVC is active switches encoder back to H.264
        val (codecForMkv, mkvNote) = com.example.model.ExportContainerFormat.resolveVideoWithContainerSelection(
            desiredContainer = com.example.model.ExportContainerFormat.MKV,
            currentVideo = com.example.model.ExportVideoCodec.H265
        )
        assertEquals(com.example.model.ExportVideoCodec.H264, codecForMkv)
        org.junit.Assert.assertNotNull(mkvNote)

        // effectiveExportVideoCodec enforces H.264 for MKV or PCM exports and keeps H.265 for MP4
        val mp4Hevc = EnhancementConfig(
            exportContainerFormat = com.example.model.ExportContainerFormat.MP4,
            exportAudioCodec = com.example.model.ExportAudioCodec.AAC,
            exportVideoCodec = com.example.model.ExportVideoCodec.H265
        )
        assertEquals(com.example.model.ExportVideoCodec.H265, mp4Hevc.effectiveExportVideoCodec())
        assertTrue(mp4Hevc.activeFilterSummary().contains("HEVC"))

        val mkvHevc = mp4Hevc.copy(exportContainerFormat = com.example.model.ExportContainerFormat.MKV)
        assertEquals(com.example.model.ExportVideoCodec.H264, mkvHevc.effectiveExportVideoCodec())
        assertEquals(false, mkvHevc.activeFilterSummary().contains("HEVC"))

        val pcmHevc = mp4Hevc.copy(exportAudioCodec = com.example.model.ExportAudioCodec.PCM)
        assertEquals(com.example.model.ExportVideoCodec.H264, pcmHevc.effectiveExportVideoCodec())
        assertEquals(false, pcmHevc.activeFilterSummary().contains("HEVC"))
    }

    @Test
    fun `color grading presets apply Cinematic, Warm, Cool, and Vivid grades cleanly and preserve non-color edits`() {
        val entries = com.example.model.ColorGradingPreset.entries
        assertEquals(listOf("Cinematic", "Warm", "Cool", "Vivid"), entries.map { it.label })

        val base = EnhancementConfig(
            sharpenAmount = 0.62f,
            denoiseAmount = 0.28f,
            audioGainDb = 3.0f,
            exportVideoCodec = com.example.model.ExportVideoCodec.H265,
            targetFrameRate = com.example.model.ExportFrameRate.FPS_60
        )

        entries.forEach { preset ->
            val applied = preset.applyTo(base)
            // Non-color settings preserved
            assertEquals(base.sharpenAmount, applied.sharpenAmount, 1e-4f)
            assertEquals(base.denoiseAmount, applied.denoiseAmount, 1e-4f)
            assertEquals(base.audioGainDb, applied.audioGainDb, 1e-4f)
            assertEquals(base.exportVideoCodec, applied.exportVideoCodec)
            assertEquals(base.targetFrameRate, applied.targetFrameRate)

            // Active color preset matches and clears any active custom LUT
            org.junit.Assert.assertNull(applied.activeCustomLut)
            assertEquals(preset, com.example.model.ColorGradingPreset.matchConfig(applied))
            assertTrue(applied.activeFilterSummary().contains("Grade ${preset.label}"))

            // Tweaking warmth unmatches the preset
            val tweaked = applied.copy(warmthDelta = applied.warmthDelta + 0.08f)
            org.junit.Assert.assertNull(com.example.model.ColorGradingPreset.matchConfig(tweaked))
        }

        // Cool shifts negative warmth; Warm shifts positive warmth; Vivid boosts saturation strongest
        assertTrue(com.example.model.ColorGradingPreset.COOL.warmthDelta < 0f)
        assertTrue(com.example.model.ColorGradingPreset.WARM.warmthDelta > 0f)
        assertTrue(
            com.example.model.ColorGradingPreset.VIVID.saturationDelta >
                com.example.model.ColorGradingPreset.CINEMATIC.saturationDelta
        )
    }
}
