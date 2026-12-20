package com.example.engine

import com.example.model.StabilizationMode
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Per-frame sub-pixel UV compensation and instantaneous motion blur vector calculated
 * by the block-matching motion estimator.
 *
 * [offsetU], [offsetV]: Normalized OpenGL UV translation applied when stabilizing the source frame.
 * [zoomScale]: Subtle center zoom (<= 1.0) matching [maxShiftFraction] to hide edge borders.
 * [motionDirU], [motionDirV]: Unit direction vector of frame-to-frame handheld motion smear.
 * [motionMagnitude]: Normalized motion blur intensity in [0f..1f] scaling directional de-blur radius.
 */
data class DeshakeTransform(
    val offsetU: Float = 0f,
    val offsetV: Float = 0f,
    val zoomScale: Float = 1f,
    val motionDirU: Float = 1f,
    val motionDirV: Float = 0f,
    val motionMagnitude: Float = 0f
)

/**
 * FFmpeg 'deshake'-inspired block-matching video stabilization & motion-blur vector estimator.
 *
 * Mirrors the core stages of FFmpeg's `vf_deshake`:
 * 1. Divides a compact grayscale luma grid (default 96x54) into textured inner macroblocks,
 *    skipping low-contrast flat blocks (e.g. uniform sky/walls) so noise does not corrupt tracking.
 * 2. Computes per-block integer displacement via hierarchical coarse-to-fine SAD (Sum of Absolute
 *    Differences) search, plus quadratic sub-pixel refinement around the best match.
 * 3. Uses median vector consensus across all valid blocks to reject moving foreground objects.
 * 4. Separates intentional smooth camera pans from high-frequency handheld jitter using an
 *    exponentially smoothed trajectory filter with scene-cut guard and edge-safe clamping,
 *    and exposes the instantaneous smear direction & magnitude for GPU directional de-blurring.
 */
