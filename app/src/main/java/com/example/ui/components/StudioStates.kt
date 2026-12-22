package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.VideoMetadataExtractor
import com.example.model.EnhanceUiState
import com.example.model.TargetResolution
import com.example.model.ThermalLevel
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import java.util.Locale

/**
 * Animated luminous capsule progress bar with smooth interpolation, live shimmer sweep,
 * and leading-edge glow.
 */
@Composable
fun UltraSmoothProgressBar(
    progress: Float,
    modifier: Modifier = Modifier
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "smooth_progress_fill"
    )
    val infiniteTransition = rememberInfiniteTransition(label = "progress_shimmer")
    val shimmerOffset by infiniteTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_sweep"
    )

    val colors = StudioTheme.colors
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(14.dp)
            .clip(CircleShape)
            .testTag("processing_progress_bar")
    ) {
        val w = size.width
        val h = size.height
        val radius = CornerRadius(h / 2f, h / 2f)

        // Sleek track
        drawRoundRect(
            color = colors.trackInactive,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = radius
        )
        drawRoundRect(
            color = colors.border.copy(alpha = 0.55f),
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = radius,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
        )

        val fillWidth = (w * animatedProgress).coerceAtLeast(if (animatedProgress > 0f) h else 0f)
        if (fillWidth > 0f) {
            // CapCut Aqua-Mint gradient fill
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(CapCutAqua, CapCutMint, Color.White),
                    startX = 0f,
                    endX = w
                ),
                topLeft = Offset.Zero,
                size = Size(fillWidth, h),
                cornerRadius = radius
            )

            // Live traveling shimmer highlight across the filled segment
            val shimmerCenter = fillWidth * shimmerOffset
            val shimmerWidth = (w * 0.28f).coerceAtLeast(48f)
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.34f),
                        Color.Transparent
                    ),
                    startX = shimmerCenter - shimmerWidth / 2f,
                    endX = shimmerCenter + shimmerWidth / 2f
                ),
                topLeft = Offset.Zero,
                size = Size(fillWidth, h),
                cornerRadius = radius
            )

            // Crisp glowing leading tip
            drawCircle(
                color = Color.White.copy(alpha = 0.85f),
                radius = h * 0.28f,
                center = Offset(x = (fillWidth - h * 0.5f).coerceAtLeast(h * 0.5f), y = h / 2f)
            )
        }
    }
}

/**
 * Clean, distraction-free processing view centered on the redesigned animated progress bar,
 * 3-step pipeline milestones, minimal telemetry, and instant cancel.
 */
