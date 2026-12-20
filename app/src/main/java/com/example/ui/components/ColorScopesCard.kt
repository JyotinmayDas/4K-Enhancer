package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.ColorScopeAnalyzer
import com.example.engine.VideoScopeData
import com.example.model.EnhancementConfig
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

enum class ScopeDisplayMode(val label: String) {
    BOTH("All Scopes"),
    HISTOGRAM("RGB Hist"),
    WAVEFORM("Waveform")
}

private data class SampledScopeGrid(
    val pixels: IntArray,
    val width: Int,
    val height: Int
)

private val ScopeScreenBg = Color(0xFF070A0F)
private val ScopeGridLine = Color(0xFF1F2735)
private val ScopeChannelRed = Color(0xFFFF4D6D)
private val ScopeChannelGreen = Color(0xFF36E29C)
private val ScopeChannelBlue = Color(0xFF4DA6FF)
private val ScopeChannelLuma = Color(0xFFE6ECF7)
private val ScopeClipAlert = Color(0xFFFF9F43)

/**
 * Real-time broadcast RGB Histogram and Rec.709 Luma Waveform Monitor inside the Color Grading panel.
 * Recomputes pixel distribution live as Brightness, Contrast, Saturation, Warmth, LUT, or Crop sliders move.
 */
@Composable
fun ColorExposureScopesCard(
    previewFrame: Bitmap?,
    config: EnhancementConfig,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    var displayMode by remember { mutableStateOf(ScopeDisplayMode.BOTH) }
    var bypassGrading by remember { mutableStateOf(false) }
    var sampledGrid by remember(previewFrame) { mutableStateOf<SampledScopeGrid?>(null) }
    var scopeData by remember { mutableStateOf(ColorScopeAnalyzer.emptyScopeData()) }

    // Re-extract downsampled cropped/oriented base pixels only when frame or crop/orientation changes
    LaunchedEffect(
        previewFrame,
        config.cropRect,
        config.rotationDegrees,
        config.flipHorizontal,
        config.flipVertical
    ) {
        val src = previewFrame
        if (src == null || src.isRecycled) {
            sampledGrid = null
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.Default) {
            ColorScopeAnalyzer.extractSampleGrid(src, config)
        }
        sampledGrid = extracted?.let { (px, w, h) ->
            SampledScopeGrid(pixels = px, width = w, height = h)
        }
    }

    // Recompute RGB Histogram + Luma Waveform live on every grading slider or LUT tick
    LaunchedEffect(
        sampledGrid,
        bypassGrading,
        config.effectiveBrightness,
        config.effectiveContrast,
        config.effectiveSaturation,
        config.effectiveWarmth,
        config.cinemaLut,
        config.effectiveLutIntensity
    ) {
        val grid = sampledGrid ?: return@LaunchedEffect
        val computed = withContext(Dispatchers.Default) {
            ColorScopeAnalyzer.analyzePixels(
                sourcePixels = grid.pixels,
                width = grid.width,
                height = grid.height,
                config = config,
                applyGrading = !bypassGrading
            )
        }
        scopeData = computed
    }

    val statusColor = when {
        scopeData.sampleCount == 0 -> colors.textSecondary
        scopeData.highlightClipPercent >= 3.0f || scopeData.shadowClipPercent >= 3.0f -> colors.error
        scopeData.averageIre < 22 || scopeData.averageIre > 78 -> colors.warning
        else -> colors.success
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("color_exposure_scopes_card"),
        shape = RoundedCornerShape(18.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: Title + Exposure status badge + Bypass Orig toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Equalizer,
                        contentDescription = "Exposure Scopes",
                        tint = colors.accentCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "Exposure Scopes",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (scopeData.sampleCount > 0) {
                                val modeTag = if (bypassGrading) "Original" else "Live Graded"
                                "$modeTag • ${scopeData.exposureStatusLabel}"
                            } else {
                                "Sampling video frame..."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColor
                        )
                    }
                }

                // Original vs Graded Scope Bypass Chip
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(
                            if (bypassGrading) colors.warning.copy(alpha = 0.16f)
                            else colors.panel
                        )
                        .border(
                            1.dp,
                            if (bypassGrading) colors.warning else colors.border,
                            CircleShape
                        )
                        .clickable { bypassGrading = !bypassGrading }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("scope_bypass_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Visibility,
                        contentDescription = "Toggle original vs graded scopes",
                        tint = if (bypassGrading) colors.warning else colors.accentCyan,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (bypassGrading) "Orig" else "Graded",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (bypassGrading) colors.warning else colors.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Scope Display Mode Switcher: All Scopes | RGB Hist | Waveform
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.panel)
                    .border(1.dp, colors.border.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ScopeDisplayMode.entries.forEach { mode ->
                    val selected = displayMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) CapCutAqua.copy(alpha = 0.16f) else Color.Transparent)
                            .border(
                                1.dp,
                                if (selected) CapCutAqua else Color.Transparent,
                                RoundedCornerShape(9.dp)
                            )
                            .clickable { displayMode = mode }
                            .padding(vertical = 6.dp, horizontal = 4.dp)
                            .testTag("scope_mode_${mode.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) colors.accentCyan else colors.textSecondary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }

            if (scopeData.sampleCount == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ScopeScreenBg)
                        .border(1.dp, ScopeGridLine, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = CapCutAqua,
                        strokeWidth = 2.dp
                    )
                }
            } else {
                if (displayMode == ScopeDisplayMode.BOTH || displayMode == ScopeDisplayMode.HISTOGRAM) {
                    RgbHistogramMonitor(
                        scopeData = scopeData,
                        height = if (displayMode == ScopeDisplayMode.HISTOGRAM) 136.dp else 86.dp
                    )
                }

                if (displayMode == ScopeDisplayMode.BOTH || displayMode == ScopeDisplayMode.WAVEFORM) {
                    LumaWaveformMonitor(
                        scopeData = scopeData,
                        height = if (displayMode == ScopeDisplayMode.WAVEFORM) 152.dp else 104.dp
                    )
                }
            }

            // Bottom Exposure Readout Pills (AVG IRE, Dynamic Range, Low Crush %, High Clip %)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ScopeMetricPill(
                    label = "AVG IRE",
                    value = "${scopeData.averageIre}",
                    accent = colors.accentCyan,
                    modifier = Modifier.weight(1f)
                )
                ScopeMetricPill(
                    label = "RANGE",
                    value = "${scopeData.dynamicRangeIre} IRE",
                    accent = colors.accentCyanMid,
                    modifier = Modifier.weight(1.1f)
                )
                ScopeMetricPill(
                    label = "CRUSH 0",
                    value = "${String.format(Locale.US, "%.1f", scopeData.shadowClipPercent)}%",
                    accent = if (scopeData.shadowClipPercent >= 3.0f) colors.error else if (scopeData.shadowClipPercent >= 1.0f) colors.warning else colors.textSecondary,
                    modifier = Modifier.weight(1.1f)
                )
                ScopeMetricPill(
                    label = "CLIP 100",
                    value = "${String.format(Locale.US, "%.1f", scopeData.highlightClipPercent)}%",
                    accent = if (scopeData.highlightClipPercent >= 3.0f) colors.error else if (scopeData.highlightClipPercent >= 1.0f) colors.warning else colors.textSecondary,
                    modifier = Modifier.weight(1.1f)
                )
            }
        }
    }
}

