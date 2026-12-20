package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.example.model.ClarityTier
import com.example.model.FrameClarityAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Real on-device optical clarity analyzer.
 * Samples representative frames across a video via MediaMetadataRetriever, computes
 * Variance of Laplacian + Sobel Tenengrad edge energy + flat-region noise estimation,
 * and maps perceived clarity to an optimal Unsharp Mask filter intensity (0.15..0.90).
 */
object FrameClarityAnalyzer {

    private const val SAMPLE_COUNT = 5
    private const val ANALYSIS_MAX_WIDTH = 320
    private const val ANALYSIS_MAX_HEIGHT = 180

    private val SAMPLE_FRACTIONS = floatArrayOf(0.12f, 0.30f, 0.50f, 0.70f, 0.88f)

    suspend fun analyze(
        context: Context,
        uri: Uri,
        durationMs: Long,
        powerProfile: com.example.model.ProcessingPowerProfile =
            com.example.model.EnhancementConfig().resolvePowerProfile()
    ): Result<FrameClarityAnalysis> = ProcessingThrottleController.runBackgroundTask(powerProfile) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val safeDurationUs = (durationMs.coerceAtLeast(1000L)) * 1000L

                val frameResults = mutableListOf<SingleFrameMetrics>()
                for (fraction in SAMPLE_FRACTIONS) {
                    val timeUs = (safeDurationUs * fraction).toLong().coerceAtLeast(0L)
                    val bitmap = extractScaledFrame(retriever, timeUs) ?: continue
                    try {
                        val metrics = measureBitmapClarity(bitmap)
                        if (metrics != null) {
                            frameResults.add(metrics)
                        }
                    } finally {
                        if (!bitmap.isRecycled) {
                            bitmap.recycle()
                        }
                    }
                }

                if (frameResults.isEmpty()) {
                    // Single fallback frame at timestamp 0
                    val fallback = extractScaledFrame(retriever, 0L)
                        ?: throw IllegalStateException("Could not decode sample frames for clarity analysis.")
                    try {
                        measureBitmapClarity(fallback)?.let { frameResults.add(it) }
                    } finally {
                        if (!fallback.isRecycled) fallback.recycle()
                    }
                }

                if (frameResults.isEmpty()) {
                    throw IllegalStateException("Sampled frames were unreadable or empty.")
                }

