package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.EnhancedHistoryEntity
import com.example.engine.VideoMetadataExtractor
import com.example.model.TargetResolution
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RecentHistorySection(
    entries: List<EnhancedHistoryEntity>,
    maxVisible: Int,
    onOpenEntry: (EnhancedHistoryEntity) -> Unit,
    onShareEntry: (EnhancedHistoryEntity) -> Unit,
    onDeleteEntry: (EnhancedHistoryEntity) -> Unit,
    onCopyPathMessage: (String) -> Unit,
    onViewAllClick: (() -> Unit)? = null,
    onClearAllClick: (() -> Unit)? = null,
    showHeader: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    val visibleEntries = entries.take(maxVisible)
    val cardBg = colors.card
    val borderCol = colors.border
    val primaryInk = colors.textPrimary
    val secondaryInk = colors.textSecondary

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (showHeader) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Projects (${entries.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = primaryInk,
                    fontWeight = FontWeight.Bold
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onViewAllClick != null && entries.size > maxVisible) {
                        TextButton(
                            onClick = onViewAllClick,
                            modifier = Modifier.testTag("history_view_all_button")
                        ) {
                            Text(
                                text = "See All",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accentBlue
                            )
                        }
                    }
                    if (onClearAllClick != null && entries.isNotEmpty()) {
                        TextButton(
                            onClick = onClearAllClick,
                            modifier = Modifier.testTag("history_clear_all_button")
                        ) {
                            Text(
                                text = "Clear All",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.error
                            )
                        }
                    }
                }
            }
        }

        if (entries.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cardBg,
                border = BorderStroke(1.dp, borderCol)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VideoFile,
                        contentDescription = "No history yet",
                        tint = secondaryInk,
                        modifier = Modifier.size(26.dp)
                    )
                    Text(
                        text = "No enhanced videos yet",
                        style = MaterialTheme.typography.titleSmall,
                        color = primaryInk
                    )
                    Text(
                        text = "Your 2K and 4K exports appear here with original & processed file paths.",
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryInk
                    )
                }
            }
        } else {
            visibleEntries.forEach { entry ->
                HistoryEntryCard(
                    entry = entry,
                    onOpen = { onOpenEntry(entry) },
                    onShare = { onShareEntry(entry) },
                    onDelete = { onDeleteEntry(entry) },
                    onCopyPathMessage = onCopyPathMessage
                )
            }
        }
    }
}

