package com.example.ui.components

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Orientation of the interactive Before/After split-screen divider.
 */
enum class SplitOrientation(val label: String) {
    /** Vertical divider beam splitting Left (Before/Original) and Right (After/Enhanced). */
    VERTICAL("Vertical"),

    /** Horizontal divider beam splitting Top (Before/Original) and Bottom (After/Enhanced). */
    HORIZONTAL("Horizontal");

    fun toggled(): SplitOrientation = when (this) {
        VERTICAL -> HORIZONTAL
        HORIZONTAL -> VERTICAL
    }
}

/**
 * Pure-Kotlin integer rectangle used to compute hardware TextureView clipBounds
 * for real-time Before/After split-screen inspection.
 */
data class SplitClipRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val isEmpty: Boolean get() = left >= right || top >= bottom
}

/**
 * Pure-Kotlin geometry and time-sync helpers for Before/After split-screen video comparison.
 */
object SplitComparisonMath {
    const val MIN_SPLIT_FRACTION = 0f
    const val MAX_SPLIT_FRACTION = 1f
    const val DEFAULT_SPLIT_FRACTION = 0.5f

    fun clampFraction(fraction: Float): Float =
        if (fraction.isNaN()) DEFAULT_SPLIT_FRACTION
        else fraction.coerceIn(MIN_SPLIT_FRACTION, MAX_SPLIT_FRACTION)

    /**
     * Computes clip bounds for the Enhanced (After) TextureView layer stacked above the Original
     * TextureView layer.
     *
     * - In [SplitOrientation.VERTICAL], [0..splitX] shows Original and [splitX..widthPx] shows Enhanced.
     * - In [SplitOrientation.HORIZONTAL], [0..splitY] shows Original and [splitY..heightPx] shows Enhanced.
     * - When [holdOriginal] is true, Enhanced is clipped to a zero-width/height edge rect so Original is 100% visible.
     */
    fun computeEnhancedClipRect(
        widthPx: Int,
        heightPx: Int,
        splitFraction: Float,
        orientation: SplitOrientation,
        holdOriginal: Boolean
    ): SplitClipRect {
        if (widthPx <= 0 || heightPx <= 0) {
            return SplitClipRect(0, 0, 0, 0)
        }
        val clamped = clampFraction(splitFraction)
        return when (orientation) {
            SplitOrientation.VERTICAL -> {
                val left = if (holdOriginal) {
                    widthPx
                } else {
                    (widthPx * clamped).roundToInt().coerceIn(0, widthPx)
                }
                SplitClipRect(left = left, top = 0, right = widthPx, bottom = heightPx)
            }

            SplitOrientation.HORIZONTAL -> {
                val top = if (holdOriginal) {
                    heightPx
                } else {
                    (heightPx * clamped).roundToInt().coerceIn(0, heightPx)
                }
                SplitClipRect(left = 0, top = top, right = widthPx, bottom = heightPx)
            }
        }
    }

    /**
     * Percentage of the frame currently showing the Before (Original) video.
     */
    fun beforePercent(splitFraction: Float): Int =
        (clampFraction(splitFraction) * 100f).roundToInt().coerceIn(0, 100)

    /**
     * Percentage of the frame currently showing the After (Enhanced) video.
     */
    fun afterPercent(splitFraction: Float): Int = 100 - beforePercent(splitFraction)

    fun applyDragDelta(
        currentFraction: Float,
        dragDeltaPx: Float,
        spanPx: Float
    ): Float {
        if (spanPx <= 1f || dragDeltaPx.isNaN()) return clampFraction(currentFraction)
        return clampFraction(currentFraction + (dragDeltaPx / spanPx))
    }

    fun pointerPositionToFraction(
        pointerPx: Float,
        spanPx: Float
    ): Float {
        if (spanPx <= 1f || pointerPx.isNaN()) return DEFAULT_SPLIT_FRACTION
        return clampFraction(pointerPx / spanPx)
    }

    /**
     * Maps an enhanced output playback timestamp back onto the clipped original stream timeline
     * when playback speed time-stretching (0.25x..4.0x) was applied during enhancement.
     */
    fun mapEnhancedToOriginalPositionMs(
        enhancedPosMs: Long,
        originalPlaybackSpeed: Float
    ): Long {
        val safePos = enhancedPosMs.coerceAtLeast(0L)
        val safeSpeed = originalPlaybackSpeed.coerceIn(0.25f, 4.0f)
        return (safePos.toDouble() * safeSpeed.toDouble()).roundToLong().coerceAtLeast(0L)
    }
}