class DeshakeMotionEstimator(
    private val mode: StabilizationMode,
    private val trackMotionForDeblur: Boolean = false,
    val gridWidth: Int = DEFAULT_GRID_WIDTH,
    val gridHeight: Int = DEFAULT_GRID_HEIGHT
) {
    private var prevLuma: ByteArray? = null
    private var cumU: Float = 0f
    private var cumV: Float = 0f
    private var smoothU: Float = 0f
    private var smoothV: Float = 0f
    private var lastMotionDirU: Float = 1f
    private var lastMotionDirV: Float = 0f
    private var smoothedMotionMag: Float = 0f
    private var hasInitialized = false

    private val blockDxList = FloatArray(MAX_BLOCKS)
    private val blockDyList = FloatArray(MAX_BLOCKS)

    fun reset() {
        prevLuma = null
        cumU = 0f
        cumV = 0f
        smoothU = 0f
        smoothV = 0f
        lastMotionDirU = 1f
        lastMotionDirV = 0f
        smoothedMotionMag = 0f
        hasInitialized = false
    }

    /**
     * Converts an RGBA byte buffer (size >= gridWidth * gridHeight * 4) into a compact luma frame
     * and returns the stabilized UV transform and motion-blur vector for the current frame.
     */
    fun processRgbaFrame(rgbaBytes: ByteArray): DeshakeTransform {
        val pixelCount = gridWidth * gridHeight
        val luma = ByteArray(pixelCount)
        var srcIdx = 0
        for (i in 0 until pixelCount) {
            if (srcIdx + 2 >= rgbaBytes.size) break
            val r = rgbaBytes[srcIdx].toInt() and 0xFF
            val g = rgbaBytes[srcIdx + 1].toInt() and 0xFF
            val b = rgbaBytes[srcIdx + 2].toInt() and 0xFF
            // Rec.709 integer luma approximation
            luma[i] = ((54 * r + 183 * g + 19 * b) shr 8).toByte()
            srcIdx += 4
        }
        return processLumaFrame(luma)
    }

    /**
     * Processes a single grayscale luma frame (length == gridWidth * gridHeight, row 0 = bottom in GL)
     * and returns the border-safe stabilization UV offset, zoom scale, and directional motion blur vector.
     */
    fun processLumaFrame(currentLuma: ByteArray): DeshakeTransform {
        val shouldEstimate = mode != StabilizationMode.OFF || trackMotionForDeblur
        if (!shouldEstimate || currentLuma.size < gridWidth * gridHeight) {
            return DeshakeTransform()
        }

        val previous = prevLuma
        if (previous == null || !hasInitialized) {
            prevLuma = currentLuma.copyOf()
            hasInitialized = true
            return DeshakeTransform(
                offsetU = 0f,
                offsetV = 0f,
                zoomScale = mode.cropZoomScale,
                motionDirU = 1f,
                motionDirV = 0f,
                motionMagnitude = 0f
            )
        }

        val motion = estimateGlobalMotion(previous, currentLuma)
        prevLuma = currentLuma.copyOf()

        if (motion.isSceneCut) {
            // Hard scene cut or excessive blur: smoothly re-anchor trajectory without jumping
            cumU = 0f
            cumV = 0f
            smoothU = 0f
            smoothV = 0f
            smoothedMotionMag *= 0.4f
            return DeshakeTransform(
                offsetU = 0f,
                offsetV = 0f,
                zoomScale = mode.cropZoomScale,
                motionDirU = lastMotionDirU,
                motionDirV = lastMotionDirV,
                motionMagnitude = smoothedMotionMag
            )
        }

        // Compute directional motion-blur vector & normalized speed magnitude for GPU de-blurring
        val speedPx = hypot(motion.dxPixels.toDouble(), motion.dyPixels.toDouble()).toFloat()
        if (speedPx >= 0.35f) {
            lastMotionDirU = motion.dxPixels / speedPx
            lastMotionDirV = motion.dyPixels / speedPx
        }
        val instantMag = ((speedPx - 0.25f) / 4.25f).coerceIn(0f, 1f)
        // Fast attack on sudden handheld shake, smooth decay to avoid flicker
        val magAlpha = if (instantMag > smoothedMotionMag) 0.55f else 0.25f
        smoothedMotionMag += magAlpha * (instantMag - smoothedMotionMag)

        if (mode == StabilizationMode.OFF) {
            return DeshakeTransform(
                offsetU = 0f,
                offsetV = 0f,
                zoomScale = 1f,
                motionDirU = lastMotionDirU,
                motionDirV = lastMotionDirV,
                motionMagnitude = smoothedMotionMag
            )
        }

        val du = motion.dxPixels / gridWidth.toFloat()
        val dv = motion.dyPixels / gridHeight.toFloat()

        // Accumulate raw content trajectory & low-pass smoothed trajectory
        cumU += du
        cumV += dv

        val alpha = mode.smoothingAlpha
        smoothU += alpha * (cumU - smoothU)
        smoothV += alpha * (cumV - smoothV)

        // Jitter correction moves sampled UV back toward the smoothed trajectory
        val maxShift = mode.maxShiftFraction
        val rawOffsetU = cumU - smoothU
        val rawOffsetV = cumV - smoothV
        val clampedU = rawOffsetU.coerceIn(-maxShift, maxShift)
        val clampedV = rawOffsetV.coerceIn(-maxShift, maxShift)

        // Prevent unbounded drift between raw & smooth during long sustained pans
        if (abs(rawOffsetU) > maxShift) {
            smoothU = cumU - clampedU
        }
        if (abs(rawOffsetV) > maxShift) {
            smoothV = cumV - clampedV
        }

        return DeshakeTransform(
            offsetU = clampedU,
            offsetV = clampedV,
            zoomScale = mode.cropZoomScale,
            motionDirU = lastMotionDirU,
            motionDirV = lastMotionDirV,
            motionMagnitude = smoothedMotionMag
        )
    }

    internal data class MotionEstimate(
        val dxPixels: Float,
        val dyPixels: Float,
        val validBlocks: Int,
        val isSceneCut: Boolean
    )

    internal fun estimateGlobalMotion(prev: ByteArray, curr: ByteArray): MotionEstimate {
        val blockSize = BLOCK_SIZE
        val searchX = SEARCH_RANGE_X
        val searchY = SEARCH_RANGE_Y

        val minX = searchX + 2
        val maxX = gridWidth - searchX - blockSize - 2
        val minY = searchY + 2
        val maxY = gridHeight - searchY - blockSize - 2
        if (maxX <= minX || maxY <= minY) {
            return MotionEstimate(0f, 0f, 0, isSceneCut = false)
        }

        val cols = 6
        val rows = 4
        val stepX = ((maxX - minX) / (cols - 1).coerceAtLeast(1)).coerceAtLeast(blockSize)
        val stepY = ((maxY - minY) / (rows - 1).coerceAtLeast(1)).coerceAtLeast(blockSize)

        var validCount = 0
        var totalBestSad = 0L

        var by = minY
        while (by <= maxY && validCount < MAX_BLOCKS) {
            var bx = minX
            while (bx <= maxX && validCount < MAX_BLOCKS) {
                if (hasSufficientContrast(prev, bx, by, blockSize)) {
                    // 1. Coarse search (step 2) across [-searchX..searchX] x [-searchY..searchY]
                    var bestDx = 0
                    var bestDy = 0
                    var bestSad = Long.MAX_VALUE

                    var dy = -searchY
                    while (dy <= searchY) {
                        var dx = -searchX
                        while (dx <= searchX) {
                            val sad = computeBlockSad(prev, curr, bx, by, dx, dy, blockSize)
                            if (sad < bestSad) {
                                bestSad = sad
                                bestDx = dx
                                bestDy = dy
                            }
                            dx += 2
                        }
                        dy += 2
                    }

                    // 2. Fine 1-pixel refinement around coarse minimum
                    val coarseDx = bestDx
                    val coarseDy = bestDy
                    for (dyFine in (coarseDy - 1).coerceAtLeast(-searchY)..(coarseDy + 1).coerceAtMost(searchY)) {
                        for (dxFine in (coarseDx - 1).coerceAtLeast(-searchX)..(coarseDx + 1).coerceAtMost(searchX)) {
                            val sad = computeBlockSad(prev, curr, bx, by, dxFine, dyFine, blockSize)
                            if (sad < bestSad) {
                                bestSad = sad
                                bestDx = dxFine
                                bestDy = dyFine
                            }
                        }
                    }

                    // 3. Parabolic sub-pixel interpolation for smooth sub-pixel stabilization
                    val subDx = refineSubpixel(
                        leftSad = if (bestDx > -searchX) computeBlockSad(prev, curr, bx, by, bestDx - 1, bestDy, blockSize) else bestSad,
                        centerSad = bestSad,
                        rightSad = if (bestDx < searchX) computeBlockSad(prev, curr, bx, by, bestDx + 1, bestDy, blockSize) else bestSad
                    )
                    val subDy = refineSubpixel(
                        leftSad = if (bestDy > -searchY) computeBlockSad(prev, curr, bx, by, bestDx, bestDy - 1, blockSize) else bestSad,
                        centerSad = bestSad,
                        rightSad = if (bestDy < searchY) computeBlockSad(prev, curr, bx, by, bestDx, bestDy + 1, blockSize) else bestSad
                    )

                    blockDxList[validCount] = bestDx + subDx
                    blockDyList[validCount] = bestDy + subDy
                    totalBestSad += bestSad
                    validCount++
                }
                bx += stepX
            }
            by += stepY
        }

        if (validCount < 3) {
            return MotionEstimate(0f, 0f, validCount, isSceneCut = false)
        }

        val avgSadPerPixel = totalBestSad.toFloat() / (validCount * blockSize * blockSize).toFloat()
        if (avgSadPerPixel > SCENE_CUT_SAD_THRESHOLD) {
            return MotionEstimate(0f, 0f, validCount, isSceneCut = true)
        }

        val medianDx = computeMedian(blockDxList, validCount)
        val medianDy = computeMedian(blockDyList, validCount)
        return MotionEstimate(
            dxPixels = medianDx,
            dyPixels = medianDy,
            validBlocks = validCount,
            isSceneCut = false
        )
    }

    private fun hasSufficientContrast(luma: ByteArray, bx: Int, by: Int, blockSize: Int): Boolean {
        var minVal = 255
        var maxVal = 0
        for (y in 0 until blockSize step 2) {
            val rowOffset = (by + y) * gridWidth + bx
            for (x in 0 until blockSize step 2) {
                val v = luma[rowOffset + x].toInt() and 0xFF
                if (v < minVal) minVal = v
                if (v > maxVal) maxVal = v
            }
        }
        return (maxVal - minVal) >= MIN_BLOCK_CONTRAST
    }

    private fun computeBlockSad(
        prev: ByteArray,
        curr: ByteArray,
        bx: Int,
        by: Int,
        dx: Int,
        dy: Int,
        blockSize: Int
    ): Long {
        var sad = 0L
        for (y in 0 until blockSize) {
            val prevRow = (by + y) * gridWidth + bx
            val currRow = (by + y + dy) * gridWidth + (bx + dx)
            for (x in 0 until blockSize) {
                val p = prev[prevRow + x].toInt() and 0xFF
                val c = curr[currRow + x].toInt() and 0xFF
                sad += abs(p - c)
            }
        }
        return sad
    }

    private fun refineSubpixel(leftSad: Long, centerSad: Long, rightSad: Long): Float {
        val denom = 2.0 * (leftSad - 2.0 * centerSad + rightSad)
        if (denom <= 1e-3) return 0f
        val delta = (leftSad - rightSad) / denom
        return delta.toFloat().coerceIn(-0.5f, 0.5f)
    }

    private fun computeMedian(values: FloatArray, count: Int): Float {
        val slice = values.copyOf(count)
        slice.sort()
        val mid = count / 2
        return if (count % 2 == 1) {
            slice[mid]
        } else {
            (slice[mid - 1] + slice[mid]) * 0.5f
        }
    }

    companion object {
        const val DEFAULT_GRID_WIDTH = 96
        const val DEFAULT_GRID_HEIGHT = 54
        private const val BLOCK_SIZE = 8
        private const val SEARCH_RANGE_X = 8
        private const val SEARCH_RANGE_Y = 6
        private const val MIN_BLOCK_CONTRAST = 16
        private const val SCENE_CUT_SAD_THRESHOLD = 46f
        private const val MAX_BLOCKS = 32
    }
}
