package com.example.engine

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.example.model.ExportAudioCodec
import com.example.model.VideoMetadataEdit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin spec-compliant Matroska (.mkv) EBML muxer supporting H.264 (V_MPEG4/ISO/AVC)
 * paired with either AAC (A_AAC) or uncompressed 16-bit Little-Endian PCM (A_PCM/INT/LIT),
 * complete with SeekHead, Cues keyframe seek index, display dimensions, and Matroska Tags.
 */
object MatroskaMkvMuxer {

    private const val TIMESTAMP_SCALE_NS = 1_000_000L // 1 ms per tick
    private const val MAX_CLUSTER_DURATION_MS = 2_000L
    private const val PACKET_BUFFER_BYTES = 4 * 1024 * 1024

    // EBML & Matroska Element IDs
    private const val ID_EBML = 0x1A45DFA3
    private const val ID_EBML_VERSION = 0x4286
    private const val ID_EBML_READ_VERSION = 0x42F7
    private const val ID_EBML_MAX_ID_LENGTH = 0x42F2
    private const val ID_EBML_MAX_SIZE_LENGTH = 0x42F3
    private const val ID_DOC_TYPE = 0x4282
    private const val ID_DOC_TYPE_VERSION = 0x4287
    private const val ID_DOC_TYPE_READ_VERSION = 0x4285

    private const val ID_SEGMENT = 0x18538067
    private const val ID_SEEK_HEAD = 0x114D9B74
    private const val ID_SEEK = 0x4DBB
    private const val ID_SEEK_ID = 0x53AB
    private const val ID_SEEK_POSITION = 0x53AC

    private const val ID_INFO = 0x1549A966
    private const val ID_TIMESTAMP_SCALE = 0x2AD7B1
    private const val ID_MUXING_APP = 0x4D80
    private const val ID_WRITING_APP = 0x5741
    private const val ID_DURATION = 0x4489

    private const val ID_TRACKS = 0x1654AE6B
    private const val ID_TRACK_ENTRY = 0xAE
    private const val ID_TRACK_NUMBER = 0xD7
    private const val ID_TRACK_UID = 0x73C5
    private const val ID_TRACK_TYPE = 0x83
    private const val ID_FLAG_LACING = 0x9C
    private const val ID_CODEC_ID = 0x86
    private const val ID_CODEC_PRIVATE = 0x63A2
    private const val ID_VIDEO = 0xE0
    private const val ID_PIXEL_WIDTH = 0xB0
    private const val ID_PIXEL_HEIGHT = 0xBA
    private const val ID_DISPLAY_WIDTH = 0x54B0
    private const val ID_DISPLAY_HEIGHT = 0x54BA
    private const val ID_AUDIO = 0xE1
    private const val ID_SAMPLING_FREQUENCY = 0xB5
    private const val ID_CHANNELS = 0x9F
    private const val ID_BIT_DEPTH = 0x6264

    private const val ID_CLUSTER = 0x1F43B675
    private const val ID_CLUSTER_TIMESTAMP = 0xE7
    private const val ID_SIMPLE_BLOCK = 0xA3

    private const val ID_CUES = 0x1C53BB6B
    private const val ID_CUE_POINT = 0xBB
    private const val ID_CUE_TIME = 0xB3
    private const val ID_CUE_TRACK_POSITIONS = 0xB7
    private const val ID_CUE_TRACK = 0xF7
    private const val ID_CUE_CLUSTER_POSITION = 0xF1

    private const val ID_TAGS = 0x1254C367
    private const val ID_TAG = 0x7373
    private const val ID_SIMPLE_TAG = 0x67C8
    private const val ID_TAG_NAME = 0x45A3
    private const val ID_TAG_STRING = 0x4487

    private data class CueEntry(
        val timeMs: Long,
        val clusterRelOffset: Long
    )

    private data class PcmSourceInfo(
        val pcmFile: File,
        val sampleRateHz: Int,
        val channelCount: Int
    )

    suspend fun remuxMp4ToMkv(
        sourceMp4File: File,
        outputMkvFile: File,
        targetAudioCodec: ExportAudioCodec,
        preserveAudio: Boolean,
        pcmCaptureFile: File?,
        pcmSampleRateHz: Int,
        pcmChannelCount: Int,
        metadataEdit: VideoMetadataEdit = VideoMetadataEdit(),
        onProgress: (Int) -> Unit = {}
    ): Result<File> = runCatching {
        if (!sourceMp4File.exists() || sourceMp4File.length() <= 0L) {
            throw IllegalStateException("Intermediate video file is missing for MKV muxing.")
        }

        val extractor = MediaExtractor()
        var decodedFallbackPcm: File? = null
        try {
            extractor.setDataSource(sourceMp4File.absolutePath)
            var videoTrackIdx = -1
            var audioTrackIdx = -1
            var videoFormat: MediaFormat? = null
            var audioFormat: MediaFormat? = null

            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME)?.lowercase(java.util.Locale.US) ?: continue
                if (mime.startsWith("video/") && videoTrackIdx == -1) {
                    videoTrackIdx = i
                    videoFormat = fmt
                } else if (mime.startsWith("audio/") && audioTrackIdx == -1) {
                    audioTrackIdx = i
                    audioFormat = fmt
                }
            }

