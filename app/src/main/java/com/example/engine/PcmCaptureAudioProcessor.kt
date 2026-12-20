package com.example.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pass-through Media3 PCM16 AudioProcessor tee placed after speed ('atempo') and volume
 * normalization processors. Streams raw uncompressed 16-bit Little-Endian PCM bytes directly
 * to disk without buffering entire tracks in RAM, enabling lossless PCM tracks in MKV exports.
 */
@OptIn(UnstableApi::class)
class PcmCaptureAudioProcessor(
    private val outputPcmFile: File
) : BaseAudioProcessor() {

    private var fileStream: BufferedOutputStream? = null
    private var streamClosed = false

    @Volatile
    var sampleRateHz: Int = 48_000
        private set

    @Volatile
    var channelCount: Int = 2
        private set

    @Volatile
    var totalPcmBytesWritten: Long = 0L
        private set

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRateHz = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        ensureStreamOpen()
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val copySlice = inputBuffer.slice()
        val byteLen = remaining
        val temp = ByteArray(byteLen)
        copySlice.get(temp)

        // Ensure 16-bit samples are Little-Endian for Matroska A_PCM/INT/LIT
        if (inputBuffer.order() == ByteOrder.BIG_ENDIAN) {
            var i = 0
            while (i + 1 < temp.size) {
                val b = temp[i]
                temp[i] = temp[i + 1]
                temp[i + 1] = b
                i += 2
            }
        }

        runCatching {
            ensureStreamOpen()
            fileStream?.write(temp)
            totalPcmBytesWritten += byteLen.toLong()
        }

        val out = replaceOutputBuffer(byteLen)
        out.put(temp)
        out.flip()
    }

    override fun onQueueEndOfStream() {
        flushFileStream()
    }

    override fun onReset() {
        closeFileStream()
    }

    fun closeCapture() {
        closeFileStream()
    }

    private fun ensureStreamOpen() {
        if (fileStream == null && !streamClosed) {
            outputPcmFile.parentFile?.mkdirs()
            fileStream = BufferedOutputStream(FileOutputStream(outputPcmFile, false), 64 * 1024)
        }
    }

    private fun flushFileStream() {
        runCatching { fileStream?.flush() }
    }

    private fun closeFileStream() {
        streamClosed = true
        runCatching { fileStream?.flush() }
        runCatching { fileStream?.close() }
        fileStream = null
    }
}