@Composable
private fun HistoryEntryCard(
    entry: EnhancedHistoryEntity,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onCopyPathMessage: (String) -> Unit
) {
    val colors = StudioTheme.colors
    var showPaths by rememberSaveable(entry.id) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val cardBg = colors.card
    val innerBg = colors.panel
    val borderCol = colors.border
    val primaryInk = colors.textPrimary
    val secondaryInk = colors.textSecondary
    val cyanInk = colors.accentCyan
    val badgeAccent = if (entry.targetResolution == TargetResolution.RES_4K) cyanInk else primaryInk

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cardBg,
        border = BorderStroke(1.dp, borderCol)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpen)
                    .testTag("history_open_${entry.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(badgeAccent.copy(alpha = 0.14f))
                            .border(1.dp, badgeAccent.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (entry.targetResolution == TargetResolution.RES_4K) "4K" else "2K",
                            style = MaterialTheme.typography.labelMedium,
                            color = badgeAccent,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = entry.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = primaryInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = entry.originalResolutionText,
                                style = MaterialTheme.typography.labelSmall,
                                color = secondaryInk
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = "Upscaled to",
                                tint = badgeAccent,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = entry.outputResolutionText,
                                style = MaterialTheme.typography.labelSmall,
                                color = cyanInk
                            )
                            Text(
                                text = "• ${VideoMetadataExtractor.formatFileSize(entry.outputFileSizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = secondaryInk
                            )
                        }
                    }
                }

                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Open and compare video",
                    tint = primaryInk,
                    modifier = Modifier.size(22.dp)
                )
            }

            // Minimal Action Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = formatHistoryDate(entry.createdAtEpochMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryInk
                    )
                    if (!entry.gallerySavedPath.isNullOrBlank()) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Saved to gallery",
                            tint = colors.success,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 38.dp)
                            .clip(CircleShape)
                            .background(innerBg)
                            .border(1.dp, borderCol, CircleShape)
                            .clickable { showPaths = !showPaths }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("history_paths_toggle_${entry.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = "Show file paths",
                            tint = cyanInk,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Paths",
                            style = MaterialTheme.typography.labelSmall,
                            color = primaryInk
                        )
                        Icon(
                            imageVector = if (showPaths) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = secondaryInk,
                            modifier = Modifier.size(14.dp)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 38.dp)
                            .clip(CircleShape)
                            .background(colors.accentCyanMid.copy(alpha = 0.16f))
                            .border(1.dp, colors.accentCyanMid.copy(alpha = 0.55f), CircleShape)
                            .clickable(onClick = onShare)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("history_share_${entry.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share ${entry.title} to other apps",
                            tint = cyanInk,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Share",
                            style = MaterialTheme.typography.labelSmall,
                            color = primaryInk,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("history_delete_${entry.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete history entry",
                            tint = secondaryInk,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Expandable Original & Processed File Paths
            AnimatedVisibility(
                visible = showPaths,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(innerBg)
                        .border(1.dp, borderCol, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilePathRow(
                        label = "ORIGINAL PATH",
                        path = entry.originalUriString,
                        accentColor = secondaryInk,
                        primaryInk = primaryInk,
                        iconTint = secondaryInk,
                        onCopy = {
                            clipboard.setText(AnnotatedString(entry.originalUriString))
                            onCopyPathMessage("Copied original path")
                        }
                    )

                    HorizontalDivider(color = borderCol)

                    FilePathRow(
                        label = "PROCESSED MP4 PATH",
                        path = entry.processedFilePath,
                        accentColor = cyanInk,
                        primaryInk = primaryInk,
                        iconTint = secondaryInk,
                        onCopy = {
                            clipboard.setText(AnnotatedString(entry.processedFilePath))
                            onCopyPathMessage("Copied processed MP4 path")
                        }
                    )

                    if (!entry.gallerySavedPath.isNullOrBlank()) {
                        HorizontalDivider(color = borderCol)
                        FilePathRow(
                            label = "GALLERY EXPORT",
                            path = entry.gallerySavedPath,
                            accentColor = colors.success,
                            primaryInk = primaryInk,
                            iconTint = secondaryInk,
                            onCopy = {
                                clipboard.setText(AnnotatedString(entry.gallerySavedPath))
                                onCopyPathMessage("Copied gallery path")
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FilePathRow(
    label: String,
    path: String,
    accentColor: Color,
    primaryInk: Color? = null,
    iconTint: Color? = null,
    onCopy: () -> Unit
) {
    val colors = StudioTheme.colors
    val resolvedPrimary = primaryInk ?: colors.textPrimary
    val resolvedIcon = iconTint ?: colors.textSecondary
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accentColor
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = path,
                style = MonoMetricStyle,
                color = resolvedPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onCopy) {
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = "Copy $label",
                tint = resolvedIcon,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private fun formatHistoryDate(epochMs: Long): String {
    val formatter = SimpleDateFormat("MMM d, HH:mm", Locale.US)
    return formatter.format(Date(epochMs))
}

@Composable
fun MobileStorageAndDraftsCard(
    storageStats: com.example.engine.MobileTempStorageStats,
    onClearTempClick: () -> Unit,
    onRefreshClick: (() -> Unit)? = null,
    initiallyExpanded: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    var breakdownExpanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    val totalAppBytes = storageStats.totalAppBytes
    val reclaimableBytes = storageStats.reclaimableBytes
    val canClean = reclaimableBytes > 0L
    val categories = storageStats.categories

    fun colorForCategory(id: com.example.engine.StorageCategoryId): Color = when (id) {
        com.example.engine.StorageCategoryId.PREVIEW_CACHE -> colors.warning
        com.example.engine.StorageCategoryId.TEMP_EXPORTS -> colors.error.copy(alpha = 0.85f)
        com.example.engine.StorageCategoryId.PROJECT_DRAFTS -> colors.accentCyan
        com.example.engine.StorageCategoryId.CUSTOM_LUTS -> colors.accentCyanMid
        com.example.engine.StorageCategoryId.RENDERED_EXPORTS -> colors.success
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("storage_breakdown_card"),
        shape = RoundedCornerShape(18.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row with total usage & refresh action
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(colors.accentCyan.copy(alpha = 0.14f))
                            .border(
                                width = 1.dp,
                                color = colors.accentCyan.copy(alpha = 0.30f),
                                shape = RoundedCornerShape(11.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = "Storage breakdown",
                            tint = colors.accentCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "Storage Breakdown",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = "${VideoMetadataExtractor.formatFileSize(totalAppBytes)} used  •  ${VideoMetadataExtractor.formatFileSize(storageStats.availableDeviceBytes)} free",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("storage_total_summary_text")
                        )
                    }
                }

                if (onRefreshClick != null) {
                    IconButton(
                        onClick = onRefreshClick,
                        modifier = Modifier.testTag("storage_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh storage usage",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // Proportional segmented usage bar
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(colors.panel)
                        .border(1.dp, colors.border.copy(alpha = 0.5f), CircleShape),
                    horizontalArrangement = Arrangement.spacedBy(1.5.dp)
                ) {
                    if (totalAppBytes <= 0L) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .background(colors.border.copy(alpha = 0.25f))
                        )
                    } else {
                        categories.forEach { category ->
                            val fraction = category.shareOf(totalAppBytes)
                            if (fraction > 0.005f) {
                                Box(
                                    modifier = Modifier
                                        .weight(fraction.coerceAtLeast(0.03f))
                                        .height(10.dp)
                                        .background(colorForCategory(category.id))
                                )
                            }
                        }
                    }
                }

                // Compact top metrics row (Cache / Temp Exports / Saved)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StorageStatPill(
                        label = "Cache",
                        value = VideoMetadataExtractor.formatFileSize(storageStats.previewCacheBytes),
                        accent = colors.warning,
                        modifier = Modifier.weight(1f)
                    )
                    StorageStatPill(
                        label = "Temp Exports",
                        value = VideoMetadataExtractor.formatFileSize(storageStats.tempExportBytes),
                        accent = colors.error.copy(alpha = 0.90f),
                        modifier = Modifier.weight(1f)
                    )
                    StorageStatPill(
                        label = "Saved",
                        value = VideoMetadataExtractor.formatFileSize(
                            storageStats.projectDraftBytes + storageStats.customLutBytes + storageStats.renderedOutputsBytes
                        ),
                        accent = colors.success,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Expandable per-category breakdown toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.panel.copy(alpha = 0.55f))
                    .clickable { breakdownExpanded = !breakdownExpanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("storage_breakdown_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (breakdownExpanded) "Hide detailed breakdown" else "Show detailed breakdown (${categories.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    fontWeight = FontWeight.Medium
                )
                Icon(
                    imageVector = if (breakdownExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (breakdownExpanded) "Collapse breakdown" else "Expand breakdown",
                    tint = colors.accentCyan,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(
                visible = breakdownExpanded,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    categories.forEach { cat ->
                        val catColor = colorForCategory(cat.id)
                        val sharePct = if (totalAppBytes > 0L) {
                            (cat.shareOf(totalAppBytes) * 100f).toInt()
                        } else 0
                        StorageCategoryRow(
                            category = cat,
                            dotColor = catColor,
                            percentShare = sharePct
                        )
                    }

                    if (storageStats.totalDeviceBytes > 0L) {
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Device storage free",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                            Text(
                                text = "${VideoMetadataExtractor.formatFileSize(storageStats.availableDeviceBytes)} of ${VideoMetadataExtractor.formatFileSize(storageStats.totalDeviceBytes)}",
                                style = MonoMetricStyle,
                                color = colors.textPrimary
                            )
                        }
                    }
                }
            }

            // One-tap cleanup CTA
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (canClean) colors.accentCyan.copy(alpha = 0.16f) else colors.panel
                    )
                    .border(
                        width = 1.dp,
                        color = if (canClean) colors.accentCyan.copy(alpha = 0.65f) else colors.border.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable(enabled = canClean, onClick = onClearTempClick)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("clear_temp_storage_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = if (canClean) Icons.Rounded.DeleteOutline else Icons.Rounded.CheckCircle,
                    contentDescription = if (canClean) "Clean up cache and temporary exports" else "Storage is clean",
                    tint = if (canClean) colors.accentCyan else colors.success,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = if (canClean) {
                        "Clean Cache & Temp • ${VideoMetadataExtractor.formatFileSize(reclaimableBytes)}"
                    } else {
                        "All Clean • No Temp Files"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (canClean) colors.textPrimary else colors.textSecondary,
                    fontWeight = if (canClean) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StorageCategoryRow(
    category: com.example.engine.StorageCategoryBreakdown,
    dotColor: Color,
    percentShare: Int
) {
    val colors = StudioTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(colors.panel.copy(alpha = 0.72f))
            .border(1.dp, colors.border.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .testTag("storage_row_${category.id.name.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = category.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (category.isCleanable) "Cleanable" else "Kept",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (category.isCleanable) dotColor else colors.textSecondary.copy(alpha = 0.8f),
                        maxLines = 1
                    )
                }
                val fileLabel = if (category.fileCount == 1) "1 file" else "${category.fileCount} files"
                Text(
                    text = "$fileLabel • ${category.subtitle}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = VideoMetadataExtractor.formatFileSize(category.bytes),
                style = MonoMetricStyle,
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "$percentShare%",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
        }
    }
}

@Composable
private fun StorageStatPill(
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
            .border(1.dp, colors.border.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = value,
            style = MonoMetricStyle,
            color = accent,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SavedProjectDraftsSection(
    projects: List<com.example.data.local.SavedProjectRecord>,
    maxVisible: Int,
    onResumeProject: (com.example.data.local.SavedProjectRecord) -> Unit,
    onDeleteProject: (com.example.data.local.SavedProjectRecord) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    if (projects.isEmpty()) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Saved Draft Projects (${projects.size})",
            style = MaterialTheme.typography.labelLarge,
            color = colors.textSecondary,
            fontWeight = FontWeight.SemiBold
        )
        projects.take(maxVisible).forEach { project ->
            val statusColor = when (project.status) {
                com.example.data.local.ProjectStatus.COMPLETED -> colors.success
                com.example.data.local.ProjectStatus.EXPORTING -> colors.warning
                com.example.data.local.ProjectStatus.DRAFT -> colors.accentCyan
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.card,
                border = BorderStroke(1.dp, colors.border)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onResumeProject(project) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("saved_project_open_${project.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = project.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(statusColor.copy(alpha = 0.14f))
                                    .border(1.dp, statusColor.copy(alpha = 0.45f), CircleShape)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = project.status.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Text(
                            text = "${project.resolutionText} • ${project.targetFrameRate.fps} FPS • ${project.cinemaLut.label} • ${formatHistoryDate(project.lastEditedEpochMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = { onDeleteProject(project) },
                        modifier = Modifier.testTag("saved_project_delete_${project.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete project draft",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

