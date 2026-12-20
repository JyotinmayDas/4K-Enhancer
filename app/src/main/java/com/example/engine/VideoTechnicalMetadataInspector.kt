package com.example.engine

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.model.ProcessingPowerProfile
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Read-only technical metadata snapshot extracted directly from container headers
 * and elementary media tracks via MediaExtractor and MediaMetadataRetriever.
 */
data class VideoTechnicalMetadata(
    val displayName: String,
    val containerFormat: String,
    val containerMimeType: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val overallBitrateBps: Long,
    val videoCodecName: String,
    val videoCodecMime: String,
    val codecProfileLevel: String?,
    val displayWidth: Int,
    val displayHeight: Int,
    val codedWidth: Int,
    val codedHeight: Int,
    val rotationDegrees: Int,
    val aspectRatioLabel: String,
    val videoBitrateBps: Long,
    val frameRateFps: Float?,
    val frameCount: Long?,
    val pixelFormatLabel: String,
    val colorSpaceLabel: String,
    val hasAudio: Boolean,
    val audioCodecName: String?,
    val audioCodecMime: String?,
    val audioBitrateBps: Long?,
    val audioSampleRateHz: Int?,
    val audioChannelCount: Int?,
    val audioChannelLayout: String?,
    val embeddedTags: Map<String, String> = emptyMap()
) {
    val resolutionLabel: String
        get() = if (displayWidth > 0 && displayHeight > 0) "$displayWidth × $displayHeight" else "Unknown"

    val pixelCount: Long
        get() = displayWidth.toLong() * displayHeight.toLong()
}

/**
 * Extracts read-only technical stream details (codec, profile/level, bitrate, frame rate,
 * pixel format, color space, audio parameters, and container info) for original and enhanced videos.
 */
object VideoTechnicalMetadataInspector {