@Composable
private fun RgbHistogramMonitor(
    scopeData: VideoScopeData,
    height: Dp
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "RGB HISTOGRAM",
                style = MaterialTheme.typography.labelSmall,
                color = StudioTheme.colors.textSecondary,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChannelLegendDot("R", ScopeChannelRed)
                ChannelLegendDot("G", ScopeChannelGreen)
                ChannelLegendDot("B", ScopeChannelBlue)
                ChannelLegendDot("Y", ScopeChannelLuma)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(12.dp))
                .background(ScopeScreenBg)
                .border(1.dp, ScopeGridLine, RoundedCornerShape(12.dp))
                .testTag("rgb_histogram_canvas")
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 4.dp)) {
                val w = size.width
                val h = size.height

                // Vertical tone-zone graticules (Shadows 0%, 25%, Mid 50%, 75%, Highlights 100%)
                for (step in 1..3) {
                    val gx = w * (step / 4f)
                    drawLine(
                        color = ScopeGridLine,
                        start = Offset(gx, 0f),
                        end = Offset(gx, h),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                // Horizontal 50% amplitude guide
                drawLine(
                    color = ScopeGridLine.copy(alpha = 0.7f),
                    start = Offset(0f, h * 0.5f),
                    end = Offset(w, h * 0.5f),
                    strokeWidth = 1.dp.toPx()
                )

                fun drawChannelCurve(bins: FloatArray, strokeColor: Color, fillAlpha: Float, strokeDp: Float) {
                    if (bins.size < 2) return
                    val fillPath = Path()
                    val strokePath = Path()
                    val stepX = w / (bins.size - 1).toFloat()

                    fillPath.moveTo(0f, h)
                    for (i in bins.indices) {
                        val x = i * stepX
                        val y = (h - bins[i].coerceIn(0f, 1f) * (h - 2.dp.toPx())).coerceIn(0f, h)
                        if (i == 0) {
                            strokePath.moveTo(x, y)
                        } else {
                            strokePath.lineTo(x, y)
                        }
                        fillPath.lineTo(x, y)
                    }
                    fillPath.lineTo(w, h)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        color = strokeColor.copy(alpha = fillAlpha)
                    )
                    drawPath(
                        path = strokePath,
                        color = strokeColor.copy(alpha = 0.92f),
                        style = Stroke(
                            width = strokeDp.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                // Draw Blue, Green, Red filled curves + subtle white Luma contour
                drawChannelCurve(scopeData.blueBins, ScopeChannelBlue, fillAlpha = 0.24f, strokeDp = 1.4f)
                drawChannelCurve(scopeData.greenBins, ScopeChannelGreen, fillAlpha = 0.22f, strokeDp = 1.4f)
                drawChannelCurve(scopeData.redBins, ScopeChannelRed, fillAlpha = 0.24f, strokeDp = 1.4f)
                drawChannelCurve(scopeData.lumaBins, ScopeChannelLuma, fillAlpha = 0.08f, strokeDp = 1.0f)
            }
        }
    }
}

@Composable
private fun LumaWaveformMonitor(
    scopeData: VideoScopeData,
    height: Dp
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "LUMA WAVEFORM (IRE 0–100)",
                style = MaterialTheme.typography.labelSmall,
                color = StudioTheme.colors.textSecondary,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "REC.709",
                style = MonoMetricStyle,
                color = StudioTheme.colors.accentCyan
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(12.dp))
                .background(ScopeScreenBg)
                .border(1.dp, ScopeGridLine, RoundedCornerShape(12.dp))
                .testTag("luma_waveform_canvas")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Calibrated IRE Axis Labels
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(end = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    listOf("100", "75", "50", "25", "0").forEach { ire ->
                        Text(
                            text = ire,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                lineHeight = 10.sp
                            ),
                            color = Color(0xFF7D8A9E)
                        )
                    }
                }

                // Waveform Phosphor Trace Canvas
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                ) {
                    val w = size.width
                    val h = size.height
                    val cols = scopeData.waveformColumns
                    val rows = scopeData.waveformRows
                    if (cols <= 0 || rows <= 0 || scopeData.waveformIntensities.size < cols * rows) {
                        return@Canvas
                    }

                    // Horizontal IRE graticule lines: 100, 75, 50, 25, 0
                    val ireFractions = floatArrayOf(0f, 0.25f, 0.50f, 0.75f, 1.0f)
                    for (frac in ireFractions) {
                        val y = frac * (h - 1f)
                        val isEdge = frac == 0f || frac == 1f
                        drawLine(
                            color = if (isEdge) ScopeClipAlert.copy(alpha = 0.25f) else ScopeGridLine,
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    // Subtle vertical quarter frame markers matching left-to-right picture columns
                    for (q in 1..3) {
                        val qx = w * (q / 4f)
                        drawLine(
                            color = ScopeGridLine.copy(alpha = 0.55f),
                            start = Offset(qx, 0f),
                            end = Offset(qx, h),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    val cellW = w / cols.toFloat()
                    val cellH = h / rows.toFloat()

                    for (c in 0 until cols) {
                        val colOffset = c * rows
                        val x = c * cellW
                        for (r in 0 until rows) {
                            val intensity = scopeData.waveformIntensities[colOffset + r]
                            if (intensity <= 0.03f) continue

                            // Row 0 = 0 IRE (bottom), rows - 1 = 100 IRE (top)
                            val y = h - ((r + 1) * cellH)
                            val isEdgeClip = r <= 1 || r >= rows - 2
                            val dotColor = when {
                                isEdgeClip && intensity > 0.22f -> ScopeClipAlert.copy(
                                    alpha = (0.45f + intensity * 0.55f).coerceIn(0f, 1f)
                                )
                                intensity > 0.78f -> Color(0xFFE6FFFF).copy(alpha = 0.96f)
                                intensity > 0.40f -> CapCutMint.copy(alpha = (0.45f + intensity * 0.5f).coerceIn(0f, 1f))
                                else -> CapCutAqua.copy(alpha = (0.18f + intensity * 0.65f).coerceIn(0f, 0.85f))
                            }

                            drawRect(
                                color = dotColor,
                                topLeft = Offset(x, y),
                                size = Size(cellW + 0.6f, cellH + 0.6f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelLegendDot(
    label: String,
    color: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = StudioTheme.colors.textSecondary,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ScopeMetricPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.panel)
            .border(1.dp, colors.border.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
            maxLines = 1
        )
        Text(
            text = value,
            style = MonoMetricStyle,
            color = accent,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