                aggregateFrameMetrics(frameResults)
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    private fun extractScaledFrame(retriever: MediaMetadataRetriever, timeUs: Long): Bitmap? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    ANALYSIS_MAX_WIDTH,
                    ANALYSIS_MAX_HEIGHT
                )
            } else {
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: return@runCatching null
                val scale = minOf(
                    ANALYSIS_MAX_WIDTH.toFloat() / raw.width.coerceAtLeast(1),
                    ANALYSIS_MAX_HEIGHT.toFloat() / raw.height.coerceAtLeast(1),
                    1f
                )
                val targetW = (raw.width * scale).roundToInt().coerceAtLeast(16)
                val targetH = (raw.height * scale).roundToInt().coerceAtLeast(16)
                if (targetW < raw.width || targetH < raw.height) {
                    val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                    if (scaled != raw) raw.recycle()
                    scaled
                } else {
                    raw
                }
            }
        }.getOrNull()
    }

    private data class SingleFrameMetrics(
        val laplacianVariance: Double,
        val sobelEdgeEnergy: Double,
        val noiseEstimate: Double,
        val meanLuma: Double
    )

    private fun measureBitmapClarity(bitmap: Bitmap): SingleFrameMetrics? {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 8 || h < 8) return null

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = FloatArray(w * h)
        var lumaSum = 0.0
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val y = 0.2126f * r + 0.7152f * g + 0.0722f * b
            luma[i] = y
            lumaSum += y
        }

        // Focus on the central 80% region to ignore black letterbox/pillarbox bars
        val startX = (w * 0.10f).roundToInt().coerceAtLeast(1)
        val endX = (w * 0.90f).roundToInt().coerceAtMost(w - 2)
        val startY = (h * 0.10f).roundToInt().coerceAtLeast(1)
        val endY = (h * 0.90f).roundToInt().coerceAtMost(h - 2)
        if (endX <= startX || endY <= startY) return null

        var lapSum = 0.0
        var lapSqSum = 0.0
        var sobelSum = 0.0
        var lowGradNoiseSum = 0.0
        var lowGradCount = 0
        var count = 0

        for (y in startY..endY) {
            val rowOffset = y * w
            val prevRow = (y - 1) * w
            val nextRow = (y + 1) * w
            for (x in startX..endX) {
                val center = luma[rowOffset + x]
                val left = luma[rowOffset + x - 1]
                val right = luma[rowOffset + x + 1]
                val up = luma[prevRow + x]
                val down = luma[nextRow + x]

                // 4-neighbor Laplacian response
                val lap = (left + right + up + down - 4f * center).toDouble()
                lapSum += lap
                lapSqSum += lap * lap

                // 3x3 Sobel gradient magnitude (Tenengrad)
                val tl = luma[prevRow + x - 1]
                val tr = luma[prevRow + x + 1]
                val bl = luma[nextRow + x - 1]
                val br = luma[nextRow + x + 1]
                val gx = (-tl + tr - 2f * left + 2f * right - bl + br).toDouble()
                val gy = (-tl - 2f * up - tr + bl + 2f * down + br).toDouble()
                val gradMag = sqrt(gx * gx + gy * gy) * 0.25
                sobelSum += gradMag

                // Flat-area residual noise estimate (pixels with low structural edge gradient)
                if (gradMag < 10.0) {
                    lowGradNoiseSum += abs(lap) * 0.25
                    lowGradCount++
                }
                count++
            }
        }

        if (count == 0) return null
        val lapMean = lapSum / count
        val lapVariance = (lapSqSum / count) - (lapMean * lapMean)
        val meanSobel = sobelSum / count
        val noiseEst = if (lowGradCount > 0) lowGradNoiseSum / lowGradCount else 0.0

        return SingleFrameMetrics(
            laplacianVariance = lapVariance.coerceAtLeast(0.0),
            sobelEdgeEnergy = meanSobel.coerceAtLeast(0.0),
            noiseEstimate = noiseEst.coerceAtLeast(0.0),
            meanLuma = lumaSum / pixels.size
        )
    }

    /**
     * Pure aggregation and clarity-to-unsharp mapping (kept internal for unit testability).
     */
    internal fun computeAnalysisFromMetrics(
        laplacianVariance: Double,
        sobelEdgeEnergy: Double,
        noiseEstimate: Double,
        framesSampled: Int
    ): FrameClarityAnalysis {
        // Log-scaled Laplacian variance (typical range on 320x180 frames: 15..1200+)
        val lapNorm = ((ln(1.0 + laplacianVariance) - ln(12.0)) / (ln(900.0) - ln(12.0)))
            .coerceIn(0.0, 1.0)
        // Sobel edge gradient energy (typical range: 2..36)
        val sobelNorm = ((sobelEdgeEnergy - 2.5) / 30.0).coerceIn(0.0, 1.0)
        // Penalize high flat-region noise so grainy footage isn't mistaken for razor-sharp footage
        val noisePenalty = ((noiseEstimate - 2.2) / 10.0).coerceIn(0.0, 0.22)

        val combinedClarity = (0.62 * lapNorm + 0.38 * sobelNorm - noisePenalty).coerceIn(0.0, 1.0)
        val clarityScore = (combinedClarity * 100.0).roundToInt().coerceIn(0, 100)

        val tier = when {
            clarityScore < 30 -> ClarityTier.SOFT
            clarityScore < 55 -> ClarityTier.MODERATE
            clarityScore < 77 -> ClarityTier.SHARP
            else -> ClarityTier.ULTRA_CRISP
        }

        // Inverse mapping: softer input videos need stronger unsharp mask; already-crisp footage needs light touch
        val rawUnsharp = 0.88f - (combinedClarity.toFloat() * 0.70f)
        // Gentle cap when elevated frame noise is detected to avoid amplifying sensor grain
        val noiseCap = if (noiseEstimate > 4.5) 0.74f else 0.90f
        val recommendedUnsharp = rawUnsharp.coerceIn(0.16f, noiseCap)

        val explanation = when (tier) {
            ClarityTier.SOFT ->
                "Soft focus or compression blur detected — boosted unsharp mask to ${(recommendedUnsharp * 100).roundToInt()}% to restore fine edges."
            ClarityTier.MODERATE ->
                "Moderate edge acuity detected — tuned unsharp mask to ${(recommendedUnsharp * 100).roundToInt()}% for crisp upscaled detail."
            ClarityTier.SHARP ->
                "Clean, sharp source frames detected — applied gentle ${(recommendedUnsharp * 100).roundToInt()}% unsharp refinement without halos."
            ClarityTier.ULTRA_CRISP ->
                "Ultra-crisp input detected — minimized unsharp mask to ${(recommendedUnsharp * 100).roundToInt()}% to preserve natural texture."
        }

        return FrameClarityAnalysis(
            clarityScore = clarityScore,
            tier = tier,
            recommendedUnsharp = recommendedUnsharp,
            laplacianVariance = laplacianVariance,
            edgeEnergy = sobelEdgeEnergy,
            noiseLevel = noiseEstimate,
            framesSampled = framesSampled,
            summary = explanation
        )
    }

    private fun aggregateFrameMetrics(samples: List<SingleFrameMetrics>): FrameClarityAnalysis {
        // Filter out near-black fade/title frames if brighter frames exist
        val informative = samples.filter { it.meanLuma > 14.0 }.ifEmpty { samples }
        val medianLap = medianOf(informative.map { it.laplacianVariance })
        val medianSobel = medianOf(informative.map { it.sobelEdgeEnergy })
        val medianNoise = medianOf(informative.map { it.noiseEstimate })

        return computeAnalysisFromMetrics(
            laplacianVariance = medianLap,
            sobelEdgeEnergy = medianSobel,
            noiseEstimate = medianNoise,
            framesSampled = samples.size
        )
    }

    private fun medianOf(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }
}
