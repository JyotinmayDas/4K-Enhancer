package com.example.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import com.example.model.ContainerCompatibility
import com.example.model.ContainerRemuxResult
import com.example.model.SourceTrackCodecs
import com.example.model.TrimRange
import com.example.model.VideoContainerFormat
import com.example.model.VideoMetadataEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lossless packet-level container converter (remuxer) powered by Android MediaExtractor + MediaMuxer.
 * Copies compressed video and audio packets directly between MP4, MOV, and WebM without decoding
 * or re-encoding — completing in a fraction of a second with 0% generation loss.
 */
object ContainerRemuxer {

    private const val REMUX_CACHE_DIR = "enhanced_exports"
    private const val DEFAULT_BUFFER_SIZE = 2 * 1024 * 1024 // 2 MB initial packet buffer
    private const val MAX_BUFFER_SIZE = 16 * 1024 * 1024    // 16 MB safety cap for ultra-high-bitrate 4K I-frames

    /**
     * Inspects elementary video and audio stream codecs inside [uri] using MediaExtractor.
     */
    suspend fun inspectTrackCodecs(
        context: Context,
        uri: Uri
    ): Result<SourceTrackCodecs> = withContext(Dispatchers.IO) {
        runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                var videoMime: String? = null
                var audioMime: String? = null
                var rotation = 0

                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US) ?: continue
                    if (mime.startsWith("video/") && videoMime == null) {
                        videoMime = mime
                        if (format.containsKey(MediaFormat.KEY_ROTATION)) {
                            rotation = runCatching { format.getInteger(MediaFormat.KEY_ROTATION) }.getOrDefault(0)
                        }
                    } else if (mime.startsWith("audio/") && audioMime == null) {
                        audioMime = mime
                    }
                }

                SourceTrackCodecs(
                    videoMime = videoMime,
                    audioMime = audioMime,
                    videoCodecLabel = friendlyCodecName(videoMime),
                    audioCodecLabel = audioMime?.let { friendlyCodecName(it) },
                    rotationDegrees = ((rotation % 360) + 360) % 360
                )
            } finally {
                runCatching { extractor.release() }
            }
        }
    }

    /**
     * Evaluates whether the source video/audio elementary streams can be losslessly stream-copied
     * into [target] without re-encoding on Android API [sdkInt].
     */
    fun evaluateCompatibility(
        target: VideoContainerFormat,
        videoMime: String?,
        audioMime: String?,
        includeAudio: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): ContainerCompatibility {
        val vMime = videoMime?.lowercase(Locale.US)
        val aMime = audioMime?.lowercase(Locale.US)

        if (vMime == null) {
            return ContainerCompatibility(
                isCompatible = false,
                statusLabel = "No Video Track",
                reason = "Could not detect a video elementary stream in this file."
            )
        }

        val videoSupported = isVideoCodecSupported(target, vMime, sdkInt)
        if (!videoSupported) {
            val friendlyV = friendlyCodecName(vMime)
            val expected = when (target) {
                VideoContainerFormat.WEBM -> "VP8, VP9, or AV1"
                VideoContainerFormat.MOV -> "H.264, HEVC, or MPEG-4"
                VideoContainerFormat.MP4 -> if (sdkInt >= Build.VERSION_CODES.Q) {
                    "H.264, HEVC, VP9, AV1, or MPEG-4"
                } else {
                    "H.264, HEVC, or MPEG-4"
                }
            }
            return ContainerCompatibility(
                isCompatible = false,
                statusLabel = "Needs Re-Encode",
                reason = "${target.label} lossless remux requires $expected video (source is $friendlyV)."
            )
        }

        if (includeAudio && aMime != null && !isAudioCodecSupported(target, aMime, sdkInt)) {
            val friendlyA = friendlyCodecName(aMime)
            val expectedA = when (target) {
                VideoContainerFormat.WEBM -> "Opus or Vorbis"
                VideoContainerFormat.MOV -> "AAC or MP3"
                VideoContainerFormat.MP4 -> if (sdkInt >= Build.VERSION_CODES.Q) "AAC, Opus, or MP3" else "AAC or MP3"
            }
            return ContainerCompatibility(
                isCompatible = false,
                requiresAudioMute = true,
                statusLabel = "Mute Audio",
                reason = "${target.label} cannot losslessly hold $friendlyA audio (expects $expectedA). Turn off Include Audio to stream-copy video only."
            )
        }

        return ContainerCompatibility(
            isCompatible = true,
            requiresAudioMute = false,
            statusLabel = "Lossless Ready",
            reason = null
        )
    }

    /**
     * Performs zero-re-encode container remuxing into [targetFormat] (MP4, MOV, or WebM).
     */
    suspend fun remux(
        context: Context,
        sourceUri: Uri,
        targetFormat: VideoContainerFormat,
        includeAudio: Boolean,
        trimRange: TrimRange?,
        totalDurationMs: Long,
        metadataEdit: VideoMetadataEdit = VideoMetadataEdit(),
        powerProfile: com.example.model.ProcessingPowerProfile =
            com.example.model.EnhancementConfig().resolvePowerProfile(),
        onProgress: (percent: Int, stageLabel: String) -> Unit
    ): Result<ContainerRemuxResult> = ProcessingThrottleController.runBackgroundTask(powerProfile) {
        val startElapsedMs = SystemClock.elapsedRealtime()
        var outputFile: File? = null
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        runCatching {
            onProgress(3, "Inspecting elementary video & audio streams...")
            val ext = MediaExtractor()
            extractor = ext
            ext.setDataSource(context, sourceUri, null)

            var srcVideoTrack = -1
            var srcAudioTrack = -1
            var videoFormat: MediaFormat? = null
            var audioFormat: MediaFormat? = null
            var rotationDegrees = 0

            for (i in 0 until ext.trackCount) {
                val fmt = ext.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US) ?: continue
                if (mime.startsWith("video/") && srcVideoTrack < 0) {
                    srcVideoTrack = i
                    videoFormat = fmt
                    if (fmt.containsKey(MediaFormat.KEY_ROTATION)) {
                        rotationDegrees = runCatching { fmt.getInteger(MediaFormat.KEY_ROTATION) }.getOrDefault(0)
                    }
                } else if (mime.startsWith("audio/") && srcAudioTrack < 0) {
                    srcAudioTrack = i
                    audioFormat = fmt
                }
            }

            val videoMime = videoFormat?.getString(MediaFormat.KEY_MIME)
            val audioMime = audioFormat?.getString(MediaFormat.KEY_MIME)
            val compatibility = evaluateCompatibility(
                target = targetFormat,
                videoMime = videoMime,
                audioMime = audioMime,
                includeAudio = includeAudio
            )
            if (!compatibility.isCompatible) {
                throw IllegalStateException(
                    compatibility.reason ?: "Source codecs cannot be remuxed into ${targetFormat.label} without re-encoding."
                )
            }

            val outDir = File(context.cacheDir, REMUX_CACHE_DIR).apply { mkdirs() }
            // Keep cache tidy by pruning old temporary remux outputs older than 2 hours
            pruneOldRemuxFiles(outDir)

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            val destFile = File(outDir, "Remux_${targetFormat.label}_${stamp}.${targetFormat.extension}")
            outputFile = destFile

            val muxerFormat = when (targetFormat) {
                VideoContainerFormat.MP4, VideoContainerFormat.MOV -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                VideoContainerFormat.WEBM -> MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            }

            val m = MediaMuxer(destFile.absolutePath, muxerFormat)
            muxer = m

            val trackIndexMap = HashMap<Int, Int>()
            val copyAudio = includeAudio && srcAudioTrack >= 0 && audioFormat != null

            if (srcVideoTrack >= 0 && videoFormat != null) {
                if (rotationDegrees != 0 && targetFormat != VideoContainerFormat.WEBM) {
                    runCatching { m.setOrientationHint(((rotationDegrees % 360) + 360) % 360) }
                }
                val dstVideoTrack = m.addTrack(videoFormat)
                trackIndexMap[srcVideoTrack] = dstVideoTrack
                ext.selectTrack(srcVideoTrack)
            }

            if (copyAudio && audioFormat != null) {
                val dstAudioTrack = m.addTrack(audioFormat)
                trackIndexMap[srcAudioTrack] = dstAudioTrack
                ext.selectTrack(srcAudioTrack)
            }

            val isTrimmed = trimRange != null && trimRange.isTrimmed(totalDurationMs)
            val trimStartUs = if (isTrimmed && trimRange != null) {
                trimRange.effectiveStartMs(totalDurationMs) * 1000L
            } else {
                0L
            }
            val trimEndUs = if (isTrimmed && trimRange != null) {
                trimRange.effectiveEndMs(totalDurationMs) * 1000L
            } else {
                Long.MAX_VALUE
            }
            val expectedClipUs = if (isTrimmed && trimRange != null) {
                trimRange.effectiveDurationMs(totalDurationMs).coerceAtLeast(1L) * 1000L
            } else {
                totalDurationMs.coerceAtLeast(1L) * 1000L
            }

            if (isTrimmed && trimStartUs > 0L) {
                ext.seekTo(trimStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val maxHint = listOfNotNull(videoFormat, audioFormat).maxOfOrNull { fmt ->
                if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    runCatching { fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
                } else {
                    0
                }
            } ?: 0
            var bufferSize = maxOf(maxHint, DEFAULT_BUFFER_SIZE).coerceAtMost(MAX_BUFFER_SIZE)
            var buffer = ByteBuffer.allocateDirect(bufferSize)
            val bufferInfo = MediaCodec.BufferInfo()

            onProgress(10, "Stream-copying packets into .${targetFormat.extension} container...")
            m.start()
            muxerStarted = true

            var firstSamplePtsUs = Long.MIN_VALUE
            val lastTrackPtsUs = HashMap<Int, Long>()
            var lastReportedPct = 10
            var packetCount = 0

            while (true) {
                if (packetCount and 63 == 0) {
                    currentCoroutineContext().ensureActive()
                }
                if (powerProfile.powerSaveEnabled && packetCount > 0 && (packetCount and 255 == 0)) {
                    try {
                        Thread.sleep(2L)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                }

                val sampleTrack = ext.sampleTrackIndex
                if (sampleTrack < 0) break

                val sampleTimeUs = ext.sampleTime
                if (sampleTimeUs < 0L) break
                if (isTrimmed && sampleTimeUs > trimEndUs) {
                    // For interleaved tracks, advance past any remaining track packets only if both tracks passed end
                    if (sampleTrack == srcVideoTrack) {
                        break
                    } else {
                        ext.advance()
                        continue
                    }
                }

                val dstTrack = trackIndexMap[sampleTrack]
                if (dstTrack == null) {
                    ext.advance()
                    continue
                }

                buffer.clear()
                var sampleSize = try {
                    ext.readSampleData(buffer, 0)
                } catch (_: IllegalArgumentException) {
                    // Grow buffer dynamically if a single 4K I-frame exceeds current buffer capacity
                    if (bufferSize < MAX_BUFFER_SIZE) {
                        bufferSize = (bufferSize * 2).coerceAtMost(MAX_BUFFER_SIZE)
                        buffer = ByteBuffer.allocateDirect(bufferSize)
                        ext.readSampleData(buffer, 0)
                    } else {
                        throw IllegalStateException("Video packet exceeded maximum remux buffer size.")
                    }
                }

                if (sampleSize < 0) break

                if (firstSamplePtsUs == Long.MIN_VALUE) {
                    firstSamplePtsUs = sampleTimeUs
                }

                val rebasedPtsUs = if (isTrimmed) {
                    (sampleTimeUs - firstSamplePtsUs).coerceAtLeast(0L)
                } else {
                    sampleTimeUs.coerceAtLeast(0L)
                }

                // Guard against strictly non-monotonic audio/video packets in some containers
                val prevPts = lastTrackPtsUs[dstTrack]
                val safePtsUs = if (prevPts != null && rebasedPtsUs < prevPts) {
                    if (targetFormat == VideoContainerFormat.WEBM) {
                        // WebM strictly requires monotonically non-decreasing cluster timestamps
                        prevPts
                    } else {
                        rebasedPtsUs
                    }
                } else {
                    rebasedPtsUs
                }
                lastTrackPtsUs[dstTrack] = maxOf(prevPts ?: 0L, safePtsUs)

                bufferInfo.offset = 0
                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = safePtsUs
                bufferInfo.flags = mapExtractorFlagsToCodecFlags(ext.sampleFlags)

                m.writeSampleData(dstTrack, buffer, bufferInfo)
                packetCount++

                val progressUs = (sampleTimeUs - (if (isTrimmed) firstSamplePtsUs else 0L)).coerceAtLeast(0L)
                val pct = (10 + ((progressUs.toDouble() / expectedClipUs.toDouble()) * 84.0).toInt())
                    .coerceIn(10, 94)
                if (pct > lastReportedPct) {
                    lastReportedPct = pct
                    onProgress(pct, "Stream-copying packets into .${targetFormat.extension} container...")
                }

                if (!ext.advance()) break
            }

            if (packetCount == 0) {
                throw IllegalStateException("No media packets could be copied from this file.")
            }

            onProgress(96, "Finalizing ${targetFormat.label} container headers...")
            m.stop()
            muxerStarted = false
            m.release()
            muxer = null

            ext.release()
            extractor = null

            if (targetFormat == VideoContainerFormat.MOV) {
                patchQuickTimeFtypBox(destFile)
            }

            if ((targetFormat == VideoContainerFormat.MP4 || targetFormat == VideoContainerFormat.MOV) &&
                metadataEdit.hasAnyMetadata
            ) {
                Mp4MetadataWriter.writeMetadata(destFile, metadataEdit)
            }

            if (!destFile.exists() || destFile.length() <= 0L) {
                throw IllegalStateException("Container conversion produced an empty output file.")
            }

            val processingTimeMs = (SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(1L)
            val (_, _, actualDurationMs) = runCatching {
                VideoMetadataExtractor.inspectOutputFile(destFile)
            }.getOrDefault(Triple(0, 0, 0L))

            val finalDurationMs = if (actualDurationMs > 0L) {
                actualDurationMs
            } else {
                expectedClipUs / 1000L
            }

            onProgress(100, "Lossless ${targetFormat.label} container ready")
            ContainerRemuxResult(
                outputFile = destFile,
                targetFormat = targetFormat,
                outputSizeBytes = destFile.length(),
                durationMs = finalDurationMs,
                processingTimeMs = processingTimeMs,
                videoCodecLabel = friendlyCodecName(videoMime),
                audioCodecLabel = if (copyAudio) friendlyCodecName(audioMime) else null
            )
        }.onFailure {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            runCatching { extractor?.release() }
            runCatching { outputFile?.delete() }
        }
    }

    /**
     * Patches the leading ISO BMFF 'ftyp' box major brand in-place to Apple QuickTime ('qt  ')
     * without shifting file offsets, turning an ISO muxed file into a spec-compliant QuickTime .mov.
     */
    internal fun patchQuickTimeFtypBox(file: File): Boolean {
        if (!file.exists() || file.length() < 16L) return false
        return runCatching {
            RandomAccessFile(file, "rw").use { raf ->
                val header = ByteArray(16)
                raf.seek(0L)
                if (raf.read(header) < 16) return@use false

                val boxSize = ByteBuffer.wrap(header, 0, 4).int
                val boxType = String(header, 4, 4, StandardCharsets.US_ASCII)
                if (boxType != "ftyp" || boxSize < 16 || boxSize.toLong() > raf.length()) {
                    return@use false
                }

                // Overwrite major_brand (bytes 8..11) with 'qt  ' and minor_version (bytes 12..15) with QuickTime 0x00000200
                raf.seek(8L)
                raf.write("qt  ".toByteArray(StandardCharsets.US_ASCII))
                raf.write(byteArrayOf(0x00, 0x00, 0x02, 0x00))

                // If compatible_brands list has room (boxSize >= 20), ensure first compatible brand is 'qt  '
                if (boxSize >= 20) {
                    raf.seek(16L)
                    raf.write("qt  ".toByteArray(StandardCharsets.US_ASCII))
                }
                true
            }
        }.getOrDefault(false)
    }

    private fun isVideoCodecSupported(
        target: VideoContainerFormat,
        videoMime: String,
        sdkInt: Int
    ): Boolean {
        return when (target) {
            VideoContainerFormat.MP4 -> when (videoMime) {
                MediaFormat.MIMETYPE_VIDEO_AVC,
                MediaFormat.MIMETYPE_VIDEO_HEVC,
                MediaFormat.MIMETYPE_VIDEO_MPEG4,
                MediaFormat.MIMETYPE_VIDEO_H263 -> true
                MediaFormat.MIMETYPE_VIDEO_VP9,
                "video/av01" -> sdkInt >= Build.VERSION_CODES.Q
                else -> false
            }
            VideoContainerFormat.MOV -> when (videoMime) {
                MediaFormat.MIMETYPE_VIDEO_AVC,
                MediaFormat.MIMETYPE_VIDEO_HEVC,
                MediaFormat.MIMETYPE_VIDEO_MPEG4 -> true
                else -> false
            }
            VideoContainerFormat.WEBM -> when (videoMime) {
                MediaFormat.MIMETYPE_VIDEO_VP8,
                MediaFormat.MIMETYPE_VIDEO_VP9 -> true
                "video/av01" -> sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                else -> false
            }
        }
    }

    private fun isAudioCodecSupported(
        target: VideoContainerFormat,
        audioMime: String,
        sdkInt: Int
    ): Boolean {
        return when (target) {
            VideoContainerFormat.MP4 -> when (audioMime) {
                MediaFormat.MIMETYPE_AUDIO_AAC,
                MediaFormat.MIMETYPE_AUDIO_AMR_NB,
                MediaFormat.MIMETYPE_AUDIO_AMR_WB,
                MediaFormat.MIMETYPE_AUDIO_MPEG -> true
                MediaFormat.MIMETYPE_AUDIO_OPUS -> sdkInt >= Build.VERSION_CODES.Q
                else -> false
            }
            VideoContainerFormat.MOV -> when (audioMime) {
                MediaFormat.MIMETYPE_AUDIO_AAC,
                MediaFormat.MIMETYPE_AUDIO_MPEG,
                MediaFormat.MIMETYPE_AUDIO_RAW -> true
                else -> false
            }
            VideoContainerFormat.WEBM -> when (audioMime) {
                MediaFormat.MIMETYPE_AUDIO_VORBIS,
                MediaFormat.MIMETYPE_AUDIO_OPUS -> true
                else -> false
            }
        }
    }

    private fun mapExtractorFlagsToCodecFlags(extractorFlags: Int): Int {
        var codecFlags = 0
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
        }
        return codecFlags
    }

    fun friendlyCodecName(mime: String?): String {
        return when (mime?.lowercase(Locale.US)) {
            MediaFormat.MIMETYPE_VIDEO_AVC -> "H.264 (AVC)"
            MediaFormat.MIMETYPE_VIDEO_HEVC -> "H.265 (HEVC)"
            MediaFormat.MIMETYPE_VIDEO_VP9 -> "VP9"
            MediaFormat.MIMETYPE_VIDEO_VP8 -> "VP8"
            "video/av01" -> "AV1"
            MediaFormat.MIMETYPE_VIDEO_MPEG4 -> "MPEG-4"
            MediaFormat.MIMETYPE_VIDEO_H263 -> "H.263"
            MediaFormat.MIMETYPE_AUDIO_AAC -> "AAC"
            MediaFormat.MIMETYPE_AUDIO_OPUS -> "Opus"
            MediaFormat.MIMETYPE_AUDIO_VORBIS -> "Vorbis"
            MediaFormat.MIMETYPE_AUDIO_MPEG -> "MP3"
            MediaFormat.MIMETYPE_AUDIO_AMR_NB, MediaFormat.MIMETYPE_AUDIO_AMR_WB -> "AMR"
            MediaFormat.MIMETYPE_AUDIO_RAW -> "PCM"
            null -> "Unknown"
            else -> mime.substringAfter('/').uppercase(Locale.US)
        }
    }

    private fun pruneOldRemuxFiles(dir: File) {
        val cutoffMs = System.currentTimeMillis() - (2L * 60L * 60L * 1000L)
        dir.listFiles()?.forEach { file ->
            if (file.name.startsWith("Remux_") && file.lastModified() < cutoffMs) {
                runCatching { file.delete() }
            }
        }
    }
}
