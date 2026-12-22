package com.example.engine

import com.example.model.FrameInterpolationMode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Dense bidirectional motion vector field computed between two consecutive frames.
 * Vectors are expressed in normalized UV space:
 * - Forward flow `(fwdU, fwdV)` maps a pixel in `prev` to its location in `curr`.
 * - Backward flow `(bwdU, bwdV)` maps a pixel in `curr` to its location in `prev`.
 */
class OpticalFlowField(
    val gridWidth: Int,
    val gridHeight: Int,
    val fwdU: FloatArray,
    val fwdV: FloatArray,
    val bwdU: FloatArray,
    val bwdV: FloatArray,
    val confidence: FloatArray,
    val isSceneCut: Boolean,
    val meanAbsDiff: Float,
    val averageMotionMagnitudePx: Float
) {
    fun sampleBilinear(
        u: Float,
        v: Float,
        outSample: FloatArray
    ) {
        val maxX = (gridWidth - 1).coerceAtLeast(0)
        val maxY = (gridHeight - 1).coerceAtLeast(0)
        val fx = (u.coerceIn(0f, 1f) * maxX)
        val fy = (v.coerceIn(0f, 1f) * maxY)
        val x0 = floor(fx).toInt().coerceIn(0, maxX)
        val y0 = floor(fy).toInt().coerceIn(0, maxY)
        val x1 = (x0 + 1).coerceAtMost(maxX)
        val y1 = (y0 + 1).coerceAtMost(maxY)
        val dx = fx - x0
        val dy = fy - y0
        val invDx = 1f - dx
        val invDy = 1f - dy

        val i00 = y0 * gridWidth + x0
        val i10 = y0 * gridWidth + x1
        val i01 = y1 * gridWidth + x0
        val i11 = y1 * gridWidth + x1

        fun interp(arr: FloatArray): Float {
            val top = arr[i00] * invDx + arr[i10] * dx
            val bot = arr[i01] * invDx + arr[i11] * dx
            return top * invDy + bot * dy
        }

        outSample[0] = interp(fwdU)
        outSample[1] = interp(fwdV)
        outSample[2] = interp(bwdU)
        outSample[3] = interp(bwdV)
        outSample[4] = interp(confidence)
    }
}

/**
 * Pure-Kotlin, on-device coarse-to-fine bidirectional block-matching optical flow estimator
 * and motion-compensated frame synthesizer. Works identically on Android CPU/RAM export
 * pipelines and pure-JVM unit tests with zero native library dependencies.
 */
object OpticalFlowEstimator {

    const val STANDARD_GRID_WIDTH = 64
    const val STANDARD_GRID_HEIGHT = 36
    const val HQ_GRID_WIDTH = 80
    const val HQ_GRID_HEIGHT = 45
    private const val SCENE_CUT_EXTREME_MAD_THRESHOLD = 120f
    private const val SCENE_CUT_MAD_THRESHOLD = 75f
    private const val SCENE_CUT_MEAN_SHIFT_THRESHOLD = 38f
    private const val SCENE_CUT_COMBINED_MAD_THRESHOLD = 42f
    private const val SCENE_CUT_DIST_MEAN_THRESHOLD = 28f
    private const val SCENE_CUT_DIST_STD_THRESHOLD = 20f

    /**
     * Downsamples an ARGB frame to a grayscale luminance byte array (`0..255`).
     */
    fun extractLumaGrid(
        argbPixels: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        gridWidth: Int,
        gridHeight: Int
    ): FloatArray {
        val out = FloatArray(gridWidth * gridHeight)
        if (srcWidth <= 0 || srcHeight <= 0 || argbPixels.isEmpty()) return out
        val scaleX = srcWidth.toFloat() / gridWidth.toFloat()
        val scaleY = srcHeight.toFloat() / gridHeight.toFloat()
        for (gy in 0 until gridHeight) {
            val sy = ((gy + 0.5f) * scaleY).toInt().coerceIn(0, srcHeight - 1)
            val rowOff = sy * srcWidth
            val outOff = gy * gridWidth
            for (gx in 0 until gridWidth) {
                val sx = ((gx + 0.5f) * scaleX).toInt().coerceIn(0, srcWidth - 1)
                val c = argbPixels[rowOff + sx]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                out[outOff + gx] = r * 0.299f + g * 0.587f + b * 0.114f
            }
        }
        return out
    }

