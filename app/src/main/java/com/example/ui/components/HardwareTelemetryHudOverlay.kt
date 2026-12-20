package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.HardwareTelemetryHistory
import com.example.model.HardwareTelemetryMath
import com.example.model.HardwareTelemetrySnapshot
import com.example.model.ThermalLevel
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import java.util.Locale
import kotlin.math.roundToInt

private val HudSurfaceTop = Color(0xE80C1219)
private val HudSurfaceBottom = Color(0xEE080C11)
private val HudTileBg = Color(0x99131B24)
private val HudTextPrimary = Color(0xFFF3F8FC)
private val HudTextMuted = Color(0xFF8EA1B3)
private val HudGridLine = Color(0x22FFFFFF)
private val CpuAccent = Color(0xFF00E5FF)
private val GpuAccent = Color(0xFF00E0A4)
private val RamAccent = Color(0xFF6EA8FF)

/**
 * Real-time floating hardware telemetry HUD overlay rendered above active 2K/4K upscaling
 * screens. Displays live CPU/GPU utilization, thermal status, RAM consumption, rolling sparklines,
 * and pipeline FPS. Supports tap-to-collapse/expand, drag-to-reposition, and dismiss/restore.
 */
@Composable
fun HardwareTelemetryHudOverlay(
    telemetry: HardwareTelemetrySnapshot,
    history: HardwareTelemetryHistory,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onDismiss: () -> Unit,
    containerWidthPx: Float,
    containerHeightPx: Float,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var hudSize by remember { mutableStateOf(IntSize.Zero) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val edgePadPx = with(density) { 12.dp.toPx() }
    val maxDragX = ((containerWidthPx - hudSize.width - edgePadPx * 2f) / 2f).coerceAtLeast(0f)
    val maxDragY = (containerHeightPx - hudSize.height - edgePadPx * 2f).coerceAtLeast(0f)

    val thermalColor by animateColorAsState(
        targetValue = thermalAccentColor(telemetry.thermalSnapshot.thermalLevel),
        animationSpec = tween(durationMillis = 280),
        label = "hud_thermal_tint"
    )

    val pulseTransition = rememberInfiniteTransition(label = "hud_live_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hud_dot_alpha"
    )

    val clampedX = offsetX.coerceIn(-maxDragX, maxDragX)
    val clampedY = offsetY.coerceIn(-maxDragY, 0f)

    Box(
        modifier = modifier
            .offset { IntOffset(clampedX.roundToInt(), clampedY.roundToInt()) }
            .onSizeChanged { hudSize = it }
            .pointerInput(maxDragX, maxDragY) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    offsetX = (offsetX + dragAmount.x).coerceIn(-maxDragX, maxDragX)
                    offsetY = (offsetY + dragAmount.y).coerceIn(-maxDragY, 0f)
                }
            }
            .testTag("telemetry_hud_overlay")
    ) {
        AnimatedContent(
            targetState = expanded,
            transitionSpec = {
                fadeIn(tween(180)) togetherWith fadeOut(tween(140))
            },
            label = "hud_expand_transition"
        ) { isExpanded ->
            if (isExpanded) {
                ExpandedTelemetryHudPanel(
                    telemetry = telemetry,
                    history = history,
                    thermalColor = thermalColor,
                    pulseAlpha = pulseAlpha,
                    onCollapse = onToggleExpanded,
                    onDismiss = onDismiss
                )
            } else {
                CollapsedTelemetryHudPill(
                    telemetry = telemetry,
                    thermalColor = thermalColor,
                    pulseAlpha = pulseAlpha,
                    onExpand = onToggleExpanded
                )
            }
        }
    }
}