            if (videoTrackIdx == -1 || videoFormat == null) {
                throw IllegalStateException("No video stream found for MKV packaging.")
            }

            val codedW = videoFormat.safeInt(MediaFormat.KEY_WIDTH)?.coerceAtLeast(2) ?: 1920
            val codedH = videoFormat.safeInt(MediaFormat.KEY_HEIGHT)?.coerceAtLeast(2) ?: 1080
            val rotation = ((videoFormat.safeInt(MediaFormat.KEY_ROTATION) ?: 0) % 360 + 360) % 360
            val displayW = if (rotation == 90 || rotation == 270) codedH else codedW
            val displayH = if (rotation == 90 || rotation == 270) codedW else codedH
            val durationUs = videoFormat.safeLong(MediaFormat.KEY_DURATION) ?: 0L

            val csd0 = videoFormat.getByteBuffer("csd-0")?.toByteArray()
            val csd1 = videoFormat.getByteBuffer("csd-1")?.toByteArray()
            val avcConfig = buildAvcDecoderConfigRecord(csd0, csd1)
                ?: throw IllegalStateException("Could not extract H.264 decoder configuration (avcC) for MKV.")

            val includeAudio = preserveAudio && (audioFormat != null || (pcmCaptureFile?.exists() == true && pcmCaptureFile.length() > 0L))

            var activePcmInfo: PcmSourceInfo? = null
            var aacSampleRate = audioFormat?.safeInt(MediaFormat.KEY_SAMPLE_RATE) ?: 48_000
            var aacChannels = audioFormat?.safeInt(MediaFormat.KEY_CHANNEL_COUNT) ?: 2
            var aacConfigBytes: ByteArray? = audioFormat?.getByteBuffer("csd-0")?.toByteArray()

            if (includeAudio && targetAudioCodec == ExportAudioCodec.PCM) {
                if (pcmCaptureFile != null && pcmCaptureFile.exists() && pcmCaptureFile.length() > 0L) {
                    activePcmInfo = PcmSourceInfo(
                        pcmFile = pcmCaptureFile,
                        sampleRateHz = pcmSampleRateHz.coerceAtLeast(8_000),
                        channelCount = pcmChannelCount.coerceIn(1, 8)
                    )
                } else if (audioTrackIdx >= 0 && audioFormat != null) {
                    // Fallback: decode AAC elementary track in intermediate MP4 into uncompressed 16-bit LE PCM
                    val tmpPcm = File(outputMkvFile.parentFile, "${outputMkvFile.nameWithoutExtension}_fallback.pcm")
                    decodedFallbackPcm = tmpPcm
                    val (sr, ch) = decodeAudioTrackToPcm16(
                        mp4File = sourceMp4File,
                        audioTrackIdx = audioTrackIdx,
                        audioFormat = audioFormat,
                        outputPcmFile = tmpPcm
                    )
                    if (tmpPcm.exists() && tmpPcm.length() > 0L) {
                        activePcmInfo = PcmSourceInfo(tmpPcm, sr, ch)
                    }
                }
            }

            if (outputMkvFile.exists()) outputMkvFile.delete()
            outputMkvFile.parentFile?.mkdirs()

            val videoExtractor = MediaExtractor()
            val audioExtractor = if (includeAudio && targetAudioCodec == ExportAudioCodec.AAC && audioTrackIdx >= 0) {
                MediaExtractor()
            } else null

