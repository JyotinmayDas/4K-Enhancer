package com.example.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.model.AudioNormalizationMode
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Real-time Media3 PCM16 AudioProcessor that performs:
 * 1. Manual volume gain / boost (-18 dB to +18 dB)
 * 2. Smooth RMS-based automatic loudness normalization (with noise-floor gating to avoid boosting silence)
 * 3. Soft-knee tanh brickwall limiter above -1 dBFS to prevent harsh digital clipping on boosted output
 */
@OptIn(UnstableApi::class)
class AudioVolumeNormalizerProcessor(
    private val gainDb: Float,
    private val normalizationMode: AudioNormalizationMode
) : BaseAudioProcessor() {

    private var smoothedRms: Double = UNSEEDED_RMS
    private var currentAutoGain: Double = 1.0
    private var sampleRateHz: Int = 48_000
    private var channelCount: Int = 2

    private val manualLinearGain: Double = dbToLinear(gainDb.coerceIn(-18f, 18f))
    private val targetRmsLinear: Double = dbToLinear(normalizationMode.targetRmsDbfs)
    private val maxAutoLinearGain: Double = dbToLinear(normalizationMode.maxAutoBoostDb)

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRateHz = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        smoothedRms = UNSEEDED_RMS
        currentAutoGain = 1.0

        val isNoOp = normalizationMode == AudioNormalizationMode.OFF && abs(gainDb) < 0.05f
        return if (isNoOp) AudioFormat.NOT_SET else inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        val sampleCount = remaining / 2
        val samples = ShortArray(sampleCount)
        for (i in 0 until sampleCount) {
            samples[i] = inputBuffer.short
        }

        val state = ProcessorDspState(
            smoothedRms = smoothedRms,
            currentAutoGain = currentAutoGain
        )
        processPcm16Samples(
            samples = samples,
            channelCount = channelCount,
            sampleRateHz = sampleRateHz,
            manualLinearGain = manualLinearGain,
            normalize = normalizationMode != AudioNormalizationMode.OFF,
            targetRmsLinear = targetRmsLinear,
            maxAutoLinearGain = maxAutoLinearGain,
            state = state
        )
        smoothedRms = state.smoothedRms
        currentAutoGain = state.currentAutoGain

        for (i in 0 until sampleCount) {
            outputBuffer.putShort(samples[i])
        }
        outputBuffer.flip()
    }

    override fun onFlush() {
        smoothedRms = UNSEEDED_RMS
        currentAutoGain = 1.0
    }

    override fun onReset() {
        smoothedRms = UNSEEDED_RMS
        currentAutoGain = 1.0
    }

    internal data class ProcessorDspState(
        var smoothedRms: Double,
        var currentAutoGain: Double
    )

    companion object {
        internal const val UNSEEDED_RMS = -1.0
        // Noise gate threshold (~ -48 dBFS) so pure background silence is not amplified
        private const val NOISE_GATE_RMS = 0.004
        private const val MIN_AUTO_GAIN = 0.25
        // Soft limiter knee at ~ -1.5 dBFS (0.84) with ceiling at 0.995
        private const val LIMITER_KNEE = 0.84
        private const val LIMITER_CEILING = 0.995
        private const val LIMITER_HEADROOM = LIMITER_CEILING - LIMITER_KNEE

        fun dbToLinear(db: Float): Double = 10.0.pow(db.toDouble() / 20.0)

        /**
         * Pure-JVM DSP routine processing interleaved signed 16-bit PCM samples in-place.
         */
        internal fun processPcm16Samples(
            samples: ShortArray,
            channelCount: Int,
            sampleRateHz: Int,
            manualLinearGain: Double,
            normalize: Boolean,
            targetRmsLinear: Double,
            maxAutoLinearGain: Double,
            state: ProcessorDspState
        ) {
            if (samples.isEmpty()) return
            val channels = channelCount.coerceAtLeast(1)
            val totalFrames = samples.size / channels
            if (totalFrames <= 0) return

            // Process in ~10ms micro-blocks for smooth, click-free loudness tracking
            val blockFrames = (sampleRateHz / 100).coerceIn(64, 1024)
            var frameOffset = 0

            while (frameOffset < totalFrames) {
                val framesInBlock = minOf(blockFrames, totalFrames - frameOffset)
                val startSample = frameOffset * channels
                val endSample = startSample + framesInBlock * channels

                var targetBlockGain = manualLinearGain
                if (normalize) {
                    var sumSq = 0.0
                    for (i in startSample until endSample) {
                        val norm = samples[i].toDouble() / 32768.0
                        sumSq += norm * norm
                    }
                    val blockRms = sqrt(sumSq / (endSample - startSample).coerceAtLeast(1))

                    if (state.smoothedRms < 0.0) {
                        state.smoothedRms = blockRms
                    } else {
                        // Fast attack (0.35), smooth gentle release (0.08) to prevent pumping artifacts
                        val rmsAlpha = if (blockRms > state.smoothedRms) 0.35 else 0.08
                        state.smoothedRms = state.smoothedRms + rmsAlpha * (blockRms - state.smoothedRms)
                    }

                    val desiredAutoGain = if (state.smoothedRms >= NOISE_GATE_RMS) {
                        (targetRmsLinear / state.smoothedRms).coerceIn(MIN_AUTO_GAIN, maxAutoLinearGain)
                    } else {
                        // Slowly relax toward unity during silence
                        1.0
                    }
                    val gainAlpha = if (desiredAutoGain < state.currentAutoGain) 0.40 else 0.10
                    state.currentAutoGain = state.currentAutoGain + gainAlpha * (desiredAutoGain - state.currentAutoGain)
                    targetBlockGain = state.currentAutoGain * manualLinearGain
                }

                // Apply gain + soft-knee brickwall limiter to eliminate harsh clipping
                for (i in startSample until endSample) {
                    val x = (samples[i].toDouble() / 32768.0) * targetBlockGain
                    val limited = applySoftLimiter(x)
                    val pcm = (limited * 32767.0).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    samples[i] = pcm.toShort()
                }

                frameOffset += framesInBlock
            }
        }

        internal fun applySoftLimiter(sample: Double): Double {
            val absVal = abs(sample)
            if (absVal <= LIMITER_KNEE) return sample
            val excess = (absVal - LIMITER_KNEE) / LIMITER_HEADROOM
            val compressed = LIMITER_KNEE + LIMITER_HEADROOM * tanh(excess)
            return if (sample >= 0.0) compressed else -compressed
        }
    }
}
