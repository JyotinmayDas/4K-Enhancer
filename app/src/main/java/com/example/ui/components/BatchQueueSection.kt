package com.example.ui.components

import android.os.Build
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.VideoMetadataExtractor
import com.example.model.BatchItemStatus
import com.example.model.BatchQueueItem
import com.example.model.ClarityAnalysisState
import com.example.model.DeblurMode
import com.example.model.EnhanceUiState
import com.example.model.ExportQuality
import com.example.model.StabilizationMode
import com.example.model.TargetResolution
import com.example.model.ThermalLevel
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Clean, minimal queue-based batch processing studio for enhancing multiple videos sequentially
 * to 2K or 4K without manual intervention.
 */
@Composable
fun BatchQueueSection(
    state: EnhanceUiState.BatchQueue,
    onAddMoreVideos: () -> Unit,
    onStartBatch: (TargetResolution) -> Unit,
    onCancelBatch: () -> Unit,
    onRetryFailed: () -> Unit,
    onSaveAllToGallery: () -> Unit,
    onOpenCompletedItem: (String) -> Unit,
    onRemoveItem: (String) -> Unit,
    onMoveItemUp: (String) -> Unit,
    onMoveItemDown: (String) -> Unit,
    onAutoSaveToggle: (Boolean) -> Unit,
    onClearQueue: () -> Unit,
    onStrengthChange: (Float) -> Unit,
    onLanczosToggle: (Boolean) -> Unit,
    onStabilizationChange: (StabilizationMode) -> Unit,
    onDeblurChange: (DeblurMode) -> Unit,
    onAutoUnsharpToggle: (Boolean) -> Unit,
    onSharpenChange: (Float) -> Unit,
    onDenoiseChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onSaturationChange: (Float) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onQualityChange: (ExportQuality) -> Unit,
    onPreserveAudioToggle: (Boolean) -> Unit,
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header Row: Queue count + Add More / Clear
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Batch Queue (${state.totalCount})",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary
                )
                val subtitle = when {
                    state.isRunning -> "Enhancing sequentially • ${state.completedCount}/${state.totalCount} done"
                    state.isFinished -> "${state.completedCount} enhanced" +
                        if (state.failedCount > 0) " • ${state.failedCount} failed" else ""
                    else -> "Videos process one-by-one automatically"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }

            if (!state.isRunning) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onAddMoreVideos,
                        modifier = Modifier.testTag("batch_add_more_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add more videos to batch",
                            tint = colors.accentCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "Add",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accentCyan
                        )
                    }
                    TextButton(
                        onClick = onClearQueue,
                        modifier = Modifier.testTag("batch_clear_queue_button")
                    ) {
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }

        // Inline Notice Banner (if any)
        state.noticeMessage?.let { msg ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.card,
                border = BorderStroke(1.dp, colors.accentBlue.copy(alpha = 0.45f))
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }

        // Top Action / Live Progress Card
        when {
            state.isRunning -> {
                BatchRunningProgressCard(
                    state = state,
                    onCancelBatch = onCancelBatch
                )
            }

            state.isFinished -> {
                BatchFinishedSummaryCard(
                    state = state,
                    onSaveAllToGallery = onSaveAllToGallery,
                    onRetryFailed = onRetryFailed,
                    onAddMoreVideos = onAddMoreVideos,
                    onClearQueue = onClearQueue
                )
            }

            else -> {
                BatchLaunchControls(
                    state = state,
                    onStartBatch = onStartBatch,
                    onAutoSaveToggle = onAutoSaveToggle
                )
            }
        }

        // Sequential Queue Item List
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            state.items.forEachIndexed { index, item ->
                BatchQueueItemCard(
                    index = index,
                    total = state.items.size,
                    item = item,
                    target = state.targetResolution,
                    isQueueRunning = state.isRunning,
                    onOpenCompleted = { onOpenCompletedItem(item.id) },
                    onMoveUp = { onMoveItemUp(item.id) },
                    onMoveDown = { onMoveItemDown(item.id) },
                    onRemove = { onRemoveItem(item.id) }
                )
            }
        }

        // Shared Enhancement Filters (shown cleanly below the queue when idle)
        if (!state.isRunning && !state.isFinished) {
            EnhancementTuningPanel(
                config = state.config,
                hasAudio = state.items.any { it.source.hasAudio },
                clarityState = ClarityAnalysisState.Idle,
                onStrengthChange = onStrengthChange,
                onLanczosToggle = onLanczosToggle,
                onStabilizationChange = onStabilizationChange,
                onDeblurChange = onDeblurChange,
                onAutoUnsharpToggle = onAutoUnsharpToggle,
                onReanalyzeClarity = {},
                onSharpenChange = onSharpenChange,
                onDenoiseChange = onDenoiseChange,
                onContrastChange = onContrastChange,
                onSaturationChange = onSaturationChange,
                onBrightnessChange = onBrightnessChange,
                onQualityChange = onQualityChange,
                onPreserveAudioToggle = onPreserveAudioToggle,
                onReset = onResetFilters
            )
        }
    }
}