@Composable
fun ProcessingConsoleCard(
    state: EnhanceUiState.Processing,
    onCancel: () -> Unit,
    backgroundExportEnabled: Boolean = true,
    onBackgroundExportToggle: (Boolean) -> Unit = {},
    onMinimizeToBackground: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    val progressFraction = (state.progressPercent / 100f).coerceIn(0f, 1f)
    val activeStep = when {
        state.progressPercent < 10 -> 0
        state.progressPercent < 92 -> 1
        else -> 2
    }

    val thermal = state.thermalSnapshot
    val thermalTint = when (thermal.thermalLevel) {
        ThermalLevel.COOL -> colors.success
        ThermalLevel.WARM -> colors.warning
        ThermalLevel.HOT, ThermalLevel.CRITICAL -> colors.error
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border.copy(alpha = 0.7f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Minimal Target Resolution Pill
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.panel)
                    .border(1.dp, colors.accentCyanMid.copy(alpha = 0.45f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(colors.accentCyan)
                )
                Text(
                    text = "${state.target.badge}  •  ${state.targetWidth} × ${state.targetHeight}  •  ${state.config.targetFrameRate.fps} FPS  •  ${state.config.hardwareMode.shortLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Hero Percentage + Stage Status
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${state.progressPercent}%",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 48.sp,
                    lineHeight = 52.sp,
                    letterSpacing = (-1.5).sp,
                    color = colors.textPrimary
                )
                Text(
                    text = state.stageLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Centerpiece Redesigned Progress Bar + 3-Step Pipeline Indicator
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                UltraSmoothProgressBar(progress = progressFraction)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PipelineStepDot(label = "Prepare", completed = activeStep > 0, active = activeStep == 0)
                    PipelineStepDot(label = "Enhance", completed = activeStep > 1, active = activeStep == 1)
                    PipelineStepDot(label = "Export", completed = state.progressPercent >= 100, active = activeStep == 2)
                }
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.55f))

            // Single Minimal 3-Column Telemetry Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactTelemetryItem(
                    label = "Elapsed",
                    value = VideoMetadataExtractor.formatDuration(state.elapsedMs),
                    valueColor = colors.textPrimary,
                    alignment = Alignment.Start
                )
                CompactTelemetryItem(
                    label = "Remaining",
                    value = state.estimatedRemainingMs?.let {
                        "~${VideoMetadataExtractor.formatDuration(it)}"
                    } ?: "Calculating",
                    valueColor = colors.accentCyan,
                    alignment = Alignment.CenterHorizontally
                )
                val tempText = thermal.temperatureCelsius?.let {
                    String.format(Locale.US, "%.0f°C • %s", it, state.config.effectivePowerLabel)
                } ?: state.config.effectivePowerLabel
                CompactTelemetryItem(
                    label = "Device",
                    value = tempText,
                    valueColor = thermalTint,
                    alignment = Alignment.End
                )
            }

            // Background Mode Control Row + Optional Minimize Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.panel)
                    .border(
                        width = 1.dp,
                        color = if (backgroundExportEnabled) colors.accentCyan.copy(alpha = 0.45f) else colors.border,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Background Render Mode",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        text = if (backgroundExportEnabled) {
                            "Keeps rendering with notification if minimized"
                        } else {
                            "Paused if system stops the app"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                androidx.compose.material3.Switch(
                    checked = backgroundExportEnabled,
                    onCheckedChange = onBackgroundExportToggle,
                    modifier = Modifier.testTag("background_render_toggle"),
                    colors = androidx.compose.material3.SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = colors.accentCyan,
                        uncheckedThumbColor = colors.textSecondary,
                        uncheckedTrackColor = colors.card,
                        uncheckedBorderColor = colors.border
                    )
                )
            }

            // Action Row: Run in Background + Cancel
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (backgroundExportEnabled && onMinimizeToBackground != null) {
                    OutlinedButton(
                        onClick = onMinimizeToBackground,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("run_in_background_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.55f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.accentCyan.copy(alpha = 0.1f),
                            contentColor = colors.accentCyan
                        )
                    ) {
                        Text(
                            text = "Hide App",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                }

                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("cancel_processing_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.panel.copy(alpha = 0.7f),
                        contentColor = colors.error
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel processing",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Cancel",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun PipelineStepDot(
    label: String,
    completed: Boolean,
    active: Boolean
) {
    val colors = StudioTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(
                    when {
                        completed -> colors.success.copy(alpha = 0.2f)
                        active -> colors.accentCyanMid.copy(alpha = 0.25f)
                        else -> colors.panel
                    }
                )
                .border(
                    width = 1.dp,
                    color = when {
                        completed -> colors.success
                        active -> colors.accentCyanMid
                        else -> colors.border
                    },
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (completed) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "$label complete",
                    tint = colors.success,
                    modifier = Modifier.size(10.dp)
                )
            } else if (active) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(colors.accentCyan)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = when {
                completed -> colors.success
                active -> colors.textPrimary
                else -> colors.textSecondary
            }
        )
    }
}

@Composable
private fun CompactTelemetryItem(
    label: String,
    value: String,
    valueColor: Color,
    alignment: Alignment.Horizontal
) {
    val colors = StudioTheme.colors
    Column(
        horizontalAlignment = alignment,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )
        Text(
            text = value,
            style = MonoMetricStyle,
            color = valueColor,
            maxLines = 1
        )
    }
}

/**
 * Clean, action-focused post-enhancement screen with Compare / Enhanced / Original tabs,
 * compact resolution delta, primary Gallery save, PNG frame capture, Save As, and Share.
 */