    /**
     * Estimates a smoothed bidirectional dense optical flow field from two grayscale luma grids.
     */
    fun estimateMotionField(
        prevLuma: FloatArray,
        currLuma: FloatArray,
        gridWidth: Int,
        gridHeight: Int,
        mode: FrameInterpolationMode = FrameInterpolationMode.OPTICAL_FLOW
    ): OpticalFlowField {
        val total = gridWidth * gridHeight
        val zero = { FloatArray(total) }
        if (total == 0 || prevLuma.size < total || currLuma.size < total) {
            return OpticalFlowField(
                gridWidth = gridWidth,
                gridHeight = gridHeight,
                fwdU = zero(),
                fwdV = zero(),
                bwdU = zero(),
                bwdV = zero(),
                confidence = FloatArray(total) { 1f },
                isSceneCut = false,
                meanAbsDiff = 0f,
                averageMotionMagnitudePx = 0f
            )
        }

        // 1. Scene-cut detection combining pixel-wise MAD with global luminance distribution
        //    (mean and standard deviation shift) so fast high-contrast panning is not misclassified.
        var sumDiff = 0f
        var sumPrev = 0f
        var sumCurr = 0f
        var sumPrevSq = 0f
        var sumCurrSq = 0f
        for (i in 0 until total) {
            val p = prevLuma[i]
            val c = currLuma[i]
            sumDiff += abs(c - p)
            sumPrev += p
            sumCurr += c
            sumPrevSq += p * p
            sumCurrSq += c * c
        }
        val invTotal = 1f / total.toFloat()
        val mad = sumDiff * invTotal
        val meanPrev = sumPrev * invTotal
        val meanCurr = sumCurr * invTotal
        val meanShift = abs(meanCurr - meanPrev)
        val stdPrev = sqrt((sumPrevSq * invTotal - meanPrev * meanPrev).coerceAtLeast(0f))
        val stdCurr = sqrt((sumCurrSq * invTotal - meanCurr * meanCurr).coerceAtLeast(0f))
        val stdShift = abs(stdCurr - stdPrev)
        val isCut = mad >= SCENE_CUT_EXTREME_MAD_THRESHOLD ||
            (mad >= SCENE_CUT_MAD_THRESHOLD && (meanShift >= SCENE_CUT_DIST_MEAN_THRESHOLD || stdShift >= SCENE_CUT_DIST_STD_THRESHOLD)) ||
            (meanShift >= SCENE_CUT_MEAN_SHIFT_THRESHOLD && mad >= SCENE_CUT_COMBINED_MAD_THRESHOLD)
        if (isCut) {
            return OpticalFlowField(
                gridWidth = gridWidth,
                gridHeight = gridHeight,
                fwdU = zero(),
                fwdV = zero(),
                bwdU = zero(),
                bwdV = zero(),
                confidence = zero(),
                isSceneCut = true,
                meanAbsDiff = mad,
                averageMotionMagnitudePx = 0f
            )
        }

        val isHq = mode == FrameInterpolationMode.OPTICAL_FLOW_HQ
        val coarseW = (gridWidth / 2).coerceAtLeast(8)
        val coarseH = (gridHeight / 2).coerceAtLeast(8)
        val prevCoarse = downsample2x(prevLuma, gridWidth, gridHeight, coarseW, coarseH)
        val currCoarse = downsample2x(currLuma, gridWidth, gridHeight, coarseW, coarseH)

        // 2. Coarse pyramid block matching (captures large fast motion cheaply)
        val coarseRadius = if (isHq) 4 else 3
        val coarseFwdX = FloatArray(coarseW * coarseH)
        val coarseFwdY = FloatArray(coarseW * coarseH)
        val coarseBwdX = FloatArray(coarseW * coarseH)
        val coarseBwdY = FloatArray(coarseW * coarseH)
        computeBlockFlow(
            src = prevCoarse,
            dst = currCoarse,
            w = coarseW,
            h = coarseH,
            radius = coarseRadius,
            halfPatch = 1,
            initDx = null,
            initDy = null,
            scaleInit = 1f,
            outDx = coarseFwdX,
            outDy = coarseFwdY
        )
        computeBlockFlow(
            src = currCoarse,
            dst = prevCoarse,
            w = coarseW,
            h = coarseH,
            radius = coarseRadius,
            halfPatch = 1,
            initDx = null,
            initDy = null,
            scaleInit = 1f,
            outDx = coarseBwdX,
            outDy = coarseBwdY
        )

        // 3. Fine refinement on full working grid initialized from coarse vectors
        val fineRadius = if (isHq) 3 else 2
        val rawFwdX = FloatArray(total)
        val rawFwdY = FloatArray(total)
        val rawBwdX = FloatArray(total)
        val rawBwdY = FloatArray(total)
        computeBlockFlow(
            src = prevLuma,
            dst = currLuma,
            w = gridWidth,
            h = gridHeight,
            radius = fineRadius,
            halfPatch = if (isHq) 2 else 1,
            initDx = coarseFwdX,
            initDy = coarseFwdY,
            initW = coarseW,
            initH = coarseH,
            scaleInit = gridWidth.toFloat() / coarseW.toFloat(),
            outDx = rawFwdX,
            outDy = rawFwdY
        )
        computeBlockFlow(
            src = currLuma,
            dst = prevLuma,
            w = gridWidth,
            h = gridHeight,
            radius = fineRadius,
            halfPatch = if (isHq) 2 else 1,
            initDx = coarseBwdX,
            initDy = coarseBwdY,
            initW = coarseW,
            initH = coarseH,
            scaleInit = gridWidth.toFloat() / coarseW.toFloat(),
            outDx = rawBwdX,
            outDy = rawBwdY
        )

        // 4. Spatial smoothing (3x3 box pass) so motion fields stay coherent across flat regions
        val smoothFwdX = smoothField3x3(rawFwdX, gridWidth, gridHeight)
        val smoothFwdY = smoothField3x3(rawFwdY, gridWidth, gridHeight)
        val smoothBwdX = smoothField3x3(rawBwdX, gridWidth, gridHeight)
        val smoothBwdY = smoothField3x3(rawBwdY, gridWidth, gridHeight)

        // 5. Forward-backward consistency confidence & UV normalization
        val fwdU = FloatArray(total)
        val fwdV = FloatArray(total)
        val bwdU = FloatArray(total)
        val bwdV = FloatArray(total)
        val conf = FloatArray(total)
        val invW = 1f / gridWidth.toFloat()
        val invH = 1f / gridHeight.toFloat()
        var motionSum = 0f

        for (i in 0 until total) {
            val fx = smoothFwdX[i]
            val fy = smoothFwdY[i]
            val bx = smoothBwdX[i]
            val by = smoothBwdY[i]
            fwdU[i] = fx * invW
            fwdV[i] = fy * invH
            bwdU[i] = bx * invW
            bwdV[i] = by * invH

            // Consistent motion obeys fwd ≈ -bwd; mismatch indicates occlusion/disocclusion
            val inconsistency = abs(fx + bx) + abs(fy + by)
            val fbConf = (1f - (inconsistency / 6.0f)).coerceIn(0f, 1f)
            conf[i] = if (isHq) fbConf * fbConf else 0.35f + 0.65f * fbConf
            motionSum += sqrt(fx * fx + fy * fy)
        }

        return OpticalFlowField(
            gridWidth = gridWidth,
            gridHeight = gridHeight,
            fwdU = fwdU,
            fwdV = fwdV,
            bwdU = bwdU,
            bwdV = bwdV,
            confidence = conf,
            isSceneCut = false,
            meanAbsDiff = mad,
            averageMotionMagnitudePx = motionSum / total.toFloat()
        )
    }

