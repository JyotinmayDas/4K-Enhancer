package com.example.engine

import android.graphics.Bitmap
import com.example.model.CinemaLutEngine
import com.example.model.EnhancementConfig
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Exposure & color balance telemetry extracted alongside the real-time RGB histogram
 * and luma waveform monitor for a graded video frame.
 */
data class VideoScopeData(
    val redBins: FloatArray,
    val greenBins: FloatArray,
    val blueBins: FloatArray,
    val lumaBins: FloatArray,
    val waveformColumns: Int,
    val waveformRows: Int,
    /** Row-major [col * waveformRows + row] normalized intensity in 0f..1f (row 0 = 0 IRE, last = 100 IRE). */
    val waveformIntensities: FloatArray,
    val averageIre: Int,
    val dynamicRangeIre: Int,
    val shadowClipPercent: Float,
    val highlightClipPercent: Float,
    val sampleCount: Int
) {
    val exposureStatusLabel: String
        get() = when {
            highlightClipPercent >= 3.0f && shadowClipPercent >= 3.0f -> "Clips High & Low"
            highlightClipPercent >= 3.0f -> "Highlights Clipped"
            shadowClipPercent >= 3.0f -> "Shadows Crushed"
            averageIre < 22 -> "Underexposed"
            averageIre > 78 -> "Overexposed"
            else -> "Balanced Exposure"
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VideoScopeData) return false
        return waveformColumns == other.waveformColumns &&
            waveformRows == other.waveformRows &&
            averageIre == other.averageIre &&
            dynamicRangeIre == other.dynamicRangeIre &&
            shadowClipPercent == other.shadowClipPercent &&
            highlightClipPercent == other.highlightClipPercent &&
            sampleCount == other.sampleCount &&
            redBins.contentEquals(other.redBins) &&
            greenBins.contentEquals(other.greenBins) &&
            blueBins.contentEquals(other.blueBins) &&
            lumaBins.contentEquals(other.lumaBins) &&
            waveformIntensities.contentEquals(other.waveformIntensities)
    }

    override fun hashCode(): Int {
        var result = redBins.contentHashCode()
        result = 31 * result + greenBins.contentHashCode()
        result = 31 * result + blueBins.contentHashCode()
        result = 31 * result + lumaBins.contentHashCode()
        result = 31 * result + waveformColumns
        result = 31 * result + waveformRows
        result = 31 * result + waveformIntensities.contentHashCode()
        result = 31 * result + averageIre
        result = 31 * result + dynamicRangeIre
        result = 31 * result + shadowClipPercent.hashCode()
        result = 31 * result + highlightClipPercent.hashCode()
        result = 31 * result + sampleCount
        return result
    }
}

/**
 * Pure-Kotlin & Android Bitmap pixel analyzer generating real-time Rec.709 Luma Waveform
 * and RGB Histogram scopes matching UltraEnhanceGlEffect's color grading pipeline.
 */
object ColorScopeAnalyzer {
    const val HISTOGRAM_BINS = 64
    const val WAVEFORM_COLS = 96
    const val WAVEFORM_ROWS = 48
    const val SCOPE_SAMPLE_WIDTH = 128
    const val SCOPE_SAMPLE_HEIGHT = 72

    /**
     * Extracts a cropped, orientation-matched downsampled ARGB grid from [bitmap]
     * so repeated live slider updates never re-scan full HD bitmaps on every tick.
     */
    fun extractSampleGrid(
        bitmap: Bitmap,
        config: EnhancementConfig,
        targetWidth: Int = SCOPE_SAMPLE_WIDTH,
        targetHeight: Int = SCOPE_SAMPLE_HEIGHT
    ): Triple<IntArray, Int, Int>? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null

        val crop = config.cropRect
        val cropX = (crop.left * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1)
        val cropY = (crop.top * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1)
        val cropW = (crop.widthFraction * bitmap.width).roundToInt().coerceIn(1, bitmap.width - cropX)
        val cropH = (crop.heightFraction * bitmap.height).roundToInt().coerceIn(1, bitmap.height - cropY)

        val normRot = ((config.rotationDegrees % 360) + 360) % 360
        val outW = targetWidth.coerceIn(16, 256)
        val outH = targetHeight.coerceIn(16, 256)
        val pixels = IntArray(outW * outH)

        val srcPixels = IntArray(cropW * cropH)
        bitmap.getPixels(srcPixels, 0, cropW, cropX, cropY, cropW, cropH)