    suspend fun inspectUri(
        context: Context,
        uri: Uri,
        fallbackName: String = "video.mp4",
        fallbackSizeBytes: Long = 0L,
        powerProfile: ProcessingPowerProfile = com.example.model.EnhancementConfig().resolvePowerProfile()
    ): Result<VideoTechnicalMetadata> = ProcessingThrottleController.runBackgroundTask(powerProfile) {
        runCatching {
            val resolver = context.contentResolver
            var displayName = fallbackName
            var fileSizeBytes = fallbackSizeBytes
            val resolvedMime = resolver.getType(uri).orEmpty().lowercase(Locale.US)

            if (uri.scheme == "file") {
                val f = uri.path?.let { File(it) }
                if (f != null && f.exists()) {
                    displayName = f.name
                    if (fileSizeBytes <= 0L) fileSizeBytes = f.length()
                }
            } else {
                runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                        ?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                                    displayName = cursor.getString(nameIdx)
                                }
                                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                    fileSizeBytes = cursor.getLong(sizeIdx)
                                }
                            }
                        }
                }
                if (fileSizeBytes <= 0L) {
                    runCatching {
                        resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                            if (afd.length > 0L) fileSizeBytes = afd.length
                        }
                    }
                }
            }

            inspectInternal(
                setExtractorSource = { ext ->
                    if (uri.scheme == "file" && uri.path != null) {
                        ext.setDataSource(uri.path!!)
                    } else {
                        ext.setDataSource(context, uri, null)
                    }
                },
                setRetrieverSource = { ret ->
                    if (uri.scheme == "file" && uri.path != null) {
                        ret.setDataSource(uri.path!!)
                    } else {
                        ret.setDataSource(context, uri)
                    }
                },
                displayName = displayName,
                hintedMime = resolvedMime,
                fileSizeBytes = fileSizeBytes
            )
        }
    }

    suspend fun inspectFile(
        file: File,
        powerProfile: ProcessingPowerProfile = com.example.model.EnhancementConfig().resolvePowerProfile()
    ): Result<VideoTechnicalMetadata> = ProcessingThrottleController.runBackgroundTask(powerProfile) {
        runCatching {
            if (!file.exists()) {
                throw IllegalStateException("File is no longer available on device storage.")
            }
            val extLower = file.extension.lowercase(Locale.US)
            val mime = when (extLower) {
                "mov" -> "video/quicktime"
                "webm" -> "video/webm"
                "mkv" -> "video/x-matroska"
                else -> "video/mp4"
            }
            inspectInternal(
                setExtractorSource = { it.setDataSource(file.absolutePath) },
                setRetrieverSource = { it.setDataSource(file.absolutePath) },
                displayName = file.name,
                hintedMime = mime,
                fileSizeBytes = file.length()
            )
        }
    }

    private fun inspectInternal(
        setExtractorSource: (MediaExtractor) -> Unit,
        setRetrieverSource: (MediaMetadataRetriever) -> Unit,
        displayName: String,
        hintedMime: String,
        fileSizeBytes: Long
    ): VideoTechnicalMetadata {
        val retriever = MediaMetadataRetriever()
        val extractor = MediaExtractor()
        try {
            setRetrieverSource(retriever)
            setExtractorSource(extractor)

            val retWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val retHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val retRotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val retDurationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val retBitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            val retMime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty().lowercase(Locale.US)
            val captureFps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
            val retFrameCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull()
            } else null

            val retColorStandard = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_STANDARD)?.toIntOrNull()
            } else null
            val retColorTransfer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)?.toIntOrNull()
            } else null
            val retColorRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_RANGE)?.toIntOrNull()
            } else null
            val retBitDepth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()
            } else null

            val embeddedTags = buildMap {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Title", it) }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Artist", it) }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Album", it) }
                val year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                    ?.trim()?.takeIf { it.isNotEmpty() }
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
                        ?.trim()?.takeIf { it.isNotEmpty() }
                if (year != null) put("Date / Year", year)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Location", it) }
            }

            var videoTrackIndex = -1
            var videoFormat: MediaFormat? = null
            var audioFormat: MediaFormat? = null

            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US) ?: continue
                if (mime.startsWith("video/") && videoFormat == null) {
                    videoTrackIndex = i
                    videoFormat = fmt
                } else if (mime.startsWith("audio/") && audioFormat == null) {
                    audioFormat = fmt
                }
            }

            val vMime = videoFormat?.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US).orEmpty()
            val codedW = videoFormat?.safeInt(MediaFormat.KEY_WIDTH) ?: retWidth
            val codedH = videoFormat?.safeInt(MediaFormat.KEY_HEIGHT) ?: retHeight
            val rotation = ((videoFormat?.safeInt(MediaFormat.KEY_ROTATION) ?: retRotation) % 360 + 360) % 360
            val displayW = if (rotation == 90 || rotation == 270) codedH else codedW
            val displayH = if (rotation == 90 || rotation == 270) codedW else codedH

            val trackDurationMs = videoFormat?.safeLong(MediaFormat.KEY_DURATION)?.let { it / 1000L } ?: 0L
            val durationMs = maxOf(retDurationMs, trackDurationMs)

            val formatBitrate = videoFormat?.safeInt(MediaFormat.KEY_BIT_RATE)?.toLong()
                ?.takeIf { it > 0L }
            val aMime = audioFormat?.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US)
            val aSampleRate = audioFormat?.safeInt(MediaFormat.KEY_SAMPLE_RATE)?.takeIf { it > 0 }
            val aChannels = audioFormat?.safeInt(MediaFormat.KEY_CHANNEL_COUNT)?.takeIf { it > 0 }
            val rawABitrate = audioFormat?.safeInt(MediaFormat.KEY_BIT_RATE)?.toLong()?.takeIf { it > 0L }
            val aBitrate = when {
                rawABitrate != null -> rawABitrate
                aMime == MediaFormat.MIMETYPE_AUDIO_RAW && aSampleRate != null && aChannels != null ->
                    aSampleRate.toLong() * aChannels.toLong() * 16L
                else -> null
            }

            val overallBitrateBps = when {
                retBitrateBps > 0L -> retBitrateBps
                fileSizeBytes > 0L && durationMs > 0L -> ((fileSizeBytes * 8_000.0) / durationMs.toDouble()).roundToLong()
                else -> 0L
            }
            val videoBitrateBps = when {
                formatBitrate != null -> formatBitrate
                overallBitrateBps > 0L && aBitrate != null && overallBitrateBps > aBitrate -> overallBitrateBps - aBitrate
                overallBitrateBps > 0L -> overallBitrateBps
                else -> 0L
            }

            val headerFps = videoFormat?.safeFloatOrInt(MediaFormat.KEY_FRAME_RATE)?.takeIf { it in 1f..480f }
            val sampledFps = if (headerFps == null && videoTrackIndex >= 0) {
                measureSampledFrameRate(extractor, videoTrackIndex)
            } else null
            val derivedFps = if (retFrameCount != null && retFrameCount > 1L && durationMs > 100L) {
                (retFrameCount.toDouble() / (durationMs.toDouble() / 1000.0)).toFloat().takeIf { it in 1f..480f }
            } else null
            val frameRateFps = headerFps ?: sampledFps ?: captureFps?.takeIf { it in 1f..480f } ?: derivedFps

            val estimatedFrameCount = retFrameCount ?: if (frameRateFps != null && durationMs > 0L) {
                ((durationMs / 1000.0) * frameRateFps.toDouble()).roundToLong().coerceAtLeast(1L)
            } else null

            val vProfile = videoFormat?.safeInt(MediaFormat.KEY_PROFILE)
            val vLevel = videoFormat?.safeInt(MediaFormat.KEY_LEVEL)
            val vColorFormat = videoFormat?.safeInt(MediaFormat.KEY_COLOR_FORMAT)
            val fmtColorStandard = videoFormat?.safeInt(MediaFormat.KEY_COLOR_STANDARD) ?: retColorStandard
            val fmtColorTransfer = videoFormat?.safeInt(MediaFormat.KEY_COLOR_TRANSFER) ?: retColorTransfer
            val fmtColorRange = videoFormat?.safeInt(MediaFormat.KEY_COLOR_RANGE) ?: retColorRange

            val containerMime = retMime.ifBlank { hintedMime }.ifBlank { "video/mp4" }
            val containerFormat = resolveContainerDescription(containerMime, displayName)

            return VideoTechnicalMetadata(
                displayName = displayName,
                containerFormat = containerFormat,
                containerMimeType = containerMime,
                fileSizeBytes = fileSizeBytes,
                durationMs = durationMs,
                overallBitrateBps = overallBitrateBps,
                videoCodecName = friendlyVideoCodec(vMime),
                videoCodecMime = vMime.ifBlank { "Unknown" },
                codecProfileLevel = resolveCodecProfileLabel(vMime, vProfile, vLevel),
                displayWidth = displayW,
                displayHeight = displayH,
                codedWidth = codedW,
                codedHeight = codedH,
                rotationDegrees = rotation,
                aspectRatioLabel = formatAspectRatio(displayW, displayH),
                videoBitrateBps = videoBitrateBps,
                frameRateFps = frameRateFps,
                frameCount = estimatedFrameCount,
                pixelFormatLabel = resolvePixelFormat(
                    mime = vMime,
                    profile = vProfile,
                    colorFormat = vColorFormat,
                    colorTransfer = fmtColorTransfer,
                    bitDepthHint = retBitDepth
                ),
                colorSpaceLabel = resolveColorSpace(
                    colorStandard = fmtColorStandard,
                    colorTransfer = fmtColorTransfer,
                    colorRange = fmtColorRange
                ),
                hasAudio = audioFormat != null,
                audioCodecName = aMime?.let { friendlyAudioCodec(it) },
                audioCodecMime = aMime,
                audioBitrateBps = aBitrate,
                audioSampleRateHz = aSampleRate,
                audioChannelCount = aChannels,
                audioChannelLayout = aChannels?.let { formatChannelLayout(it) },
                embeddedTags = embeddedTags
            )
        } finally {
            runCatching { extractor.release() }
            runCatching { retriever.release() }
        }
    }

    private fun measureSampledFrameRate(extractor: MediaExtractor, videoTrackIndex: Int): Float? {
        return runCatching {
            extractor.selectTrack(videoTrackIndex)
            val timestamps = ArrayList<Long>(48)
            var count = 0
            while (count < 48) {
                val pts = extractor.sampleTime
                if (pts < 0L) break
                timestamps.add(pts)
                if (!extractor.advance()) break
                count++
            }
            extractor.unselectTrack(videoTrackIndex)
            estimateFpsFromSampleTimestampsUs(timestamps)
        }.getOrNull()
    }

    /**
     * Computes robust frame rate from potentially B-frame-reordered presentation timestamps (in µs)
     * by sorting and taking the median positive inter-frame delta.
     */
    internal fun estimateFpsFromSampleTimestampsUs(timestampsUs: List<Long>): Float? {
        if (timestampsUs.size < 3) return null
        val sorted = timestampsUs.distinct().sorted()
        if (sorted.size < 3) return null
        val deltas = ArrayList<Long>(sorted.size - 1)
        for (i in 1 until sorted.size) {
            val d = sorted[i] - sorted[i - 1]
            if (d in 2_000L..1_000_000L) {
                deltas.add(d)
            }
        }
        if (deltas.isEmpty()) return null
        deltas.sort()
        val medianDeltaUs = deltas[deltas.size / 2]
        if (medianDeltaUs <= 0L) return null
        val fps = (1_000_000.0 / medianDeltaUs.toDouble()).toFloat()
        return fps.takeIf { it in 1f..480f }
    }

    fun formatBitrate(bps: Long): String {
        if (bps <= 0L) return "Unknown"
        return when {
            bps >= 1_000_000L -> String.format(Locale.US, "%.2f Mbps", bps / 1_000_000.0)
            bps >= 1_000L -> String.format(Locale.US, "%.0f kbps", bps / 1_000.0)
            else -> "$bps bps"
        }
    }

    fun formatFrameRate(fps: Float?): String {
        if (fps == null || fps <= 0f) return "Unknown"
        val roundedInt = fps.roundToInt().toFloat()
        return if (abs(fps - roundedInt) < 0.02f) {
            String.format(Locale.US, "%.0f fps", roundedInt)
        } else {
            String.format(Locale.US, "%.2f fps", fps)
        }
    }

    fun formatSampleRate(hz: Int?): String {
        if (hz == null || hz <= 0) return "Unknown"
        val khz = hz / 1000.0
        return if (hz % 1000 == 0) {
            String.format(Locale.US, "%.0f kHz", khz)
        } else {
            String.format(Locale.US, "%.1f kHz", khz)
        }
    }

    fun formatChannelLayout(channels: Int): String = when (channels) {
        1 -> "Mono (1 ch)"
        2 -> "Stereo (2 ch)"
        6 -> "5.1 Surround (6 ch)"
        8 -> "7.1 Surround (8 ch)"
        else -> "$channels channels"
    }

    fun formatAspectRatio(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "Unknown"
        val ratio = width.toFloat() / height.toFloat()
        val known = listOf(
            16f / 9f to "16:9",
            9f / 16f to "9:16",
            4f / 3f to "4:3",
            3f / 4f to "3:4",
            1f to "1:1",
            4f / 5f to "4:5",
            21f / 9f to "21:9",
            3f / 2f to "3:2",
            2f / 3f to "2:3"
        )
        known.firstOrNull { abs(it.first - ratio) < 0.025f }?.let { return it.second }
        return String.format(Locale.US, "%.2f:1", ratio)
    }

    internal fun resolvePixelFormat(
        mime: String?,
        profile: Int?,
        colorFormat: Int?,
        colorTransfer: Int?,
        bitDepthHint: Int?
    ): String {
        val isHdrTransfer = colorTransfer == MediaFormat.COLOR_TRANSFER_ST2084 ||
            colorTransfer == MediaFormat.COLOR_TRANSFER_HLG
        val is10BitProfile = when (mime?.lowercase(Locale.US)) {
            MediaFormat.MIMETYPE_VIDEO_HEVC ->
                profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                    profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)
            MediaFormat.MIMETYPE_VIDEO_AVC ->
                profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10
            MediaFormat.MIMETYPE_VIDEO_VP9 ->
                profile == MediaCodecInfo.CodecProfileLevel.VP9Profile2 ||
                    profile == MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR ||
                    profile == MediaCodecInfo.CodecProfileLevel.VP9Profile3 ||
                    profile == MediaCodecInfo.CodecProfileLevel.VP9Profile3HDR
            MediaFormat.MIMETYPE_VIDEO_AV1 ->
                profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10 ||
                    profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10 ||
                    profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10Plus
            else -> false
        }
        val is10Bit = (bitDepthHint != null && bitDepthHint >= 10) || is10BitProfile || isHdrTransfer
        val is422 = mime == MediaFormat.MIMETYPE_VIDEO_AVC &&
            profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh422
        val is444 = mime == MediaFormat.MIMETYPE_VIDEO_AVC &&
            profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh444

        return when {
            is444 -> "YUV 4:4:4 8-bit (yuv444p)"
            is422 -> "YUV 4:2:2 8-bit (yuv422p)"
            is10Bit -> "YUV 4:2:0 10-bit (yuv420p10le)"
            colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar ->
                "YUV 4:2:0 8-bit (NV12)"
            colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar ->
                "YUV 4:2:0 8-bit (yuv420p)"
            colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible ->
                "YUV 4:2:0 8-bit (yuv420p)"
            else -> "YUV 4:2:0 8-bit (yuv420p)"
        }
    }

    internal fun resolveColorSpace(
        colorStandard: Int?,
        colorTransfer: Int?,
        colorRange: Int?
    ): String {
        val standard = when (colorStandard) {
            MediaFormat.COLOR_STANDARD_BT709 -> "BT.709"
            MediaFormat.COLOR_STANDARD_BT2020 -> "BT.2020"
            MediaFormat.COLOR_STANDARD_BT601_NTSC -> "BT.601 (NTSC)"
            MediaFormat.COLOR_STANDARD_BT601_PAL -> "BT.601 (PAL)"
            else -> "BT.709"
        }
        val transfer = when (colorTransfer) {
            MediaFormat.COLOR_TRANSFER_ST2084 -> "HDR10 (PQ)"
            MediaFormat.COLOR_TRANSFER_HLG -> "HDR (HLG)"
            MediaFormat.COLOR_TRANSFER_LINEAR -> "Linear"
            MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> "SDR"
            else -> "SDR"
        }
        val range = when (colorRange) {
            MediaFormat.COLOR_RANGE_FULL -> "Full"
            MediaFormat.COLOR_RANGE_LIMITED -> "Limited"
            else -> null
        }
        return listOfNotNull(standard, transfer, range).joinToString(" • ")
    }

    internal fun resolveCodecProfileLabel(mime: String?, profile: Int?, level: Int?): String? {
        if (profile == null) return null
        val profileName = when (mime?.lowercase(Locale.US)) {
            MediaFormat.MIMETYPE_VIDEO_AVC -> when (profile) {
                MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline,
                MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedBaseline -> "Baseline"
                MediaCodecInfo.CodecProfileLevel.AVCProfileMain -> "Main"
                MediaCodecInfo.CodecProfileLevel.AVCProfileExtended -> "Extended"
                MediaCodecInfo.CodecProfileLevel.AVCProfileHigh,
                MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedHigh -> "High"
                MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10 -> "High 10"
                MediaCodecInfo.CodecProfileLevel.AVCProfileHigh422 -> "High 4:2:2"
                MediaCodecInfo.CodecProfileLevel.AVCProfileHigh444 -> "High 4:4:4"
                else -> "Profile $profile"
            }
            MediaFormat.MIMETYPE_VIDEO_HEVC -> when (profile) {
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain -> "Main"
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 -> "Main 10"
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 -> "Main 10 HDR10"
                else -> "Profile $profile"
            }
            MediaFormat.MIMETYPE_VIDEO_VP9 -> when (profile) {
                MediaCodecInfo.CodecProfileLevel.VP9Profile0 -> "Profile 0 (8-bit)"
                MediaCodecInfo.CodecProfileLevel.VP9Profile1 -> "Profile 1"
                MediaCodecInfo.CodecProfileLevel.VP9Profile2,
                MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR -> "Profile 2 (10-bit)"
                else -> "Profile $profile"
            }
            else -> "Profile $profile"
        }
        val levelName = if (mime == MediaFormat.MIMETYPE_VIDEO_AVC && level != null) {
            avcLevelLabel(level)
        } else null
        return if (levelName != null) "$profileName @ $levelName" else profileName
    }

    private fun avcLevelLabel(level: Int): String? = when (level) {
        MediaCodecInfo.CodecProfileLevel.AVCLevel3 -> "L3.0"
        MediaCodecInfo.CodecProfileLevel.AVCLevel31 -> "L3.1"
        MediaCodecInfo.CodecProfileLevel.AVCLevel32 -> "L3.2"
        MediaCodecInfo.CodecProfileLevel.AVCLevel4 -> "L4.0"
        MediaCodecInfo.CodecProfileLevel.AVCLevel41 -> "L4.1"
        MediaCodecInfo.CodecProfileLevel.AVCLevel42 -> "L4.2"
        MediaCodecInfo.CodecProfileLevel.AVCLevel5 -> "L5.0"
        MediaCodecInfo.CodecProfileLevel.AVCLevel51 -> "L5.1"
        MediaCodecInfo.CodecProfileLevel.AVCLevel52 -> "L5.2"
        MediaCodecInfo.CodecProfileLevel.AVCLevel6 -> "L6.0"
        MediaCodecInfo.CodecProfileLevel.AVCLevel61 -> "L6.1"
        MediaCodecInfo.CodecProfileLevel.AVCLevel62 -> "L6.2"
        else -> null
    }

    private fun friendlyVideoCodec(mime: String): String = when (mime.lowercase(Locale.US)) {
        MediaFormat.MIMETYPE_VIDEO_AVC -> "H.264 / AVC"
        MediaFormat.MIMETYPE_VIDEO_HEVC -> "H.265 / HEVC"
        MediaFormat.MIMETYPE_VIDEO_VP9 -> "VP9"
        MediaFormat.MIMETYPE_VIDEO_VP8 -> "VP8"
        MediaFormat.MIMETYPE_VIDEO_AV1 -> "AV1"
        MediaFormat.MIMETYPE_VIDEO_MPEG4 -> "MPEG-4"
        MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION -> "Dolby Vision"
        "" -> "Unknown"
        else -> mime.substringAfter('/').uppercase(Locale.US)
    }

    private fun friendlyAudioCodec(mime: String): String = when (mime.lowercase(Locale.US)) {
        MediaFormat.MIMETYPE_AUDIO_AAC -> "AAC-LC"
        MediaFormat.MIMETYPE_AUDIO_OPUS -> "Opus"
        MediaFormat.MIMETYPE_AUDIO_VORBIS -> "Vorbis"
        MediaFormat.MIMETYPE_AUDIO_MPEG -> "MP3"
        MediaFormat.MIMETYPE_AUDIO_FLAC -> "FLAC"
        MediaFormat.MIMETYPE_AUDIO_RAW -> "PCM"
        else -> mime.substringAfter('/').uppercase(Locale.US)
    }

    private fun resolveContainerDescription(mime: String, displayName: String): String {
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)
        return when {
            mime.contains("quicktime") || ext == "mov" -> "MOV (QuickTime)"
            mime.contains("matroska") || ext == "mkv" -> "MKV (Matroska)"
            mime.contains("webm") || ext == "webm" -> "WebM (Matroska)"
            mime.contains("mp4") || mime.contains("m4v") || ext == "mp4" || ext == "m4v" -> "MP4 (ISO BMFF)"
            ext.isNotBlank() -> ext.uppercase(Locale.US)
            else -> "MP4 (ISO BMFF)"
        }
    }

    /**
     * Generates a clean plain-text summary report for clipboard copying.
     */
    fun buildPlainTextReport(
        original: VideoTechnicalMetadata?,
        enhanced: VideoTechnicalMetadata?
    ): String = buildString {
        appendLine("4K Ultra Enhance — Technical Metadata Report")
        appendLine("============================================")
        fun appendBlock(title: String, m: VideoTechnicalMetadata) {
            appendLine()
            appendLine("[$title]")
            appendLine("File: ${m.displayName}")
            appendLine("Container: ${m.containerFormat} (${m.containerMimeType})")
            appendLine("Size: ${VideoMetadataExtractor.formatFileSize(m.fileSizeBytes)} | Duration: ${VideoMetadataExtractor.formatDuration(m.durationMs)}")
            appendLine("Video Codec: ${m.videoCodecName}${m.codecProfileLevel?.let { " ($it)" } ?: ""}")
            appendLine("Resolution: ${m.resolutionLabel} (${m.aspectRatioLabel})")
            appendLine("Frame Rate: ${formatFrameRate(m.frameRateFps)}")
            appendLine("Video Bitrate: ${formatBitrate(m.videoBitrateBps)} | Overall: ${formatBitrate(m.overallBitrateBps)}")
            appendLine("Pixel Format: ${m.pixelFormatLabel}")
            appendLine("Color Space: ${m.colorSpaceLabel}")
            if (m.hasAudio) {
                appendLine(
                    "Audio: ${m.audioCodecName ?: "Unknown"} • ${formatBitrate(m.audioBitrateBps ?: 0L)} • " +
                        "${formatSampleRate(m.audioSampleRateHz)} • ${m.audioChannelLayout ?: "Unknown"}"
                )
            } else {
                appendLine("Audio: None")
            }
        }
        original?.let { appendBlock("ORIGINAL VIDEO", it) }
        enhanced?.let { appendBlock("ENHANCED VIDEO", it) }
    }.trim()

    private fun MediaFormat.safeInt(key: String): Int? =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null

    private fun MediaFormat.safeLong(key: String): Long? =
        if (containsKey(key)) runCatching { getLong(key) }.getOrNull() else null

    private fun MediaFormat.safeFloatOrInt(key: String): Float? {
        if (!containsKey(key)) return null
        return runCatching { getFloat(key) }.getOrNull()
            ?: runCatching { getInteger(key).toFloat() }.getOrNull()
    }
}