    /**
     * Synthesizes an intermediate ARGB frame at time `alpha ∈ [0, 1]` using bidirectional
     * motion-compensated warping with occlusion-aware blending (CPU single-threaded helper).
     */
    fun warpAndBlendFrames(
        prevPixels: IntArray,
        currPixels: IntArray,
        width: Int,
        height: Int,
        flow: OpticalFlowField,
        alpha: Float,
        dstPixels: IntArray
    ) {
        if (flow.isSceneCut) {
            val src = if (alpha < 0.5f) prevPixels else currPixels
            System.arraycopy(src, 0, dstPixels, 0, dstPixels.size.coerceAtMost(src.size))
            return
        }
        warpRows(
            prevPixels = prevPixels,
            currPixels = currPixels,
            width = width,
            height = height,
            flow = flow,
            alpha = alpha,
            dstPixels = dstPixels,
            rowStart = 0,
            rowEnd = height
        )
    }

    /**
     * Multi-threaded variant for high-resolution 2K/4K offline CPU/RAM export.
     */
    suspend fun warpAndBlendFramesParallel(
        prevPixels: IntArray,
        currPixels: IntArray,
        width: Int,
        height: Int,
        flow: OpticalFlowField,
        alpha: Float,
        dstPixels: IntArray,
        workerCount: Int,
        workerDispatcher: CoroutineDispatcher
    ) {
        if (flow.isSceneCut) {
            val src = if (alpha < 0.5f) prevPixels else currPixels
            System.arraycopy(src, 0, dstPixels, 0, dstPixels.size.coerceAtMost(src.size))
            return
        }
        val chunks = workerCount.coerceIn(1, 8).coerceAtMost(height.coerceAtLeast(1))
        coroutineScope {
            (0 until chunks).map { chunk ->
                async(workerDispatcher) {
                    val startY = (chunk * height) / chunks
                    val endY = ((chunk + 1) * height) / chunks
                    warpRows(
                        prevPixels = prevPixels,
                        currPixels = currPixels,
                        width = width,
                        height = height,
                        flow = flow,
                        alpha = alpha,
                        dstPixels = dstPixels,
                        rowStart = startY,
                        rowEnd = endY
                    )
                }
            }.awaitAll()
        }
    }