@Composable
fun CompletedStudioSection(
    state: EnhanceUiState.Completed,
    onSaveToGallery: () -> Unit,
    onSaveToFolder: () -> Unit,
    onShare: () -> Unit,
    onExtractFramePng: (Long) -> Unit,
    onOpenMetadataViewer: () -> Unit,
    onEnhanceAgain: () -> Unit,
    onPickNewVideo: () -> Unit,
    onOpenExportConfig: (() -> Unit)? = null,
    onBackToBatch: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    val result = state.result
    val source = state.source
    var selectedTab by rememberSaveable(result.outputFile.absolutePath, result.originalAvailable) {
        mutableIntStateOf(if (result.originalAvailable) 0 else 1)
    }
    var currentPlaybackPosMs by rememberSaveable(result.outputFile.absolutePath) {
        mutableLongStateOf(0L)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (state.fromBatchQueue && onBackToBatch != null) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.card)
                    .border(1.dp, colors.border.copy(alpha = 0.7f), CircleShape)
                    .clickable(onClick = onBackToBatch)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("completed_back_to_batch_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to Batch Queue",
                    tint = colors.accentCyan,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Back to Batch Queue",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accentCyan
                )
            }
        }

        // Minimal Compact Completion Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(colors.card)
                .border(1.dp, colors.success.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Enhancement complete",
                    tint = colors.success,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "${result.targetResolution.badge} Ready",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = "• ${VideoMetadataExtractor.formatDuration(result.processingTimeMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = source.resolutionText,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Upscaled to",
                    tint = colors.accentCyanMid,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = result.resolutionText,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accentCyan,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // CapCut Segmented Switcher: Compare / Enhanced / Original
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.card)
                .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val tabs = listOf("Compare", "Enhanced", "Original")
            tabs.forEachIndexed { index, title ->
                val active = selectedTab == index
                val enabled = result.originalAvailable || index == 1
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (active) Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint))
                            else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                        )
                        .clickable(enabled = enabled) { selectedTab = index }
                        .padding(vertical = 10.dp)
                        .testTag("result_tab_${title.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            active -> CapCutDarkInk
                            enabled -> colors.textSecondary
                            else -> colors.textSecondary.copy(alpha = 0.35f)
                        },
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        // Video Viewport
        when (selectedTab) {
            0 -> if (result.originalAvailable) {
                val appliedTrim = result.appliedConfig.trimRange
                val isTrimmedCompare = appliedTrim.isTrimmed(source.durationMs)
                BeforeAfterComparisonCard(
                    originalUri = source.uri,
                    enhancedUri = result.outputUri,
                    aspectRatio = source.aspectRatio,
                    enhancedBadge = result.targetResolution.badge,
                    originalTrimStartMs = if (isTrimmedCompare) appliedTrim.effectiveStartMs(source.durationMs) else 0L,
                    originalTrimEndMs = if (isTrimmedCompare) appliedTrim.effectiveEndMs(source.durationMs) else null,
                    originalPlaybackSpeed = result.appliedConfig.effectivePlaybackSpeed,
                    originalResolutionText = source.resolutionText,
                    enhancedResolutionText = "${result.targetResolution.badge} • ${result.resolutionText}",
                    onPositionChanged = { currentPlaybackPosMs = it }
                )
            } else {
                SingleVideoPreviewCard(
                    videoUri = result.outputUri,
                    aspectRatio = source.aspectRatio,
                    badgeLabel = result.targetResolution.badge,
                    badgeColor = colors.accentCyan,
                    onPositionChanged = { currentPlaybackPosMs = it }
                )
            }
            1 -> SingleVideoPreviewCard(
                videoUri = result.outputUri,
                aspectRatio = source.aspectRatio,
                badgeLabel = result.targetResolution.badge,
                badgeColor = colors.accentCyan,
                onPositionChanged = { currentPlaybackPosMs = it }
            )
            else -> SingleVideoPreviewCard(
                videoUri = source.uri,
                aspectRatio = source.aspectRatio,
                badgeLabel = "ORIGINAL",
                badgeColor = colors.textSecondary,
                onPositionChanged = { currentPlaybackPosMs = it }
            )
        }

        // Output Size & Format Whisper Line + Pre-Save Format Config Trigger
        val speedSuffix = if (result.appliedConfig.hasSpeedEdits) {
            "  •  ${com.example.model.EnhancementConfig.formatSpeedLabel(result.appliedConfig.effectivePlaybackSpeed)}"
        } else {
            ""
        }
        val actualContainer = com.example.model.ExportContainerFormat.fromFilePath(result.outputFile.absolutePath)
        val bitrateLabel = com.example.model.EnhancementConfig.formatBitrateMbps(
            result.appliedConfig.effectiveVideoBitrateMbps(result.targetResolution)
        )
        val audioLabel = if (result.appliedConfig.preserveAudio) {
            result.appliedConfig.exportAudioCodec.label
        } else {
            "Muted"
        }
        val fpsLabel = if (result.appliedConfig.targetFrameRate != com.example.model.ExportFrameRate.FPS_30 &&
            result.appliedConfig.frameInterpolationMode != com.example.model.FrameInterpolationMode.BLEND
        ) {
            "${result.appliedConfig.targetFrameRate.fps} FPS ${result.appliedConfig.frameInterpolationMode.shortLabel}"
        } else {
            "${result.appliedConfig.targetFrameRate.fps} FPS"
        }
        val hwLabel = result.appliedConfig.hardwareMode.shortLabel
        val videoCodecLabel = result.appliedConfig.effectiveExportVideoCodec().shortLabel
        Text(
            text = "${VideoMetadataExtractor.formatFileSize(result.outputSizeBytes)}$speedSuffix  •  ${actualContainer.label} ($videoCodecLabel • $fpsLabel • $hwLabel • $bitrateLabel • $audioLabel)  •  No Watermark",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        if (onOpenExportConfig != null && !state.isSaving) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.card)
                        .border(1.dp, colors.accentCyan.copy(alpha = 0.45f), CircleShape)
                        .clickable(onClick = onOpenExportConfig)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("completed_export_config_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Configure bitrate, video encoder, FPS, hardware, audio codec and container prior to saving",
                        tint = colors.accentCyan,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Change Export ($videoCodecLabel • $fpsLabel • $hwLabel • ${actualContainer.label} • $audioLabel)",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accentCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Primary Save to Gallery Button
        val saveShape = RoundedCornerShape(14.dp)
        val saveContentColor = if (result.savedToGallery) colors.textPrimary else CapCutDarkInk
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(saveShape)
                .background(
                    if (result.savedToGallery) {
                        Brush.horizontalGradient(listOf(colors.successContainer, colors.success.copy(alpha = 0.25f)))
                    } else {
                        Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint))
                    }
                )
                .then(
                    if (result.savedToGallery) {
                        Modifier.border(1.dp, colors.success.copy(alpha = 0.55f), saveShape)
                    } else {
                        Modifier
                    }
                )
                .clickable(enabled = !state.isSaving, onClick = onSaveToGallery)
                .padding(vertical = 16.dp, horizontal = 20.dp)
                .testTag("save_to_gallery_button"),
            contentAlignment = Alignment.Center
        ) {
            if (state.isSaving) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = saveContentColor,
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = "Saving to Gallery...",
                        style = MaterialTheme.typography.labelLarge,
                        color = saveContentColor,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (result.savedToGallery) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                        contentDescription = "Save to Gallery",
                        tint = if (result.savedToGallery) colors.success else saveContentColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (result.savedToGallery) "Saved to Gallery" else "Save to Gallery",
                        style = MaterialTheme.typography.labelLarge,
                        color = saveContentColor,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        result.savedLocationLabel?.let { location ->
            Text(
                text = "Saved to $location",
                style = MaterialTheme.typography.bodySmall,
                color = colors.success,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Clean 4-Column Quick Action Dock: Extract PNG | Tech Info | Save As | Share
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickActionTile(
                icon = Icons.Rounded.PhotoCamera,
                label = "PNG",
                accent = colors.accentCyan,
                enabled = true,
                testTag = "open_extract_frame_png_button",
                onClick = { onExtractFramePng(currentPlaybackPosMs) },
                modifier = Modifier.weight(1f)
            )
            QuickActionTile(
                icon = Icons.Rounded.Info,
                label = "Tech Info",
                accent = colors.accentCyanMid,
                enabled = true,
                testTag = "open_metadata_viewer_button",
                onClick = onOpenMetadataViewer,
                modifier = Modifier.weight(1f)
            )
            QuickActionTile(
                icon = Icons.Rounded.CreateNewFolder,
                label = "Save As",
                accent = colors.textPrimary,
                enabled = !state.isSaving,
                testTag = "save_copy_folder_button",
                onClick = onSaveToFolder,
                modifier = Modifier.weight(1f)
            )
            QuickActionTile(
                icon = Icons.Rounded.Share,
                label = "Share",
                accent = colors.textPrimary,
                enabled = true,
                testTag = "share_enhanced_video_button",
                onClick = onShare,
                modifier = Modifier.weight(1f)
            )
        }

        // Subtle Secondary Navigation Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onEnhanceAgain,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("adjust_settings_button"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.border.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textSecondary)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Edit filters",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "Edit Filters", style = MaterialTheme.typography.labelMedium)
            }

            OutlinedButton(
                onClick = onPickNewVideo,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("enhance_another_video_button"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.accentCyanMid.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accentCyanMid)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Pick new video",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "New Video", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    accent: Color,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.card)
            .border(1.dp, colors.border.copy(alpha = 0.7f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 8.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) accent else colors.textSecondary.copy(alpha = 0.4f),
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
            maxLines = 1
        )
    }
}

/**
 * Clean error diagnostic card shown whenever decoding, GPU processing, storage, or encoding fails.
 */
@Composable
fun ErrorDiagnosticCard(
    state: EnhanceUiState.Error,
    onRetry2K: () -> Unit,
    onBackToSettings: () -> Unit,
    onPickDifferentVideo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = colors.errorContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, colors.error.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Enhancement error",
                    tint = colors.error,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
            }

            Text(
                text = state.details,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textPrimary.copy(alpha = 0.88f)
            )

            if (state.failedTarget == TargetResolution.RES_4K && state.source != null) {
                Button(
                    onClick = onRetry2K,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("fallback_try_2k_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentBlue,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HighQuality,
                        contentDescription = "Try 2K Enhance",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Try Enhance to 2K",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.source != null) {
                    OutlinedButton(
                        onClick = onBackToSettings,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("error_back_settings_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.border),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.panel,
                            contentColor = colors.textPrimary
                        )
                    ) {
                        Text("Back")
                    }
                }
                OutlinedButton(
                    onClick = onPickDifferentVideo,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("error_pick_another_video_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.accentCyanMid.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accentCyanMid)
                ) {
                    Text("Pick Video")
                }
            }
        }
    }
}