@Composable
private fun ExpandedTelemetryHudPanel(
    telemetry: HardwareTelemetrySnapshot,
    history: HardwareTelemetryHistory,
    thermalColor: Color,
    pulseAlpha: Float,
    onCollapse: () -> Unit,
    onDismiss: () -> Unit
) {
    val borderColor = when (telemetry.thermalSnapshot.thermalLevel) {
        ThermalLevel.COOL -> CapCutAqua.copy(alpha = 0.42f)
        ThermalLevel.WARM -> StatusWarning.copy(alpha = 0.58f)
        ThermalLevel.HOT, ThermalLevel.CRITICAL -> StatusError.copy(alpha = 0.72f)
    }
    val shape = RoundedCornerShape(18.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 390.dp)
            .shadow(elevation = 14.dp, shape = shape, clip = false)
            .animateContentSize(
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
            ),
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .background(Brush.verticalGradient(listOf(HudSurfaceTop, HudSurfaceBottom)))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Subtle drag handle bar
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(34.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.22f))
            )

            // Header row: Live indicator + Mode badge + Collapse / Close controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(thermalColor.copy(alpha = pulseAlpha))
                    )
                    Text(
                        text = "LIVE HUD",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.1.sp,
                        color = HudTextPrimary
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(CapCutAqua.copy(alpha = 0.14f))
                            .border(0.75.dp, CapCutAqua.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${telemetry.hardwareMode.shortLabel} • ${telemetry.targetFps} FPS",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 9.sp,
                            color = CapCutAqua,
                            maxLines = 1
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onCollapse,
                        modifier = Modifier.testTag("telemetry_hud_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ExpandLess,
                            contentDescription = "Collapse hardware telemetry HUD",
                            tint = HudTextMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("telemetry_hud_close")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Hide hardware telemetry HUD",
                            tint = HudTextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // 2x2 Hardware Telemetry Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TelemetryMetricTile(
                    icon = Icons.Rounded.Memory,
                    title = "CPU",
                    sourceBadge = telemetry.cpuSourceLabel,
                    value = HardwareTelemetryMath.formatPercent(telemetry.cpuPercent),
                    subtitle = "${telemetry.workerThreads}/${telemetry.activeCores}T Active",
                    accent = CpuAccent,
                    samples = history.cpuSamples,
                    valueTestTag = "telemetry_hud_cpu_value",
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricTile(
                    icon = Icons.Rounded.DeveloperBoard,
                    title = "GPU",
                    sourceBadge = telemetry.gpuSourceLabel,
                    value = HardwareTelemetryMath.formatPercent(telemetry.gpuPercent),
                    subtitle = formatGpuSubtitle(telemetry),
                    accent = GpuAccent,
                    samples = history.gpuSamples,
                    valueTestTag = "telemetry_hud_gpu_value",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThermalMetricTile(
                    telemetry = telemetry,
                    thermalColor = thermalColor,
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricTile(
                    icon = Icons.Rounded.ShowChart,
                    title = "RAM",
                    sourceBadge = "APP ${HardwareTelemetryMath.formatCompactMbOrGb(telemetry.appRamMb)}",
                    value = HardwareTelemetryMath.formatPercent(telemetry.ramUtilizationPercent),
                    subtitle = "${HardwareTelemetryMath.formatGbFromMb(telemetry.ramUsedMb)} / ${
                        HardwareTelemetryMath.formatGbFromMb(telemetry.ramTotalMb)
                    }",
                    accent = RamAccent,
                    samples = history.ramSamples,
                    valueTestTag = "telemetry_hud_ram_value",
                    modifier = Modifier.weight(1f)
                )
            }

            // Footer micro-telemetry bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = "Pipeline throughput",
                        tint = CapCutMint,
                        modifier = Modifier.size(12.dp)
                    )
                    val fpsText = telemetry.measuredFps?.let {
                        String.format(Locale.US, "%.1f fps", it)
                    } ?: "Warming up"
                    Text(
                        text = "$fpsText • ${telemetry.framesProcessed}F",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 9.sp,
                        color = HudTextMuted,
                        maxLines = 1
                    )
                }

                val pacingText = when {
                    telemetry.thermalSnapshot.activeCooldownMs >= 40L ->
                        "Thermal +${telemetry.thermalSnapshot.activeCooldownMs}ms"
                    telemetry.thermalSnapshot.activeCooldownMs > 0L ->
                        "Paced ${telemetry.thermalSnapshot.activeCooldownMs}ms"
                    else -> "Full Throughput"
                }
                Text(
                    text = pacingText,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = thermalColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CollapsedTelemetryHudPill(
    telemetry: HardwareTelemetrySnapshot,
    thermalColor: Color,
    pulseAlpha: Float,
    onExpand: () -> Unit
) {
    val tempLabel = telemetry.thermalSnapshot.temperatureCelsius?.let {
        String.format(Locale.US, "%.0f°C", it)
    } ?: telemetry.thermalSnapshot.thermalLevel.label.take(4).uppercase(Locale.US)

    Surface(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .shadow(elevation = 10.dp, shape = CircleShape, clip = false)
            .clip(CircleShape)
            .clickable(onClick = onExpand)
            .testTag("telemetry_hud_expand_pill"),
        shape = CircleShape,
        color = Color(0xEB0B1118),
        border = BorderStroke(1.dp, thermalColor.copy(alpha = 0.52f))
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(thermalColor.copy(alpha = pulseAlpha))
            )
            PillReadout(label = "CPU", value = HardwareTelemetryMath.formatPercent(telemetry.cpuPercent), color = CpuAccent)
            PillReadout(label = "GPU", value = HardwareTelemetryMath.formatPercent(telemetry.gpuPercent), color = GpuAccent)
            PillReadout(label = "T", value = tempLabel, color = thermalColor)
            PillReadout(label = "RAM", value = HardwareTelemetryMath.formatPercent(telemetry.ramUtilizationPercent), color = RamAccent)
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = "Expand hardware telemetry HUD",
                tint = HudTextMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun PillReadout(label: String, value: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.sp,
            color = HudTextMuted
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            color = color
        )
    }
}

@Composable
private fun TelemetryMetricTile(
    icon: ImageVector,
    title: String,
    sourceBadge: String,
    value: String,
    subtitle: String,
    accent: Color,
    samples: List<Float>,
    valueTestTag: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(HudTileBg)
            .border(0.75.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = title,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    color = HudTextMuted
                )
            }
            Text(
                text = sourceBadge,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 8.sp,
                color = accent.copy(alpha = 0.85f),
                maxLines = 1
            )
        }

        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            lineHeight = 20.sp,
            color = HudTextPrimary,
            modifier = Modifier.testTag(valueTestTag)
        )

        TelemetrySparkline(
            samples = samples,
            accent = accent,
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
        )

        Text(
            text = subtitle,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.sp,
            color = HudTextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ThermalMetricTile(
    telemetry: HardwareTelemetrySnapshot,
    thermalColor: Color,
    modifier: Modifier = Modifier
) {
    val thermal = telemetry.thermalSnapshot
    val severity = HardwareTelemetryMath.computeThermalSeverityFraction(thermal)
    val tempDisplay = thermal.temperatureCelsius?.let {
        String.format(Locale.US, "%.1f°C", it)
    } ?: thermal.thermalLevel.label

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(HudTileBg)
            .border(0.75.dp, thermalColor.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeviceThermostat,
                    contentDescription = "Thermal status",
                    tint = thermalColor,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "THERMAL",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    color = HudTextMuted
                )
            }
            Text(
                text = thermalBadgeShort(thermal.thermalLevel),
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 8.sp,
                color = thermalColor,
                maxLines = 1
            )
        }

        Text(
            text = tempDisplay,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            lineHeight = 20.sp,
            color = thermalColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("telemetry_hud_thermal_value")
        )

        SegmentedThermalBar(
            severity = severity,
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
        )

        Text(
            text = if (thermal.activeCooldownMs > 0L) {
                "Cooldown ${thermal.activeCooldownMs}ms"
            } else {
                "Nominal • Safe"
            },
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.sp,
            color = HudTextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TelemetrySparkline(
    samples: List<Float>,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@Canvas

        // Faint horizontal reference lines (50% and baseline)
        drawLine(
            color = HudGridLine,
            start = Offset(0f, h * 0.5f),
            end = Offset(w, h * 0.5f),
            strokeWidth = 1f
        )
        drawLine(
            color = HudGridLine,
            start = Offset(0f, h - 1f),
            end = Offset(w, h - 1f),
            strokeWidth = 1f
        )

        if (samples.isEmpty()) return@Canvas

        val padded = if (samples.size == 1) listOf(samples.first(), samples.first()) else samples
        val stepX = w / (padded.size - 1).coerceAtLeast(1).toFloat()

        val linePath = Path()
        val fillPath = Path()
        padded.forEachIndexed { idx, rawVal ->
            val norm = (rawVal / 100f).coerceIn(0f, 1f)
            val x = idx * stepX
            val y = h - 2f - norm * (h - 4f)
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(w, h)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(accent.copy(alpha = 0.34f), accent.copy(alpha = 0.02f)),
                startY = 0f,
                endY = h
            )
        )
        drawPath(
            path = linePath,
            color = accent,
            style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Highlight latest data point
        val lastNorm = (padded.last() / 100f).coerceIn(0f, 1f)
        drawCircle(
            color = accent,
            radius = 2.6.dp.toPx(),
            center = Offset(w - 1.dp.toPx(), h - 2f - lastNorm * (h - 4f))
        )
    }
}