    private fun warpRows(
        prevPixels: IntArray,
        currPixels: IntArray,
        width: Int,
        height: Int,
        flow: OpticalFlowField,
        alpha: Float,
        dstPixels: IntArray,
        rowStart: Int,
        rowEnd: Int
    ) {
        val a = alpha.coerceIn(0f, 1f)
        val invA = 1f - a
        val maxX = (width - 1).coerceAtLeast(0)
        val maxY = (height - 1).coerceAtLeast(0)
        val sample = FloatArray(5)
        val invW = if (width > 1) 1f / (width - 1).toFloat() else 0f
        val invH = if (height > 1) 1f / (height - 1).toFloat() else 0f

        for (y in rowStart until rowEnd) {
            val v = y * invH
            val rowOff = y * width
            for (x in 0 until width) {
                val u = x * invW
                flow.sampleBilinear(u, v, sample)

                val conf = sample[4].coerceIn(0f, 1f)
                // Dampen warping gently in occluded/inconsistent regions to suppress tearing
                val fwdX = sample[0] * width * a * conf
                val fwdY = sample[1] * height * a * conf
                val bwdX = sample[2] * width * invA * conf
                val bwdY = sample[3] * height * invA * conf

                val prevArg = sampleBilinearArgb(
                    pixels = prevPixels,
                    width = width,
                    height = height,
                    maxX = maxX,
                    maxY = maxY,
                    fx = x - fwdX,
                    fy = y - fwdY
                )
                val currArg = sampleBilinearArgb(
                    pixels = currPixels,
                    width = width,
                    height = height,
                    maxX = maxX,
                    maxY = maxY,
                    fx = x - bwdX,
                    fy = y - bwdY
                )

                val pr = (prevArg shr 16) and 0xFF
                val pg = (prevArg shr 8) and 0xFF
                val pb = prevArg and 0xFF
                val cr = (currArg shr 16) and 0xFF
                val cg = (currArg shr 8) and 0xFF
                val cb = currArg and 0xFF

                // Photometric fallback toward closer frame if warped samples disagree strongly
                val diff = (abs(pr - cr) + abs(pg - cg) + abs(pb - cb)) / 765f
                val effectiveAlpha = if (diff > 0.24f) {
                    val pull = ((diff - 0.24f) / 0.35f).coerceIn(0f, 1f)
                    val nearest = if (a < 0.5f) 0f else 1f
                    a * (1f - pull) + nearest * pull
                } else {
                    a
                }
                val invEff = 1f - effectiveAlpha

                val r = (pr * invEff + cr * effectiveAlpha).roundToInt().coerceIn(0, 255)
                val g = (pg * invEff + cg * effectiveAlpha).roundToInt().coerceIn(0, 255)
                val b = (pb * invEff + cb * effectiveAlpha).roundToInt().coerceIn(0, 255)
                dstPixels[rowOff + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    private fun sampleBilinearArgb(
        pixels: IntArray,
        width: Int,
        height: Int,
        maxX: Int,
        maxY: Int,
        fx: Float,
        fy: Float
    ): Int {
        val cx = fx.coerceIn(0f, maxX.toFloat())
        val cy = fy.coerceIn(0f, maxY.toFloat())
        val x0 = floor(cx).toInt().coerceIn(0, maxX)
        val y0 = floor(cy).toInt().coerceIn(0, maxY)
        val x1 = (x0 + 1).coerceAtMost(maxX)
        val y1 = (y0 + 1).coerceAtMost(maxY)
        val dx = cx - x0
        val dy = cy - y0
        val invDx = 1f - dx
        val invDy = 1f - dy

        val row0 = y0 * width
        val row1 = y1 * width
        val p00 = pixels[row0 + x0]
        val p10 = pixels[row0 + x1]
        val p01 = pixels[row1 + x0]
        val p11 = pixels[row1 + x1]

        val w00 = invDx * invDy
        val w10 = dx * invDy
        val w01 = invDx * dy
        val w11 = dx * dy

        val r = (((p00 shr 16) and 0xFF) * w00 + ((p10 shr 16) and 0xFF) * w10 +
            ((p01 shr 16) and 0xFF) * w01 + ((p11 shr 16) and 0xFF) * w11).roundToInt().coerceIn(0, 255)
        val g = (((p00 shr 8) and 0xFF) * w00 + ((p10 shr 8) and 0xFF) * w10 +
            ((p01 shr 8) and 0xFF) * w01 + ((p11 shr 8) and 0xFF) * w11).roundToInt().coerceIn(0, 255)
        val b = ((p00 and 0xFF) * w00 + (p10 and 0xFF) * w10 +
            (p01 and 0xFF) * w01 + (p11 and 0xFF) * w11).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun downsample2x(
        src: FloatArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int
    ): FloatArray {
        val dst = FloatArray(dstW * dstH)
        val sxScale = srcW.toFloat() / dstW.toFloat()
        val syScale = srcH.toFloat() / dstH.toFloat()
        for (y in 0 until dstH) {
            val y0 = (y * syScale).toInt().coerceIn(0, srcH - 1)
            val y1 = (y0 + 1).coerceAtMost(srcH - 1)
            for (x in 0 until dstW) {
                val x0 = (x * sxScale).toInt().coerceIn(0, srcW - 1)
                val x1 = (x0 + 1).coerceAtMost(srcW - 1)
                dst[y * dstW + x] = (src[y0 * srcW + x0] + src[y0 * srcW + x1] +
                    src[y1 * srcW + x0] + src[y1 * srcW + x1]) * 0.25f
            }
        }
        return dst
    }

    private fun computeBlockFlow(
        src: FloatArray,
        dst: FloatArray,
        w: Int,
        h: Int,
        radius: Int,
        halfPatch: Int,
        initDx: FloatArray?,
        initDy: FloatArray?,
        initW: Int = w,
        initH: Int = h,
        scaleInit: Float = 1f,
        outDx: FloatArray,
        outDy: FloatArray
    ) {
        for (y in 0 until h) {
            for (x in 0 until w) {
                var baseDx = 0
                var baseDy = 0
                if (initDx != null && initDy != null) {
                    val ix = ((x * initW) / w).coerceIn(0, initW - 1)
                    val iy = ((y * initH) / h).coerceIn(0, initH - 1)
                    val iIdx = iy * initW + ix
                    baseDx = (initDx[iIdx] * scaleInit).roundToInt()
                    baseDy = (initDy[iIdx] * scaleInit).roundToInt()
                }

                var bestSad = Float.MAX_VALUE
                var bestDx = baseDx
                var bestDy = baseDy

                for (dyOff in -radius..radius) {
                    val dy = baseDy + dyOff
                    for (dxOff in -radius..radius) {
                        val dx = baseDx + dxOff
                        var sad = 0f
                        for (py in -halfPatch..halfPatch) {
                            val sy = (y + py).coerceIn(0, h - 1)
                            val ty = (y + dy + py).coerceIn(0, h - 1)
                            val sRow = sy * w
                            val tRow = ty * w
                            for (px in -halfPatch..halfPatch) {
                                val sx = (x + px).coerceIn(0, w - 1)
                                val tx = (x + dx + px).coerceIn(0, w - 1)
                                sad += abs(src[sRow + sx] - dst[tRow + tx])
                            }
                        }
                        // Tiny L1 regularization prefers zero/smaller motion on uniform flat regions
                        val penalty = (abs(dx) + abs(dy)) * 0.35f
                        val score = sad + penalty
                        if (score < bestSad) {
                            bestSad = score
                            bestDx = dx
                            bestDy = dy
                        }
                    }
                }
                val idx = y * w + x
                outDx[idx] = bestDx.toFloat()
                outDy[idx] = bestDy.toFloat()
            }
        }
    }

    private fun smoothField3x3(field: FloatArray, w: Int, h: Int): FloatArray {
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val y0 = (y - 1).coerceAtLeast(0)
            val y2 = (y + 1).coerceAtMost(h - 1)
            for (x in 0 until w) {
                val x0 = (x - 1).coerceAtLeast(0)
                val x2 = (x + 1).coerceAtMost(w - 1)
                val center = field[y * w + x] * 4f
                val sum = center +
                    field[y * w + x0] + field[y * w + x2] +
                    field[y0 * w + x] + field[y2 * w + x] +
                    field[y0 * w + x0] * 0.5f + field[y0 * w + x2] * 0.5f +
                    field[y2 * w + x0] * 0.5f + field[y2 * w + x2] * 0.5f
                out[y * w + x] = sum / 10f
            }
        }
        return out
    }
}