            try {
                videoExtractor.setDataSource(sourceMp4File.absolutePath)
                videoExtractor.selectTrack(videoTrackIdx)
                audioExtractor?.setDataSource(sourceMp4File.absolutePath)
                if (audioTrackIdx >= 0) {
                    audioExtractor?.selectTrack(audioTrackIdx)
                }

                val cues = mutableListOf<CueEntry>()
                var maxTimestampMs = (durationUs / 1000L).coerceAtLeast(0L)

                var segmentHeaderPos = 0L
                var segmentDataStart = 0L
                var infoStartInFile = 0L
                var durationFloatOffsetInFile = 0L
                var tracksStartInFile = 0L
                var seekHeadStartInFile = 0L
                var cuesStartInFile = 0L

                val outStream = BufferedOutputStream(FileOutputStream(outputMkvFile), 128 * 1024)
                var writtenBytes = 0L

                fun writeBytes(bytes: ByteArray) {
                    outStream.write(bytes)
                    writtenBytes += bytes.size
                }

                // 1. Write EBML Header
                writeBytes(buildEbmlHeader())

                // 2. Write Segment ID + 8-byte VINT size placeholder
                segmentHeaderPos = writtenBytes
                writeBytes(idBytes(ID_SEGMENT))
                writeBytes(UNKNOWN_OR_PLACEHOLDER_8BYTE_SIZE)
                segmentDataStart = writtenBytes

                // 3. Reserve fixed-width SeekHead (points to Info, Tracks, Cues relative to segmentDataStart)
                seekHeadStartInFile = writtenBytes
                val placeholderSeekHead = buildSeekHead(0L, 0L, 0L)
                writeBytes(placeholderSeekHead)

                // 4. Write Segment Info with 8-byte float Duration placeholder
                infoStartInFile = writtenBytes
                val (infoBytes, durRelativeOffset) = buildInfoElement(maxTimestampMs.toDouble())
                durationFloatOffsetInFile = infoStartInFile + durRelativeOffset
                writeBytes(infoBytes)

                // 5. Write Tracks
                tracksStartInFile = writtenBytes
                val tracksBytes = buildTracksElement(
                    codedW = codedW,
                    codedH = codedH,
                    displayW = displayW,
                    displayH = displayH,
                    avcCodecPrivate = avcConfig,
                    includeAudio = includeAudio && (
                        (targetAudioCodec == ExportAudioCodec.PCM && activePcmInfo != null) ||
                            (targetAudioCodec == ExportAudioCodec.AAC && audioExtractor != null && aacConfigBytes != null)
                        ),
                    audioCodec = targetAudioCodec,
                    audioSampleRate = activePcmInfo?.sampleRateHz ?: aacSampleRate,
                    audioChannels = activePcmInfo?.channelCount ?: aacChannels,
                    aacCodecPrivate = aacConfigBytes
                )
                writeBytes(tracksBytes)

                // 6. Write Clusters chronologically interleaved
                val packetBuf = ByteBuffer.allocateDirect(PACKET_BUFFER_BYTES)
                val pcmStream = activePcmInfo?.let { BufferedInputStream(FileInputStream(it.pcmFile), 64 * 1024) }
                val pcmFrameBytes = if (activePcmInfo != null) activePcmInfo.channelCount * 2 else 4
                val pcmFramesPerChunk = if (activePcmInfo != null) (activePcmInfo.sampleRateHz / 50).coerceAtLeast(1) else 960
                val pcmChunkSize = pcmFramesPerChunk * pcmFrameBytes
                val pcmReadBuffer = ByteArray(pcmChunkSize)
                var pcmTotalFramesEmitted = 0L
                var pcmEnded = (activePcmInfo == null)

                val clusterBuf = ByteArrayOutputStream(256 * 1024)
                var clusterOpen = false
                var clusterTimestampMs = 0L

                fun flushCluster() {
                    if (!clusterOpen) return
                    val clusterPayload = clusterBuf.toByteArray()
                    if (clusterPayload.isNotEmpty()) {
                        val clusterRelPos = writtenBytes - segmentDataStart
                        cues.add(CueEntry(timeMs = clusterTimestampMs, clusterRelOffset = clusterRelPos))
                        writeBytes(idBytes(ID_CLUSTER))
                        writeBytes(encodeVintSize(clusterPayload.size.toLong()))
                        writeBytes(clusterPayload)
                    }
                    clusterBuf.reset()
                    clusterOpen = false
                }

                fun ensureClusterFor(timeMs: Long, isVideoKeyframe: Boolean) {
                    val delta = timeMs - clusterTimestampMs
                    if (!clusterOpen ||
                        (isVideoKeyframe && delta >= 500L) ||
                        delta >= MAX_CLUSTER_DURATION_MS ||
                        delta < 0L
                    ) {
                        flushCluster()
                        clusterTimestampMs = timeMs.coerceAtLeast(0L)
                        clusterBuf.write(encodeUintElement(ID_CLUSTER_TIMESTAMP, clusterTimestampMs))
                        clusterOpen = true
                    }
                }

                fun appendSimpleBlock(trackNumber: Int, sampleTimeMs: Long, isKeyframe: Boolean, data: ByteArray) {
                    val relMs = (sampleTimeMs - clusterTimestampMs).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    val blockPayloadSize = 1 + 2 + 1 + data.size
                    clusterBuf.write(idBytes(ID_SIMPLE_BLOCK))
                    clusterBuf.write(encodeVintSize(blockPayloadSize.toLong()))
                    clusterBuf.write(0x80 or (trackNumber and 0x7F))
                    clusterBuf.write((relMs shr 8) and 0xFF)
                    clusterBuf.write(relMs and 0xFF)
                    clusterBuf.write(if (isKeyframe) 0x80 else 0x00)
                    clusterBuf.write(data)
                }

                try {
                    var videoDone = false
                    var audioDone = when {
                        !includeAudio -> true
                        targetAudioCodec == ExportAudioCodec.PCM -> pcmEnded
                        else -> (audioExtractor == null || audioExtractor.sampleTime < 0L)
                    }
                    var nextPcmTimeMs = 0L
                    var lastProgressPct = 0

                    while (!videoDone || !audioDone) {
                        currentCoroutineContext().ensureActive()

                        val nextVideoTimeMs = if (!videoDone) {
                            val t = videoExtractor.sampleTime
                            if (t < 0L) {
                                videoDone = true
                                Long.MAX_VALUE
                            } else {
                                (t / 1000L).coerceAtLeast(0L)
                            }
                        } else Long.MAX_VALUE

                        val nextAudioTimeMs = when {
                            audioDone -> Long.MAX_VALUE
                            targetAudioCodec == ExportAudioCodec.PCM -> nextPcmTimeMs
                            else -> {
                                val t = audioExtractor!!.sampleTime
                                if (t < 0L) {
                                    audioDone = true
                                    Long.MAX_VALUE
                                } else {
                                    (t / 1000L).coerceAtLeast(0L)
                                }
                            }
                        }

                        if (videoDone && audioDone) break

                        if (nextVideoTimeMs <= nextAudioTimeMs) {
                            packetBuf.clear()
                            val sampleSize = videoExtractor.readSampleData(packetBuf, 0)
                            if (sampleSize < 0) {
                                videoDone = true
                                continue
                            }
                            val rawSample = ByteArray(sampleSize)
                            packetBuf.position(0)
                            packetBuf.get(rawSample)

                            val avccSample = convertAnnexBToAvccLengthPrefixed(rawSample)
                            val isKey = (videoExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                            ensureClusterFor(nextVideoTimeMs, isVideoKeyframe = isKey)
                            appendSimpleBlock(
                                trackNumber = 1,
                                sampleTimeMs = nextVideoTimeMs,
                                isKeyframe = isKey,
                                data = avccSample
                            )
                            if (nextVideoTimeMs > maxTimestampMs) {
                                maxTimestampMs = nextVideoTimeMs
                            }
                            if (durationUs > 0L) {
                                val pct = (((nextVideoTimeMs * 1000.0) / durationUs.toDouble()) * 100.0)
                                    .toInt()
                                    .coerceIn(0, 99)
                                if (pct != lastProgressPct) {
                                    lastProgressPct = pct
                                    onProgress(pct)
                                }
                            }
                            if (!videoExtractor.advance()) {
                                videoDone = true
                            }
                        } else if (targetAudioCodec == ExportAudioCodec.PCM && activePcmInfo != null && pcmStream != null) {
                            val bytesRead = readFullyUpTo(pcmStream, pcmReadBuffer)
                            if (bytesRead <= 0) {
                                pcmEnded = true
                                audioDone = true
                                continue
                            }
                            // Trim trailing incomplete frame if any
                            val alignedBytes = (bytesRead / pcmFrameBytes) * pcmFrameBytes
                            if (alignedBytes > 0) {
                                val payload = if (alignedBytes == pcmReadBuffer.size) pcmReadBuffer else pcmReadBuffer.copyOf(alignedBytes)
                                ensureClusterFor(nextPcmTimeMs, isVideoKeyframe = false)
                                appendSimpleBlock(
                                    trackNumber = 2,
                                    sampleTimeMs = nextPcmTimeMs,
                                    isKeyframe = true,
                                    data = payload
                                )
                                if (nextPcmTimeMs > maxTimestampMs) {
                                    maxTimestampMs = nextPcmTimeMs
                                }
                                pcmTotalFramesEmitted += (alignedBytes / pcmFrameBytes)
                                nextPcmTimeMs = (pcmTotalFramesEmitted * 1000L) / activePcmInfo.sampleRateHz
                            } else {
                                audioDone = true
                            }
                        } else if (audioExtractor != null) {
                            packetBuf.clear()
                            val sampleSize = audioExtractor.readSampleData(packetBuf, 0)
                            if (sampleSize < 0) {
                                audioDone = true
                                continue
                            }
                            val audioSample = ByteArray(sampleSize)
                            packetBuf.position(0)
                            packetBuf.get(audioSample)

                            ensureClusterFor(nextAudioTimeMs, isVideoKeyframe = false)
                            appendSimpleBlock(
                                trackNumber = 2,
                                sampleTimeMs = nextAudioTimeMs,
                                isKeyframe = true,
                                data = audioSample
                            )
                            if (nextAudioTimeMs > maxTimestampMs) {
                                maxTimestampMs = nextAudioTimeMs
                            }
                            if (!audioExtractor.advance()) {
                                audioDone = true
                            }
                        }
                    }

                    flushCluster()
                } finally {
                    runCatching { pcmStream?.close() }
                }

                // 7. Write Cues seek table
                cuesStartInFile = writtenBytes
                if (cues.isNotEmpty()) {
                    writeBytes(buildCuesElement(cues))
                }

                // 8. Write optional Matroska Tags
                if (metadataEdit.hasAnyMetadata) {
                    buildTagsElement(metadataEdit)?.let { writeBytes(it) }
                }

                outStream.flush()
                outStream.close()

                // 9. Backpatch Segment size, SeekHead offsets, and Duration float
                val totalFileBytes = outputMkvFile.length()
                val segmentPayloadSize = (totalFileBytes - segmentDataStart).coerceAtLeast(0L)
                val infoRel = (infoStartInFile - segmentDataStart).coerceAtLeast(0L)
                val tracksRel = (tracksStartInFile - segmentDataStart).coerceAtLeast(0L)
                val cuesRel = if (cues.isNotEmpty()) (cuesStartInFile - segmentDataStart).coerceAtLeast(0L) else 0L

                RandomAccessFile(outputMkvFile, "rw").use { raf ->
                    // Segment size at segmentHeaderPos + 4
                    raf.seek(segmentHeaderPos + 4L)
                    raf.write(encodeFixed8ByteVint(segmentPayloadSize))

                    // SeekHead with fixed 8-byte SeekPosition entries
                    val finalSeekHead = buildSeekHead(infoRel, tracksRel, cuesRel)
                    if (finalSeekHead.size == placeholderSeekHead.size) {
                        raf.seek(seekHeadStartInFile)
                        raf.write(finalSeekHead)
                    }

                    // Duration float64
                    raf.seek(durationFloatOffsetInFile)
                    raf.write(doubleToBytes(maxTimestampMs.toDouble().coerceAtLeast(1.0)))
                }

                onProgress(100)
                outputMkvFile
            } finally {
                runCatching { videoExtractor.release() }
                runCatching { audioExtractor?.release() }
            }
        } finally {
            runCatching { extractor.release() }
            runCatching { decodedFallbackPcm?.delete() }
        }
    }

    private fun decodeAudioTrackToPcm16(
        mp4File: File,
        audioTrackIdx: Int,
        audioFormat: MediaFormat,
        outputPcmFile: File
    ): Pair<Int, Int> {
        val mime = audioFormat.getString(MediaFormat.KEY_MIME)
            ?: throw IllegalStateException("Audio track MIME missing.")
        val extractor = MediaExtractor()
        val codec = MediaCodec.createDecoderByType(mime)
        var outSampleRate = audioFormat.safeInt(MediaFormat.KEY_SAMPLE_RATE) ?: 48_000
        var outChannels = audioFormat.safeInt(MediaFormat.KEY_CHANNEL_COUNT) ?: 2

        outputPcmFile.parentFile?.mkdirs()
        BufferedOutputStream(FileOutputStream(outputPcmFile), 64 * 1024).use { pcmOut ->
            try {
                extractor.setDataSource(mp4File.absolutePath)
                extractor.selectTrack(audioTrackIdx)
                codec.configure(audioFormat, null, null, 0)
                codec.start()

                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false

                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val fmt = codec.outputFormat
                            outSampleRate = fmt.safeInt(MediaFormat.KEY_SAMPLE_RATE) ?: outSampleRate
                            outChannels = fmt.safeInt(MediaFormat.KEY_CHANNEL_COUNT) ?: outChannels
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val chunk = ByteArray(info.size)
                                outBuf.get(chunk)
                                pcmOut.write(chunk)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
                pcmOut.flush()
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
                runCatching { extractor.release() }
            }
        }
        return outSampleRate to outChannels
    }

    /**
     * Parses Annex-B or raw SPS/PPS CSD buffers into a standard ISO 14496-15 AVCDecoderConfigurationRecord (`avcC`).
     */
    internal fun buildAvcDecoderConfigRecord(csd0: ByteArray?, csd1: ByteArray?): ByteArray? {
        if (csd0 != null && csd0.size >= 7 && csd0[0].toInt() == 1 && !startsWithAnnexBStartCode(csd0, 0)) {
            // Already an avcC box
            return csd0
        }

        val nalUnits = mutableListOf<ByteArray>()
        if (csd0 != null) nalUnits.addAll(splitAnnexBNalUnits(csd0))
        if (csd1 != null) nalUnits.addAll(splitAnnexBNalUnits(csd1))
        if (nalUnits.isEmpty()) return null

        val spsList = nalUnits.filter { (it[0].toInt() and 0x1F) == 7 }
        val ppsList = nalUnits.filter { (it[0].toInt() and 0x1F) == 8 }
        val primarySps = spsList.firstOrNull() ?: return null
        if (primarySps.size < 4) return null

        return ByteArrayOutputStream().apply {
            write(1) // configurationVersion
            write(primarySps[1].toInt() and 0xFF) // AVCProfileIndication
            write(primarySps[2].toInt() and 0xFF) // profile_compatibility
            write(primarySps[3].toInt() and 0xFF) // AVCLevelIndication
            write(0xFF) // 6 bits reserved (111111) + lengthSizeMinusOne (3 => 4 bytes)
            write(0xE0 or (spsList.size and 0x1F))
            for (sps in spsList.take(31)) {
                write((sps.size shr 8) and 0xFF)
                write(sps.size and 0xFF)
                write(sps)
            }
            write(ppsList.size and 0xFF)
            for (pps in ppsList.take(255)) {
                write((pps.size shr 8) and 0xFF)
                write(pps.size and 0xFF)
                write(pps)
            }
        }.toByteArray()
    }

    /**
     * Converts Annex-B NAL unit stream (`00 00 00 01` / `00 00 01`) to 4-byte length-prefixed AVCC packets.
     */
    internal fun convertAnnexBToAvccLengthPrefixed(sample: ByteArray): ByteArray {
        if (sample.size < 4) return sample
        if (!startsWithAnnexBStartCode(sample, 0)) {
            return sample
        }
        val nalus = splitAnnexBNalUnits(sample)
        if (nalus.isEmpty()) return sample
        val totalSize = nalus.sumOf { 4 + it.size }
        val out = ByteArray(totalSize)
        var pos = 0
        for (nalu in nalus) {
            val len = nalu.size
            out[pos++] = ((len shr 24) and 0xFF).toByte()
            out[pos++] = ((len shr 16) and 0xFF).toByte()
            out[pos++] = ((len shr 8) and 0xFF).toByte()
            out[pos++] = (len and 0xFF).toByte()
            System.arraycopy(nalu, 0, out, pos, len)
            pos += len
        }
        return out
    }

    private fun startsWithAnnexBStartCode(bytes: ByteArray, index: Int): Boolean {
        if (index + 3 >= bytes.size) return false
        if (bytes[index] == 0.toByte() && bytes[index + 1] == 0.toByte()) {
            if (bytes[index + 2] == 1.toByte()) return true
            if (index + 4 <= bytes.size && bytes[index + 2] == 0.toByte() && bytes[index + 3] == 1.toByte()) return true
        }
        return false
    }

    private fun splitAnnexBNalUnits(bytes: ByteArray): List<ByteArray> {
        val result = mutableListOf<ByteArray>()
        var i = 0
        var naluStart = -1
        while (i < bytes.size) {
            val scLen = when {
                i + 3 < bytes.size && bytes[i] == 0.toByte() && bytes[i + 1] == 0.toByte() &&
                    bytes[i + 2] == 0.toByte() && bytes[i + 3] == 1.toByte() -> 4
                i + 2 < bytes.size && bytes[i] == 0.toByte() && bytes[i + 1] == 0.toByte() &&
                    bytes[i + 2] == 1.toByte() -> 3
                else -> 0
            }
            if (scLen > 0) {
                if (naluStart >= 0 && i > naluStart) {
                    result.add(bytes.copyOfRange(naluStart, i))
                }
                i += scLen
                naluStart = i
            } else {
                i++
            }
        }
        if (naluStart >= 0 && naluStart < bytes.size) {
            result.add(bytes.copyOfRange(naluStart, bytes.size))
        } else if (naluStart == -1 && bytes.isNotEmpty()) {
            result.add(bytes)
        }
        return result
    }

    internal fun buildEbmlHeader(): ByteArray {
        val body = ByteArrayOutputStream().apply {
            write(encodeUintElement(ID_EBML_VERSION, 1L))
            write(encodeUintElement(ID_EBML_READ_VERSION, 1L))
            write(encodeUintElement(ID_EBML_MAX_ID_LENGTH, 4L))
            write(encodeUintElement(ID_EBML_MAX_SIZE_LENGTH, 8L))
            write(encodeStringElement(ID_DOC_TYPE, "matroska"))
            write(encodeUintElement(ID_DOC_TYPE_VERSION, 4L))
            write(encodeUintElement(ID_DOC_TYPE_READ_VERSION, 2L))
        }.toByteArray()
        return wrapElement(ID_EBML, body)
    }

    private fun buildSeekHead(infoRel: Long, tracksRel: Long, cuesRel: Long): ByteArray {
        fun seekEntry(targetId: Int, relPos: Long): ByteArray {
            val idVal = idBytes(targetId)
            val posVal = fixed8ByteUint(relPos)
            val body = ByteArrayOutputStream().apply {
                write(wrapElement(ID_SEEK_ID, idVal))
                write(wrapElement(ID_SEEK_POSITION, posVal))
            }.toByteArray()
            return wrapElement(ID_SEEK, body)
        }
        val body = ByteArrayOutputStream().apply {
            write(seekEntry(ID_INFO, infoRel))
            write(seekEntry(ID_TRACKS, tracksRel))
            write(seekEntry(ID_CUES, cuesRel))
        }.toByteArray()
        return wrapElement(ID_SEEK_HEAD, body)
    }

    private fun buildInfoElement(durationMs: Double): Pair<ByteArray, Long> {
        val preDuration = ByteArrayOutputStream().apply {
            write(encodeUintElement(ID_TIMESTAMP_SCALE, TIMESTAMP_SCALE_NS))
            write(encodeStringElement(ID_MUXING_APP, "4KUltraEnhance"))
            write(encodeStringElement(ID_WRITING_APP, "4KUltraEnhance MatroskaMuxer"))
            write(idBytes(ID_DURATION))
            write(encodeVintSize(8L))
        }.toByteArray()
        val durBytes = doubleToBytes(durationMs)
        val body = ByteArrayOutputStream().apply {
            write(preDuration)
            write(durBytes)
        }.toByteArray()
        val header = ByteArrayOutputStream().apply {
            write(idBytes(ID_INFO))
            write(encodeVintSize(body.size.toLong()))
        }.toByteArray()
        val full = ByteArrayOutputStream().apply {
            write(header)
            write(body)
        }.toByteArray()
        val durOffsetFromElementStart = (header.size + preDuration.size).toLong()
        return full to durOffsetFromElementStart
    }

    internal fun buildTracksElement(
        codedW: Int,
        codedH: Int,
        displayW: Int,
        displayH: Int,
        avcCodecPrivate: ByteArray,
        includeAudio: Boolean,
        audioCodec: ExportAudioCodec,
        audioSampleRate: Int,
        audioChannels: Int,
        aacCodecPrivate: ByteArray?
    ): ByteArray {
        val videoSettings = wrapElement(
            ID_VIDEO,
            ByteArrayOutputStream().apply {
                write(encodeUintElement(ID_PIXEL_WIDTH, codedW.toLong()))
                write(encodeUintElement(ID_PIXEL_HEIGHT, codedH.toLong()))
                write(encodeUintElement(ID_DISPLAY_WIDTH, displayW.toLong()))
                write(encodeUintElement(ID_DISPLAY_HEIGHT, displayH.toLong()))
            }.toByteArray()
        )
        val videoTrack = wrapElement(
            ID_TRACK_ENTRY,
            ByteArrayOutputStream().apply {
                write(encodeUintElement(ID_TRACK_NUMBER, 1L))
                write(encodeUintElement(ID_TRACK_UID, 1L))
                write(encodeUintElement(ID_TRACK_TYPE, 1L))
                write(encodeUintElement(ID_FLAG_LACING, 0L))
                write(encodeStringElement(ID_CODEC_ID, "V_MPEG4/ISO/AVC"))
                write(wrapElement(ID_CODEC_PRIVATE, avcCodecPrivate))
                write(videoSettings)
            }.toByteArray()
        )

        val body = ByteArrayOutputStream().apply {
            write(videoTrack)
            if (includeAudio) {
                val audioSettings = wrapElement(
                    ID_AUDIO,
                    ByteArrayOutputStream().apply {
                        write(wrapElement(ID_SAMPLING_FREQUENCY, doubleToBytes(audioSampleRate.toDouble())))
                        write(encodeUintElement(ID_CHANNELS, audioChannels.toLong()))
                        if (audioCodec == ExportAudioCodec.PCM) {
                            write(encodeUintElement(ID_BIT_DEPTH, 16L))
                        }
                    }.toByteArray()
                )
                val audioTrack = wrapElement(
                    ID_TRACK_ENTRY,
                    ByteArrayOutputStream().apply {
                        write(encodeUintElement(ID_TRACK_NUMBER, 2L))
                        write(encodeUintElement(ID_TRACK_UID, 2L))
                        write(encodeUintElement(ID_TRACK_TYPE, 2L))
                        write(encodeUintElement(ID_FLAG_LACING, 0L))
                        if (audioCodec == ExportAudioCodec.PCM) {
                            write(encodeStringElement(ID_CODEC_ID, "A_PCM/INT/LIT"))
                        } else {
                            write(encodeStringElement(ID_CODEC_ID, "A_AAC"))
                            if (aacCodecPrivate != null) {
                                write(wrapElement(ID_CODEC_PRIVATE, aacCodecPrivate))
                            }
                        }
                        write(audioSettings)
                    }.toByteArray()
                )
                write(audioTrack)
            }
        }.toByteArray()

        return wrapElement(ID_TRACKS, body)
    }

    private fun buildCuesElement(cues: List<CueEntry>): ByteArray {
        val body = ByteArrayOutputStream().apply {
            for (cue in cues) {
                val trackPos = wrapElement(
                    ID_CUE_TRACK_POSITIONS,
                    ByteArrayOutputStream().apply {
                        write(encodeUintElement(ID_CUE_TRACK, 1L))
                        write(encodeUintElement(ID_CUE_CLUSTER_POSITION, cue.clusterRelOffset))
                    }.toByteArray()
                )
                val cuePoint = wrapElement(
                    ID_CUE_POINT,
                    ByteArrayOutputStream().apply {
                        write(encodeUintElement(ID_CUE_TIME, cue.timeMs))
                        write(trackPos)
                    }.toByteArray()
                )
                write(cuePoint)
            }
        }.toByteArray()
        return wrapElement(ID_CUES, body)
    }

    private fun buildTagsElement(metadata: VideoMetadataEdit): ByteArray? {
        val simpleTags = ByteArrayOutputStream()
        fun addSimpleTag(name: String, value: String) {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) return
            val body = ByteArrayOutputStream().apply {
                write(encodeStringElement(ID_TAG_NAME, name))
                write(wrapElement(ID_TAG_STRING, trimmed.toByteArray(StandardCharsets.UTF_8)))
            }.toByteArray()
            simpleTags.write(wrapElement(ID_SIMPLE_TAG, body))
        }
        addSimpleTag("TITLE", metadata.title)
        addSimpleTag("ARTIST", metadata.artist)
        addSimpleTag("ALBUM", metadata.album)
        addSimpleTag("DATE_RELEASED", metadata.year)
        addSimpleTag("COMMENT", metadata.comment)
        addSimpleTag("ENCODER", "4K Ultra Enhance")

        val simpleBytes = simpleTags.toByteArray()
        if (simpleBytes.isEmpty()) return null
        val tagElem = wrapElement(ID_TAG, simpleBytes)
        return wrapElement(ID_TAGS, tagElem)
    }

    private fun readFullyUpTo(stream: BufferedInputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = stream.read(buffer, total, buffer.size - total)
            if (read <= 0) break
            total += read
        }
        return total
    }

    private fun wrapElement(id: Int, payload: ByteArray): ByteArray {
        val idArr = idBytes(id)
        val sizeArr = encodeVintSize(payload.size.toLong())
        return ByteArrayOutputStream(idArr.size + sizeArr.size + payload.size).apply {
            write(idArr)
            write(sizeArr)
            write(payload)
        }.toByteArray()
    }

    private fun encodeUintElement(id: Int, value: Long): ByteArray {
        val payload = minimalUintBytes(value)
        return wrapElement(id, payload)
    }

    private fun encodeStringElement(id: Int, text: String): ByteArray =
        wrapElement(id, text.toByteArray(StandardCharsets.US_ASCII))

    private fun idBytes(id: Int): ByteArray = when {
        id <= 0xFF -> byteArrayOf(id.toByte())
        id <= 0xFFFF -> byteArrayOf(((id shr 8) and 0xFF).toByte(), (id and 0xFF).toByte())
        id <= 0xFFFFFF -> byteArrayOf(
            ((id shr 16) and 0xFF).toByte(),
            ((id shr 8) and 0xFF).toByte(),
            (id and 0xFF).toByte()
        )
        else -> byteArrayOf(
            ((id ushr 24) and 0xFF).toByte(),
            ((id shr 16) and 0xFF).toByte(),
            ((id shr 8) and 0xFF).toByte(),
            (id and 0xFF).toByte()
        )
    }

    private fun encodeVintSize(size: Long): ByteArray {
        if (size < 0L) return UNKNOWN_OR_PLACEHOLDER_8BYTE_SIZE
        for (len in 1..8) {
            val maxVal = (1L shl (7 * len)) - 2L
            if (size <= maxVal) {
                val out = ByteArray(len)
                var remaining = size
                for (i in len - 1 downTo 0) {
                    out[i] = (remaining and 0xFFL).toByte()
                    remaining = remaining ushr 8
                }
                val marker = 1 shl (8 - len)
                out[0] = (out[0].toInt() or marker).toByte()
                return out
            }
        }
        return encodeFixed8ByteVint(size)
    }

    private fun encodeFixed8ByteVint(size: Long): ByteArray {
        val out = ByteArray(8)
        var v = size.coerceAtLeast(0L)
        for (i in 7 downTo 1) {
            out[i] = (v and 0xFFL).toByte()
            v = v ushr 8
        }
        out[0] = (0x01 or ((v and 0x7FL).toInt())).toByte()
        return out
    }

    private fun minimalUintBytes(value: Long): ByteArray {
        if (value == 0L) return byteArrayOf(0)
        val tmp = ByteArray(8)
        var v = value
        var idx = 8
        while (v != 0L && idx > 0) {
            idx--
            tmp[idx] = (v and 0xFFL).toByte()
            v = v ushr 8
        }
        return tmp.copyOfRange(idx, 8)
    }

    private fun fixed8ByteUint(value: Long): ByteArray =
        ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(value).array()

    private fun doubleToBytes(value: Double): ByteArray =
        ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putDouble(value).array()

    private val UNKNOWN_OR_PLACEHOLDER_8BYTE_SIZE = byteArrayOf(
        0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()
    )

    private fun MediaFormat.safeInt(key: String): Int? =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null

    private fun MediaFormat.safeLong(key: String): Long? =
        if (containsKey(key)) runCatching { getLong(key) }.getOrNull() else null

    private fun ByteBuffer.toByteArray(): ByteArray {
        val dup = duplicate()
        val arr = ByteArray(dup.remaining())
        dup.get(arr)
        return arr
    }
}