@Composable
private fun BatchLaunchControls(
    state: EnhanceUiState.BatchQueue,
    onStartBatch: (TargetResolution) -> Unit,
    onAutoSaveToggle: (Boolean) -> Unit
) {
    val colors = StudioTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Strictly 2K & 4K batch launch tiles (no 720p or 1080p)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BatchTargetButton(
                title = "ENHANCE TO 2K",
                subtitle = "${state.pendingCount.coerceAtLeast(state.totalCount)} videos • QHD",
                icon = Icons.Rounded.HighQuality,
                gradientColors = listOf(colors.elevated, colors.card),
                borderColor = colors.border,
                contentTint = colors.textPrimary,
                secondaryTint = colors.accentCyan,
                iconBadgeBg = colors.accentCyan.copy(alpha = 0.14f),
                testTag = "batch_enhance_2k_button",
                onClick = { onStartBatch(TargetResolution.RES_2K) },
                modifier = Modifier.weight(1f)
            )
            BatchTargetButton(
                title = "ENHANCE TO 4K",
                subtitle = "${state.pendingCount.coerceAtLeast(state.totalCount)} videos • UHD",
                icon = Icons.Rounded.AutoAwesome,
                gradientColors = listOf(CapCutAqua, CapCutMint),
                borderColor = CapCutAqua,
                contentTint = CapCutDarkInk,
                secondaryTint = CapCutDarkInk.copy(alpha = 0.8f),
                iconBadgeBg = CapCutDarkInk.copy(alpha = 0.14f),
                testTag = "batch_enhance_4k_button",
                onClick = { onStartBatch(TargetResolution.RES_4K) },
                modifier = Modifier.weight(1f)
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.card,
                border = BorderStroke(1.dp, colors.border.copy(alpha = 0.8f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-save to Gallery",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Save each enhanced MP4 automatically",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                    Switch(
                        checked = state.autoSaveToGallery,
                        onCheckedChange = onAutoSaveToggle,
                        modifier = Modifier.testTag("batch_auto_save_toggle"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.accentCyanMid,
                            uncheckedThumbColor = colors.textSecondary,
                            uncheckedTrackColor = colors.panel,
                            uncheckedBorderColor = colors.border
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun BatchTargetButton(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    gradientColors: List<Color>,
    borderColor: Color,
    contentTint: Color,
    secondaryTint: Color,
    iconBadgeBg: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.linearGradient(gradientColors))
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(iconBadgeBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (contentTint == CapCutDarkInk) CapCutDarkInk else colors.accentCyan,
                modifier = Modifier.size(19.dp)
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = contentTint,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = secondaryTint,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun BatchRunningProgressCard(
    state: EnhanceUiState.BatchQueue,
    onCancelBatch: () -> Unit
) {
    val colors = StudioTheme.colors
    val overallPct = (state.overallProgressFraction * 100f).roundToInt().coerceIn(0, 100)
    val activeItem = state.items.getOrNull(state.activeIndex)
    val displayNumber = if (state.activeIndex >= 0) state.activeIndex + 1 else (state.completedCount + 1).coerceAtMost(state.totalCount)
    val thermal = state.thermalSnapshot
    val thermalTint = when (thermal.thermalLevel) {
        ThermalLevel.COOL -> colors.success
        ThermalLevel.WARM -> colors.warning
        ThermalLevel.HOT, ThermalLevel.CRITICAL -> colors.error
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.accentCyanMid.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.panel)
                        .border(1.dp, colors.accentCyanMid.copy(alpha = 0.45f), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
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
                        text = "${state.targetResolution.badge}  •  Video $displayNumber of ${state.totalCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textPrimary
                    )
                }

                Text(
                    text = "$overallPct%",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    color = colors.textPrimary
                )
            }

            // Overall Luminous Animated Progress Bar
            UltraSmoothProgressBar(progress = state.overallProgressFraction)

            if (activeItem != null) {
                Text(
                    text = "${activeItem.source.displayName} — ${activeItem.stageLabel.ifBlank { "Enhancing..." }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.6f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Elapsed ${VideoMetadataExtractor.formatDuration(state.elapsedMs)}",
                    style = MonoMetricStyle,
                    color = colors.textSecondary
                )
                val tempText = thermal.temperatureCelsius?.let {
                    String.format(Locale.US, "%.0f°C • %s", it, state.config.effectivePowerLabel)
                } ?: state.config.effectivePowerLabel
                Text(
                    text = tempText,
                    style = MonoMetricStyle,
                    color = thermalTint
                )
            }

            OutlinedButton(
                onClick = onCancelBatch,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("cancel_batch_button"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.border),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = colors.panel,
                    contentColor = colors.error
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Stop batch queue",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "Stop Queue", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun BatchFinishedSummaryCard(
    state: EnhanceUiState.BatchQueue,
    onSaveAllToGallery: () -> Unit,
    onRetryFailed: () -> Unit,
    onAddMoreVideos: () -> Unit,
    onClearQueue: () -> Unit
) {
    val colors = StudioTheme.colors
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = colors.card,
        border = BorderStroke(
            width = 1.dp,
            color = if (state.failedCount == 0 && state.cancelledCount == 0) {
                colors.success.copy(alpha = 0.45f)
            } else {
                colors.warning.copy(alpha = 0.45f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Batch complete",
                    tint = if (state.completedCount > 0) colors.success else colors.warning,
                    modifier = Modifier.size(24.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.cancelledCount > 0) "Batch Stopped" else "Batch Complete",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "${state.completedCount} of ${state.totalCount} videos enhanced to ${state.targetResolution.badge} in ${VideoMetadataExtractor.formatDuration(state.elapsedMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }

            if (state.unsavedCompletedCount > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val saveShape = RoundedCornerShape(14.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(saveShape)
                        .background(Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint)))
                        .clickable(enabled = !state.isSavingAll, onClick = onSaveAllToGallery)
                        .padding(vertical = 14.dp)
                        .testTag("batch_save_all_button"),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.isSavingAll) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = CapCutDarkInk,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Save all completed videos",
                                tint = CapCutDarkInk,
                                modifier = Modifier.size(19.dp)
                            )
                            Text(
                                text = "Save All (${state.unsavedCompletedCount}) to Gallery",
                                style = MaterialTheme.typography.labelLarge,
                                color = CapCutDarkInk,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.failedCount > 0 || state.cancelledCount > 0) {
                    OutlinedButton(
                        onClick = onRetryFailed,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("batch_retry_failed_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.accentCyanMid.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accentCyanMid)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Retry remaining videos",
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Retry (${state.failedCount + state.cancelledCount})")
                    }
                } else {
                    OutlinedButton(
                        onClick = onAddMoreVideos,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("batch_finished_add_more_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary)
                    ) {
                        Text("Add More")
                    }
                }

                OutlinedButton(
                    onClick = onClearQueue,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("batch_done_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.border),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textSecondary)
                ) {
                    Text("Done")
                }
            }
        }
    }
}

@Composable
private fun BatchQueueItemCard(
    index: Int,
    total: Int,
    item: BatchQueueItem,
    target: TargetResolution,
    isQueueRunning: Boolean,
    onOpenCompleted: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = StudioTheme.colors
    val isActive = item.status == BatchItemStatus.PROCESSING || item.status == BatchItemStatus.ANALYZING
    val borderColor = when (item.status) {
        BatchItemStatus.PROCESSING, BatchItemStatus.ANALYZING -> colors.accentCyanMid.copy(alpha = 0.7f)
        BatchItemStatus.COMPLETED -> colors.success.copy(alpha = 0.4f)
        BatchItemStatus.FAILED -> colors.error.copy(alpha = 0.5f)
        else -> colors.border.copy(alpha = 0.8f)
    }

    val (outW, outH) = target.computeOutputDimensions(item.source.displayWidth, item.source.displayHeight)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.card,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = item.status == BatchItemStatus.COMPLETED, onClick = onOpenCompleted)
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("batch_item_card_$index"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    // Status / Order Badge
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                when (item.status) {
                                    BatchItemStatus.COMPLETED -> colors.success.copy(alpha = 0.16f)
                                    BatchItemStatus.FAILED -> colors.error.copy(alpha = 0.16f)
                                    BatchItemStatus.PROCESSING, BatchItemStatus.ANALYZING -> colors.accentCyanMid.copy(alpha = 0.2f)
                                    else -> colors.panel
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        when (item.status) {
                            BatchItemStatus.COMPLETED -> Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Completed",
                                tint = colors.success,
                                modifier = Modifier.size(18.dp)
                            )
                            BatchItemStatus.FAILED -> Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Failed",
                                tint = colors.error,
                                modifier = Modifier.size(18.dp)
                            )
                            BatchItemStatus.PROCESSING, BatchItemStatus.ANALYZING -> CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = colors.accentCyan,
                                strokeWidth = 2.dp
                            )
                            else -> Text(
                                text = "${index + 1}",
                                style = MonoMetricStyle,
                                color = colors.textSecondary
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = item.source.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = item.source.resolutionText,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = "To",
                                tint = colors.accentCyanMid,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = item.result?.resolutionText ?: "$outW × $outH",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accentCyan
                            )
                            Text(
                                text = "• ${VideoMetadataExtractor.formatDuration(item.source.durationMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                }

                // Trailing Controls based on status
                when (item.status) {
                    BatchItemStatus.PROCESSING -> {
                        Text(
                            text = "${item.progressPercent}%",
                            style = MonoMetricStyle,
                            color = colors.accentCyan
                        )
                    }

                    BatchItemStatus.COMPLETED -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (item.result?.savedToGallery == true) {
                                Text(
                                    text = "Saved",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.success
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Compare and view result",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    BatchItemStatus.PENDING, BatchItemStatus.CANCELLED, BatchItemStatus.FAILED -> {
                        if (!isQueueRunning) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (index > 0) {
                                    IconButton(
                                        onClick = onMoveUp
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowUp,
                                            contentDescription = "Move up",
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                if (index < total - 1) {
                                    IconButton(
                                        onClick = onMoveDown
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = "Move down",
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = onRemove,
                                    modifier = Modifier.testTag("batch_remove_item_$index")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove from queue",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Queued",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                        }
                    }

                    BatchItemStatus.ANALYZING -> {
                        Text(
                            text = "Scan",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accentCyanMid
                        )
                    }
                }
            }

            // Active item mini progress bar
            if (isActive) {
                LinearProgressIndicator(
                    progress = {
                        if (item.status == BatchItemStatus.ANALYZING) 0.08f
                        else (item.progressPercent / 100f).coerceIn(0f, 1f)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape),
                    color = colors.accentCyanMid,
                    trackColor = colors.trackInactive
                )
            }

            // Optional per-clip Auto-Sharp clarity note or error detail
            if (item.errorMessage != null) {
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (item.clarityScore != null && item.appliedUnsharpPercent != null) {
                Text(
                    text = "Auto-Sharp: Clarity ${item.clarityScore}/100 → Unsharp ${item.appliedUnsharpPercent}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }
        }
    }
}