@Composable
private fun SegmentedThermalBar(
    severity: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val segments = 10
        val gap = 3.dp.toPx()
        val segWidth = ((size.width - gap * (segments - 1)) / segments).coerceAtLeast(2f)
        val barHeight = size.height * 0.56f
        val topY = (size.height - barHeight) / 2f
        val litCount = (severity.coerceIn(0f, 1f) * segments).roundToInt().coerceIn(1, segments)

        for (i in 0 until segments) {
            val isLit = i < litCount
            val segColor = when {
                !isLit -> Color.White.copy(alpha = 0.10f)
                i < 4 -> CapCutMint
                i < 7 -> StatusWarning
                else -> StatusError
            }
            drawRoundRect(
                color = segColor,
                topLeft = Offset(i * (segWidth + gap), topY),
                size = Size(segWidth, barHeight),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            )
        }
    }
}

private fun thermalAccentColor(level: ThermalLevel): Color = when (level) {
    ThermalLevel.COOL -> CapCutMint
    ThermalLevel.WARM -> StatusWarning
    ThermalLevel.HOT, ThermalLevel.CRITICAL -> StatusError
}

private fun thermalBadgeShort(level: ThermalLevel): String = when (level) {
    ThermalLevel.COOL -> "COOL"
    ThermalLevel.WARM -> "WARM"
    ThermalLevel.HOT -> "HOT"
    ThermalLevel.CRITICAL -> "CRIT"
}

private fun formatGpuSubtitle(telemetry: HardwareTelemetrySnapshot): String {
    val frameMs = telemetry.avgFrameTimeMs
    return if (frameMs != null) {
        String.format(Locale.US, "%.1f ms/frame", frameMs)
    } else {
        telemetry.hardwareMode.badge
    }
}

/**
 * Compact button chip shown in the processing console when the user hides the floating HUD overlay,
 * allowing them to re-open it with one tap.
 */
@Composable
fun ShowTelemetryHudChip(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag("show_telemetry_hud_button"),
        shape = CircleShape,
        color = Color(0xFF101822),
        border = BorderStroke(1.dp, CapCutAqua.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.ShowChart,
                contentDescription = "Show live hardware telemetry HUD",
                tint = CapCutAqua,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = "Show Live HUD",
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                color = HudTextPrimary
            )
        }
    }
}