        for (oy in 0 until outH) {
            val ny = oy.toFloat() / (outH - 1).coerceAtLeast(1)
            for (ox in 0 until outW) {
                val nx = ox.toFloat() / (outW - 1).coerceAtLeast(1)

                // Map visual screen coordinates back through flip & rotation to source crop coords
                val fx = if (config.flipHorizontal) 1f - nx else nx
                val fy = if (config.flipVertical) 1f - ny else ny
                val (sxNorm, syNorm) = when (normRot) {
                    90 -> fy to (1f - fx)
                    180 -> (1f - fx) to (1f - fy)
                    270 -> (1f - fy) to fx
                    else -> fx to fy
                }

                val sx = (sxNorm * (cropW - 1)).roundToInt().coerceIn(0, cropW - 1)
                val sy = (syNorm * (cropH - 1)).roundToInt().coerceIn(0, cropH - 1)
                pixels[oy * outW + ox] = srcPixels[sy * cropW + sx]
            }
        }
        return Triple(pixels, outW, outH)
    }

    /**
     * Evaluates the active [config] (Brightness, Contrast, Saturation, Warmth, Cinema LUT & Intensity)
     * across [sourcePixels] and builds a real-time RGB histogram, Rec.709 luma waveform,
     * and exposure clipping telemetry.
     */
    fun analyzePixels(
        sourcePixels: IntArray,
        width: Int,
        height: Int,
        config: EnhancementConfig,
        applyGrading: Boolean = true,
        histogramBins: Int = HISTOGRAM_BINS,
        waveformCols: Int = WAVEFORM_COLS,
        waveformRows: Int = WAVEFORM_ROWS
    ): VideoScopeData {
        if (sourcePixels.isEmpty() || width <= 0 || height <= 0) {
            return emptyScopeData(histogramBins, waveformCols, waveformRows)
        }

        val rCounts = IntArray(histogramBins)
        val gCounts = IntArray(histogramBins)
        val bCounts = IntArray(histogramBins)
        val yCounts = IntArray(histogramBins)
        val luma256Counts = IntArray(256)
        val wfGrid = IntArray(waveformCols * waveformRows)

        val brightness = if (applyGrading) config.effectiveBrightness else 0f
        val contrast = if (applyGrading) config.effectiveContrast else 1f
        val saturation = if (applyGrading) config.effectiveSaturation else 1f
        val warmth = if (applyGrading) config.effectiveWarmth else 0f
        val lutActive = applyGrading && config.isLutActive
        val lutParams = config.activeLutParams
        val cubeLut = if (lutActive) config.activeCubeLut else null
        val lutIntensity = if (applyGrading) config.effectiveLutIntensity else 0f
        val lutOut = FloatArray(3)

        var lumaSum = 0.0
        var crushedCount = 0
        var clippedCount = 0
        val totalSamples = width * height

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                val c = sourcePixels[rowOffset + x]
                var r = ((c shr 16) and 0xFF) / 255f
                var g = ((c shr 8) and 0xFF) / 255f
                var b = (c and 0xFF) / 255f

                if (applyGrading) {
                    r = (r + brightness - 0.5f) * contrast + 0.5f
                    g = (g + brightness - 0.5f) * contrast + 0.5f
                    b = (b + brightness - 0.5f) * contrast + 0.5f
                    val lumaPre = r * 0.2126f + g * 0.7152f + b * 0.0722f
                    r = (lumaPre + (r - lumaPre) * saturation + warmth * 0.16f).coerceIn(0f, 1f)
                    g = (lumaPre + (g - lumaPre) * saturation + warmth * 0.03f).coerceIn(0f, 1f)
                    b = (lumaPre + (b - lumaPre) * saturation - warmth * 0.16f).coerceIn(0f, 1f)

                    if (lutActive) {
                        if (cubeLut != null) {
                            cubeLut.applyToRgb(r, g, b, lutIntensity, lutOut)
                        } else {
                            CinemaLutEngine.applyLutToRgb(r, g, b, lutParams, lutIntensity, lutOut)
                        }
                        r = lutOut[0]
                        g = lutOut[1]
                        b = lutOut[2]
                    }
                }

                val luma = (r * 0.2126f + g * 0.7152f + b * 0.0722f).coerceIn(0f, 1f)
                lumaSum += luma

                val rBin = (r * (histogramBins - 1)).roundToInt().coerceIn(0, histogramBins - 1)
                val gBin = (g * (histogramBins - 1)).roundToInt().coerceIn(0, histogramBins - 1)
                val bBin = (b * (histogramBins - 1)).roundToInt().coerceIn(0, histogramBins - 1)
                val yBin = (luma * (histogramBins - 1)).roundToInt().coerceIn(0, histogramBins - 1)

                rCounts[rBin]++
                gCounts[gBin]++
                bCounts[bBin]++
                yCounts[yBin]++

                val luma256 = (luma * 255f).roundToInt().coerceIn(0, 255)
                luma256Counts[luma256]++
                if (luma256 <= 5) crushedCount++
                if (luma256 >= 250) clippedCount++

                val wfCol = if (width <= 1) 0 else ((x * (waveformCols - 1)) / (width - 1)).coerceIn(0, waveformCols - 1)
                val wfRow = (luma * (waveformRows - 1)).roundToInt().coerceIn(0, waveformRows - 1)
                wfGrid[wfCol * waveformRows + wfRow]++
            }
        }

        // Smooth histogram peaks with a gentle [0.2, 0.6, 0.2] kernel so curves read cleanly
        val rSmooth = smoothBins(rCounts)
        val gSmooth = smoothBins(gCounts)
        val bSmooth = smoothBins(bCounts)
        val ySmooth = smoothBins(yCounts)

        // Shared RGB scale keeps channel proportions authentic when warmth/LUT shifts balance;
        // exclude extreme edge bins (0 and last) from ceiling normalization if clipped spikes dominate.
        val sharedPeak = computeRobustPeak(rSmooth, gSmooth, bSmooth, ySmooth)
        val rNorm = FloatArray(histogramBins) { i -> (rSmooth[i] / sharedPeak).coerceIn(0f, 1f) }
        val gNorm = FloatArray(histogramBins) { i -> (gSmooth[i] / sharedPeak).coerceIn(0f, 1f) }
        val bNorm = FloatArray(histogramBins) { i -> (bSmooth[i] / sharedPeak).coerceIn(0f, 1f) }
        val yNorm = FloatArray(histogramBins) { i -> (ySmooth[i] / sharedPeak).coerceIn(0f, 1f) }

        // Normalize waveform trace density with a square-root phosphor curve
        var maxWfCell = 1
        for (count in wfGrid) {
            if (count > maxWfCell) maxWfCell = count
        }
        val wfNorm = FloatArray(wfGrid.size) { idx ->
            val ratio = wfGrid[idx].toFloat() / maxWfCell.toFloat()
            sqrt(ratio.coerceIn(0f, 1f))
        }

        // Compute 5th and 95th percentile IRE for dynamic range readout
        val p5 = percentileLuma256(luma256Counts, totalSamples, 0.05)
        val p95 = percentileLuma256(luma256Counts, totalSamples, 0.95)
        val avgIre = ((lumaSum / totalSamples.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        val dynamicRange = (((p95 - p5) / 255.0) * 100.0).roundToInt().coerceIn(0, 100)

        return VideoScopeData(
            redBins = rNorm,
            greenBins = gNorm,
            blueBins = bNorm,
            lumaBins = yNorm,
            waveformColumns = waveformCols,
            waveformRows = waveformRows,
            waveformIntensities = wfNorm,
            averageIre = avgIre,
            dynamicRangeIre = dynamicRange,
            shadowClipPercent = (crushedCount * 100f / totalSamples.toFloat()).coerceIn(0f, 100f),
            highlightClipPercent = (clippedCount * 100f / totalSamples.toFloat()).coerceIn(0f, 100f),
            sampleCount = totalSamples
        )
    }

    private fun smoothBins(counts: IntArray): FloatArray {
        val n = counts.size
        val out = FloatArray(n)
        for (i in 0 until n) {
            val left = counts[(i - 1).coerceAtLeast(0)].toFloat()
            val center = counts[i].toFloat()
            val right = counts[(i + 1).coerceAtMost(n - 1)].toFloat()
            out[i] = left * 0.2f + center * 0.6f + right * 0.2f
        }
        return out
    }

    private fun computeRobustPeak(vararg arrays: FloatArray): Float {
        var interiorPeak = 1f
        var edgePeak = 1f
        for (arr in arrays) {
            for (i in arr.indices) {
                val v = arr[i]
                if (i in 1 until (arr.size - 1)) {
                    if (v > interiorPeak) interiorPeak = v
                } else {
                    if (v > edgePeak) edgePeak = v
                }
            }
        }
        // Prevent a 100% clipped edge spike from flattening midtone detail completely
        return if (interiorPeak > 1f) {
            minOf(maxOf(interiorPeak * 1.05f, 1f), maxOf(interiorPeak * 1.8f, edgePeak))
        } else {
            edgePeak.coerceAtLeast(1f)
        }
    }

    private fun percentileLuma256(counts256: IntArray, total: Int, fraction: Double): Int {
        val target = (total * fraction).roundToInt().coerceIn(1, total)
        var acc = 0
        for (i in 0..255) {
            acc += counts256[i]
            if (acc >= target) return i
        }
        return 255
    }

    fun emptyScopeData(
        histogramBins: Int = HISTOGRAM_BINS,
        waveformCols: Int = WAVEFORM_COLS,
        waveformRows: Int = WAVEFORM_ROWS
    ): VideoScopeData = VideoScopeData(
        redBins = FloatArray(histogramBins),
        greenBins = FloatArray(histogramBins),
        blueBins = FloatArray(histogramBins),
        lumaBins = FloatArray(histogramBins),
        waveformColumns = waveformCols,
        waveformRows = waveformRows,
        waveformIntensities = FloatArray(waveformCols * waveformRows),
        averageIre = 0,
        dynamicRangeIre = 0,
        shadowClipPercent = 0f,
        highlightClipPercent = 0f,
        sampleCount = 0
    )
}
