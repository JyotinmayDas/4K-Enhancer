package com.example.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.model.AudioDenoiseMode
import com.example.model.VocalClarityMode
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Studio-grade Media3 PCM16 AudioProcessor implementing:
 * 1. Sub-rumble high-pass pre-filter (70–115 Hz) for wind & mic handling noise
 * 2. 4-band Linkwitz-Riley (LR4, 24 dB/oct) crossover filter bank:
 *      - Band 0: Sub-Bass / Rumble (< 150 Hz)
 *      - Band 1: Low-Mid Room Mud (150 Hz – 480 Hz)
 *      - Band 2: Core Vocal Presence (480 Hz – 4,200 Hz)
 *      - Band 3: High Air & Broadband Hiss (> 4,200 Hz)
 * 3. Per-band adaptive minimum-statistics noise floor estimation & smooth spectral attenuation
 *    (preserves active speech harmonics & consonants while suppressing stationary fan/hiss/hum)
 * 4. Parametric Vocal Clarity Enhancer (de-mud @ 280 Hz, formant presence @ 2.4 kHz,
 *    condenser air shelf @ 7.8 kHz, soft vocal compressor, and dynamic HF sibilance de-esser)
 */
@OptIn(UnstableApi::class)
class MultiBandAudioDenoiserProcessor(
    private val denoiseMode: AudioDenoiseMode,
    private val vocalClarityMode: VocalClarityMode
) : BaseAudioProcessor() {

    private var sampleRateHz: Int = 48_000
    private var channelCount: Int = 2
    private var dspState: MultiBandDspState? = null

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRateHz = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)

        val isNoOp = denoiseMode == AudioDenoiseMode.OFF && vocalClarityMode == VocalClarityMode.OFF
        dspState = if (isNoOp) {
            null
        } else {
            MultiBandDspState(
                sampleRateHz = sampleRateHz,
                channelCount = channelCount,
                denoiseMode = denoiseMode,
                vocalClarityMode = vocalClarityMode
            )
        }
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

        val state = dspState ?: MultiBandDspState(
            sampleRateHz = sampleRateHz,
            channelCount = channelCount,
            denoiseMode = denoiseMode,
            vocalClarityMode = vocalClarityMode
        ).also { dspState = it }

        processPcm16Samples(
            samples = samples,
            channelCount = channelCount,
            sampleRateHz = sampleRateHz,
            denoiseMode = denoiseMode,
            vocalClarityMode = vocalClarityMode,
            state = state
        )

        for (i in 0 until sampleCount) {
            outputBuffer.putShort(samples[i])
        }
        outputBuffer.flip()
    }

    override fun onFlush() {
        dspState?.reset()
    }

    override fun onReset() {
        dspState = null
    }

    internal data class BiquadCoeffs(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double
    )

    internal class BiquadBank(channels: Int, private val coeffs: BiquadCoeffs) {
        private val z1 = DoubleArray(channels)
        private val z2 = DoubleArray(channels)

        fun process(ch: Int, x: Double): Double {
            val y = coeffs.b0 * x + z1[ch]
            z1[ch] = coeffs.b1 * x - coeffs.a1 * y + z2[ch]
            z2[ch] = coeffs.b2 * x - coeffs.a2 * y
            return y
        }

        fun reset() {
            z1.fill(0.0)
            z2.fill(0.0)
        }
    }

    internal class LinkwitzRiley4Splitter(channels: Int, sampleRateHz: Int, cutoffHz: Double) {
        private val lpStage1: BiquadBank
        private val lpStage2: BiquadBank
        private val hpStage1: BiquadBank
        private val hpStage2: BiquadBank

        init {
            val butterQ = 0.70710678
            val safeFreq = cutoffHz.coerceIn(25.0, sampleRateHz * 0.42)
            val lpCoeffs = designLowPass(sampleRateHz, safeFreq, butterQ)
            val hpCoeffs = designHighPass(sampleRateHz, safeFreq, butterQ)
            lpStage1 = BiquadBank(channels, lpCoeffs)
            lpStage2 = BiquadBank(channels, lpCoeffs)
            hpStage1 = BiquadBank(channels, hpCoeffs)
            hpStage2 = BiquadBank(channels, hpCoeffs)
        }

        fun split(ch: Int, x: Double): Pair<Double, Double> {
            val low = lpStage2.process(ch, lpStage1.process(ch, x))
            val high = hpStage2.process(ch, hpStage1.process(ch, x))
            return low to high
        }

        fun reset() {
            lpStage1.reset()
            lpStage2.reset()
            hpStage1.reset()
            hpStage2.reset()
        }
    }

    internal class MultiBandDspState(
        val sampleRateHz: Int,
        val channelCount: Int,
        val denoiseMode: AudioDenoiseMode,
        val vocalClarityMode: VocalClarityMode
    ) {
        val subPreHpFilter: BiquadBank? = if (denoiseMode != AudioDenoiseMode.OFF && denoiseMode.highPassCutoffHz > 0f) {
            BiquadBank(
                channels = channelCount,
                coeffs = designHighPass(sampleRateHz, denoiseMode.highPassCutoffHz.toDouble(), 0.7071)
            )
        } else {
            null
        }

        // 4-band complementary LR4 tree: 150 Hz | 480 Hz | 4,200 Hz
        val split150 = LinkwitzRiley4Splitter(channelCount, sampleRateHz, 150.0)
        val split480 = LinkwitzRiley4Splitter(channelCount, sampleRateHz, 480.0)
        val split4200 = LinkwitzRiley4Splitter(channelCount, sampleRateHz, 4200.0)

        // Vocal Clarity Parametric EQ Chain
        val mudCutEq: BiquadBank? = if (vocalClarityMode != VocalClarityMode.OFF) {
            BiquadBank(
                channels = channelCount,
                coeffs = designPeakingEq(sampleRateHz, 280.0, 0.90, vocalClarityMode.mudCutDb.toDouble())
            )
        } else null

        val presenceEq: BiquadBank? = if (vocalClarityMode != VocalClarityMode.OFF) {
            BiquadBank(
                channels = channelCount,
                coeffs = designPeakingEq(sampleRateHz, 2400.0, 1.05, vocalClarityMode.presenceBoostDb.toDouble())
            )
        } else null

        val airShelfEq: BiquadBank? = if (vocalClarityMode != VocalClarityMode.OFF) {
            BiquadBank(
                channels = channelCount,
                coeffs = designHighShelf(sampleRateHz, 7800.0, vocalClarityMode.airBoostDb.toDouble())
            )
        } else null

        // Adaptive per-band envelopes, noise floors, and smoothed linear attenuation gains
        val bandEnv = DoubleArray(BAND_COUNT)
        val bandNoiseFloor = DoubleArray(BAND_COUNT) { -1.0 }
        val bandGain = DoubleArray(BAND_COUNT) { 1.0 }
        var vocalCompressorGain: Double = 1.0
        var deEsserGain: Double = 1.0

        fun reset() {
            subPreHpFilter?.reset()
            split150.reset()
            split480.reset()
            split4200.reset()
            mudCutEq?.reset()
            presenceEq?.reset()
            airShelfEq?.reset()
            bandEnv.fill(0.0)
            bandNoiseFloor.fill(-1.0)
            bandGain.fill(1.0)
            vocalCompressorGain = 1.0
            deEsserGain = 1.0
        }
    }

    companion object {
        internal const val BAND_COUNT = 4
        private const val LIMITER_KNEE = 0.86
        private const val LIMITER_CEILING = 0.994
        private const val LIMITER_HEADROOM = LIMITER_CEILING - LIMITER_KNEE
        private const val EPSILON_FLOOR = 1e-6

        internal fun dbToLinear(db: Double): Double = 10.0.pow(db / 20.0)

        /**
         * Pure-JVM DSP routine usable identically by Android Media3 export and unit tests.
         * Splits PCM16 interleaved audio into 4 LR4 bands, suppresses stationary band noise,
         * enhances vocal clarity (de-mud, presence, air shelf, upward leveling, de-essing),
         * and soft-limits output peaks cleanly below 0 dBFS.
         */
        internal fun processPcm16Samples(
            samples: ShortArray,
            channelCount: Int,
            sampleRateHz: Int,
            denoiseMode: AudioDenoiseMode,
            vocalClarityMode: VocalClarityMode,
            state: MultiBandDspState
        ) {
            if (samples.isEmpty()) return
            if (denoiseMode == AudioDenoiseMode.OFF && vocalClarityMode == VocalClarityMode.OFF) return

            val channels = channelCount.coerceAtLeast(1)
            val totalFrames = samples.size / channels
            if (totalFrames <= 0) return

            // 10ms analysis & gain-smoothing blocks
            val blockFrames = (sampleRateHz / 100).coerceIn(48, 512)
            val bandScratch = Array(BAND_COUNT) { DoubleArray(blockFrames * channels) }

            val nrStrength = denoiseMode.reductionStrength.toDouble()
            val maxAttenLinear = if (denoiseMode != AudioDenoiseMode.OFF) {
                dbToLinear(-denoiseMode.maxBandAttenuationDb.toDouble())
            } else {
                1.0
            }
            val deEssStrength = vocalClarityMode.deEssStrength.toDouble()

            var frameOffset = 0
            while (frameOffset < totalFrames) {
                val framesInBlock = minOf(blockFrames, totalFrames - frameOffset)
                val bandSumSq = DoubleArray(BAND_COUNT)

                // Step 1: Decompose block into 4 phase-coherent LR4 bands
                for (f in 0 until framesInBlock) {
                    val sampleBase = (frameOffset + f) * channels
                    val scratchBase = f * channels
                    for (ch in 0 until channels) {
                        var x = samples[sampleBase + ch].toDouble() / 32768.0
                        state.subPreHpFilter?.let { hp ->
                            x = hp.process(ch, x)
                        }
                        val (subBand, midHigh) = state.split150.split(ch, x)
                        val (lowMidBand, upperBand) = state.split480.split(ch, midHigh)
                        val (vocalBand, airHissBand) = state.split4200.split(ch, upperBand)

                        val idx = scratchBase + ch
                        bandScratch[0][idx] = subBand
                        bandScratch[1][idx] = lowMidBand
                        bandScratch[2][idx] = vocalBand
                        bandScratch[3][idx] = airHissBand

                        bandSumSq[0] += subBand * subBand
                        bandSumSq[1] += lowMidBand * lowMidBand
                        bandSumSq[2] += vocalBand * vocalBand
                        bandSumSq[3] += airHissBand * airHissBand
                    }
                }

                val sampleCountInBlock = (framesInBlock * channels).coerceAtLeast(1)
                val blockRms = DoubleArray(BAND_COUNT) { b ->
                    sqrt(bandSumSq[b] / sampleCountInBlock.toDouble())
                }

                // Step 2: Update per-band envelopes & adaptive noise floor estimates
                for (b in 0 until BAND_COUNT) {
                    val rms = blockRms[b]
                    if (state.bandNoiseFloor[b] < 0.0) {
                        state.bandEnv[b] = rms
                        // Seed initial floor modestly below first non-silent transient
                        state.bandNoiseFloor[b] = (rms * 0.90).coerceAtLeast(1e-4)
                    } else {
                        val envAlpha = if (rms > state.bandEnv[b]) 0.45 else 0.18
                        state.bandEnv[b] += envAlpha * (rms - state.bandEnv[b])

                        val floor = state.bandNoiseFloor[b]
                        val env = state.bandEnv[b]
                        val floorAlpha = when {
                            env < floor -> 0.24 // Rapid downward lock onto true silence/background
                            env <= floor * 1.60 -> 0.018 // Gentle adaptation to steady ambient drift
                            else -> 0.0005 // Freeze floor during vocal/transient peaks
                        }
                        state.bandNoiseFloor[b] = (floor + floorAlpha * (env - floor)).coerceAtLeast(EPSILON_FLOOR)
                    }
                }

                val vocalSnr = state.bandEnv[2] / max(state.bandNoiseFloor[2], 2e-5)
                val speechPresent = vocalSnr > 1.95 && state.bandEnv[2] > 0.0025

                // Step 3: Compute multi-band noise-suppression gains
                val targetBandGain = DoubleArray(BAND_COUNT) { 1.0 }
                if (denoiseMode != AudioDenoiseMode.OFF) {
                    for (b in 0 until BAND_COUNT) {
                        val env = state.bandEnv[b]
                        val floor = state.bandNoiseFloor[b]
                        val snr = env / max(floor, 2e-5)

                        // Band weight: strongest on rumble (<150Hz) and high hiss (>4.2kHz), gentlest on vocal formants
                        val bandFloorWeight = when (b) {
                            0 -> 1.00 // Sub rumble / wind
                            1 -> 0.92 // Room boom / AC drone
                            2 -> 0.58 // Preserve natural vocal warmth & breaths
                            else -> 1.00 // Hiss / fan / tape noise
                        }
                        val minGainForBand = 1.0 - (1.0 - maxAttenLinear) * bandFloorWeight * nrStrength

                        val snrThreshold = when (b) {
                            0 -> 2.35
                            1 -> 2.15
                            2 -> 1.85
                            else -> 2.25
                        }

                        var desiredGain = when {
                            snr >= snrThreshold -> 1.0
                            snr <= 1.15 -> minGainForBand
                            else -> {
                                val t = ((snr - 1.15) / (snrThreshold - 1.15)).coerceIn(0.0, 1.0)
                                val smoothT = t * t * (3.0 - 2.0 * t)
                                minGainForBand + (1.0 - minGainForBand) * smoothT
                            }
                        }

                        // Protect consonant crispness in High Band when active voice is detected in Band 2
                        if (b == 3 && speechPresent) {
                            desiredGain = max(desiredGain, 0.72)
                        }
                        // Protect bass harmonics slightly if voice is active, unless rumble overwhelms
                        if (b == 1 && speechPresent && snr > 1.35) {
                            desiredGain = max(desiredGain, 0.65)
                        }

                        targetBandGain[b] = desiredGain
                    }
                }

                // Step 4: Vocal Clarity Dynamic Leveling + HF De-Esser on High Band
                var targetVocalCompGain = 1.0
                var targetDeEsserGain = 1.0
                if (vocalClarityMode != VocalClarityMode.OFF) {
                    if (speechPresent) {
                        // Gently elevate quiet dialogue while avoiding boosting shouting/loud peaks
                        val desiredVocalRms = 0.085
                        val vocalRms = state.bandEnv[2].coerceAtLeast(1e-4)
                        val compStrength = when (vocalClarityMode) {
                            VocalClarityMode.NATURAL -> 0.28
                            VocalClarityMode.CRISP -> 0.44
                            VocalClarityMode.BROADCAST -> 0.58
                            VocalClarityMode.OFF -> 0.0
                        }
                        val idealLift = (desiredVocalRms / vocalRms).coerceIn(0.85, 1.75)
                        targetVocalCompGain = 1.0 + (idealLift - 1.0) * compStrength
                    }

                    // Dynamic de-esser prevents harsh "S" / "Sh" spikes when air/presence EQ is boosted
                    val vocalEnergy = state.bandEnv[2].coerceAtLeast(1e-5)
                    val highEnergy = state.bandEnv[3]
                    val sibilanceRatio = highEnergy / vocalEnergy
                    if (sibilanceRatio > 1.15 && highEnergy > 0.018) {
                        val excess = ((sibilanceRatio - 1.15) / 1.4).coerceIn(0.0, 1.0)
                        targetDeEsserGain = (1.0 - deEssStrength * 0.48 * excess).coerceIn(0.45, 1.0)
                    }
                }

                val prevBandGain = state.bandGain.copyOf()
                for (b in 0 until BAND_COUNT) {
                    val gAlpha = if (targetBandGain[b] > state.bandGain[b]) 0.42 else 0.14
                    state.bandGain[b] = state.bandGain[b] + gAlpha * (targetBandGain[b] - state.bandGain[b])
                }
                val prevCompGain = state.vocalCompressorGain
                state.vocalCompressorGain += (if (targetVocalCompGain < prevCompGain) 0.35 else 0.12) *
                    (targetVocalCompGain - prevCompGain)
                val prevDeEssGain = state.deEsserGain
                state.deEsserGain += (if (targetDeEsserGain < prevDeEssGain) 0.55 else 0.18) *
                    (targetDeEsserGain - prevDeEssGain)

                // Step 5: Reconstruct, interpolate gains sample-by-sample, apply Vocal Clarity EQ & limiter
                val invFrames = 1.0 / framesInBlock.toDouble()
                for (f in 0 until framesInBlock) {
                    val t = (f + 1).toDouble() * invFrames
                    val g0 = prevBandGain[0] + (state.bandGain[0] - prevBandGain[0]) * t
                    val g1 = prevBandGain[1] + (state.bandGain[1] - prevBandGain[1]) * t
                    val g2 = (prevBandGain[2] + (state.bandGain[2] - prevBandGain[2]) * t) *
                        (prevCompGain + (state.vocalCompressorGain - prevCompGain) * t)
                    val g3 = (prevBandGain[3] + (state.bandGain[3] - prevBandGain[3]) * t) *
                        (prevDeEssGain + (state.deEsserGain - prevDeEssGain) * t)

                    val sampleBase = (frameOffset + f) * channels
                    val scratchBase = f * channels
                    for (ch in 0 until channels) {
                        val idx = scratchBase + ch
                        var y = bandScratch[0][idx] * g0 +
                            bandScratch[1][idx] * g1 +
                            bandScratch[2][idx] * g2 +
                            bandScratch[3][idx] * g3

                        // Apply Vocal Clarity Parametric EQ Chain cleanly onto summed signal
                        state.mudCutEq?.let { y = it.process(ch, y) }
                        state.presenceEq?.let { y = it.process(ch, y) }
                        state.airShelfEq?.let { y = it.process(ch, y) }

                        val limited = applySoftLimiter(y)
                        val pcm = (limited * 32767.0).roundToInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        samples[sampleBase + ch] = pcm.toShort()
                    }
                }

                frameOffset += framesInBlock
            }
        }

        private fun applySoftLimiter(sample: Double): Double {
            val absVal = abs(sample)
            if (absVal <= LIMITER_KNEE) return sample
            val excess = (absVal - LIMITER_KNEE) / LIMITER_HEADROOM
            val compressed = LIMITER_KNEE + LIMITER_HEADROOM * tanh(excess)
            return if (sample >= 0.0) compressed else -compressed
        }

        internal fun designLowPass(sampleRateHz: Int, freqHz: Double, q: Double): BiquadCoeffs {
            val w0 = 2.0 * PI * freqHz.coerceIn(20.0, sampleRateHz * 0.45) / sampleRateHz
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            val b1 = (1.0 - cosW0) / a0
            val b0 = b1 * 0.5
            return BiquadCoeffs(
                b0 = b0,
                b1 = b1,
                b2 = b0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0
            )
        }

        internal fun designHighPass(sampleRateHz: Int, freqHz: Double, q: Double): BiquadCoeffs {
            val w0 = 2.0 * PI * freqHz.coerceIn(20.0, sampleRateHz * 0.45) / sampleRateHz
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            val onePlusCos = 1.0 + cosW0
            val b0 = (onePlusCos * 0.5) / a0
            val b1 = (-onePlusCos) / a0
            return BiquadCoeffs(
                b0 = b0,
                b1 = b1,
                b2 = b0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0
            )
        }

        internal fun designPeakingEq(sampleRateHz: Int, freqHz: Double, q: Double, gainDb: Double): BiquadCoeffs {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz.coerceIn(20.0, sampleRateHz * 0.45) / sampleRateHz
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha / a
            return BiquadCoeffs(
                b0 = (1.0 + alpha * a) / a0,
                b1 = (-2.0 * cosW0) / a0,
                b2 = (1.0 - alpha * a) / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha / a) / a0
            )
        }

        internal fun designHighShelf(sampleRateHz: Int, freqHz: Double, gainDb: Double): BiquadCoeffs {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz.coerceIn(20.0, sampleRateHz * 0.45) / sampleRateHz
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val slope = 0.85
            val alpha = (sinW0 / 2.0) * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
            val sqrtA2Alpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) - (a - 1.0) * cosW0 + sqrtA2Alpha
            return BiquadCoeffs(
                b0 = (a * ((a + 1.0) + (a - 1.0) * cosW0 + sqrtA2Alpha)) / a0,
                b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)) / a0,
                b2 = (a * ((a + 1.0) + (a - 1.0) * cosW0 - sqrtA2Alpha)) / a0,
                a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW0)) / a0,
                a2 = ((a + 1.0) - (a - 1.0) * cosW0 - sqrtA2Alpha) / a0
            )
        }
    }
}
