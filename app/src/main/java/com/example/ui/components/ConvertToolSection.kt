package com.example.ui.components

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
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import com.example.engine.ContainerRemuxer
import com.example.engine.VideoMetadataExtractor
import com.example.model.ContainerRemuxUiState
import com.example.model.EnhancementConfig
import com.example.model.VideoContainerFormat
import com.example.model.VideoMetadata
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import java.util.Locale

/**
 * Standalone lossless container converter (remuxer) inside the Edit Suite.
 * Converts between MP4, MOV, and WebM via zero-re-encode packet stream copy.
 */
@Composable
fun ConvertToolSection(
    source: VideoMetadata,
    config: EnhancementConfig,
    remuxState: ContainerRemuxUiState,
    onSelectTarget: (VideoContainerFormat) -> Unit,
    onIncludeAudioToggle: (Boolean) -> Unit,
    onApplyTrimToggle: (Boolean) -> Unit,
    onStartRemux: () -> Unit,
    onCancelRemux: () -> Unit,
    onSaveToGallery: () -> Unit,
    onSaveAs: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    val sourceContainer = VideoContainerFormat.fromFormatLabel(source.formatLabel)
    val codecs = remuxState.trackCodecs
    val hasTrim = config.trimRange.isTrimmed(source.durationMs)
    val selectedCompat = codecs?.let {
        ContainerRemuxer.evaluateCompatibility(
            target = remuxState.selectedTarget,
            videoMime = it.videoMime,
            audioMime = it.audioMime,
            includeAudio = remuxState.includeAudio && source.hasAudio
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Source Container & Elementary Codec Diagnostics Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border.copy(alpha = 0.85f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = "Instant stream copy",
                            tint = colors.accentCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Lossless Container Export",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.accentCyan.copy(alpha = 0.14f))
                            .border(1.dp, colors.accentCyan.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "No Re-Encode",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accentCyan,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (remuxState.isInspecting) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            color = colors.accentCyanMid,
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "Inspecting source video & audio streams...",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                } else {
                    val videoTag = codecs?.videoCodecLabel ?: "Video"
                    val audioTag = codecs?.audioCodecLabel ?: if (source.hasAudio) "Audio" else "No Audio"
                    Text(
                        text = "Source: ${source.formatLabel}  •  $videoTag  •  $audioTag  •  ${VideoMetadataExtractor.formatFileSize(source.fileSizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 2. Target Container Picker Cards: MP4 | MOV | WebM
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VideoContainerFormat.entries.forEach { format ->
                val selected = remuxState.selectedTarget == format
                val isCurrent = sourceContainer == format
                val compat = codecs?.let {
                    ContainerRemuxer.evaluateCompatibility(
                        target = format,
                        videoMime = it.videoMime,
                        audioMime = it.audioMime,
                        includeAudio = remuxState.includeAudio && source.hasAudio
                    )
                }
                val accent = when {
                    compat == null -> colors.accentCyanMid
                    compat.isCompatible -> colors.accentCyan
                    compat.requiresAudioMute -> colors.warning
                    else -> colors.textSecondary
                }
                val shape = RoundedCornerShape(14.dp)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(shape)
                        .background(
                            if (selected) colors.accentCyanMid.copy(alpha = 0.16f) else colors.card
                        )
                        .border(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) colors.accentCyanMid else colors.border.copy(alpha = 0.85f),
                            shape = shape
                        )
                        .clickable(enabled = !remuxState.isRemuxing) { onSelectTarget(format) }
                        .padding(horizontal = 8.dp, vertical = 12.dp)
                        .testTag("convert_target_${format.extension}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = ".${format.label}",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (selected) colors.textPrimary else colors.textPrimary.copy(alpha = 0.85f),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = when {
                            compat == null -> if (isCurrent) "Current" else format.extension.uppercase(Locale.US)
                            compat.isCompatible && isCurrent -> "Current • OK"
                            else -> compat.statusLabel
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Compatibility notice if audio mute is needed or container cannot hold source video codec
        if (selectedCompat != null && !selectedCompat.isCompatible && selectedCompat.reason != null) {
            val isWarn = selectedCompat.requiresAudioMute
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isWarn) colors.warningContainer.copy(alpha = 0.65f) else colors.card,
                border = BorderStroke(
                    1.dp,
                    if (isWarn) colors.warning.copy(alpha = 0.55f) else colors.border
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isWarn) Icons.Rounded.WarningAmber else Icons.Rounded.Info,
                        contentDescription = "Codec compatibility notice",
                        tint = if (isWarn) colors.warning else colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = selectedCompat.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (isWarn) {
                        TextButton(
                            onClick = { onIncludeAudioToggle(false) },
                            modifier = Modifier.testTag("convert_mute_audio_quick_button")
                        ) {
                            Text(
                                text = "Mute",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.warning,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // 3. Remux Options Surface (Audio Track + Optional Keyframe Trim)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border.copy(alpha = 0.85f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (remuxState.includeAudio && source.hasAudio) {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeOff
                            },
                            contentDescription = "Include audio stream",
                            tint = if (remuxState.includeAudio && source.hasAudio) colors.accentCyan else colors.textSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                        Column {
                            Text(
                                text = "Copy Audio Track",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (source.hasAudio) colors.textPrimary else colors.textSecondary
                            )
                            Text(
                                text = if (source.hasAudio) {
                                    "Stream-copy original ${codecs?.audioCodecLabel ?: "audio"} untouched"
                                } else {
                                    "Source video has no audio track"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                    Switch(
                        checked = remuxState.includeAudio && source.hasAudio,
                        enabled = source.hasAudio && !remuxState.isRemuxing,
                        onCheckedChange = onIncludeAudioToggle,
                        modifier = Modifier.testTag("convert_include_audio_toggle"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.accentCyanMid,
                            uncheckedThumbColor = colors.textSecondary,
                            uncheckedTrackColor = colors.panel,
                            uncheckedBorderColor = colors.border
                        )
                    )
                }

                if (hasTrim) {
                    HorizontalDivider(color = colors.border.copy(alpha = 0.65f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCut,
                                contentDescription = "Apply active trim",
                                tint = if (remuxState.applyTrim) colors.accentCyanMid else colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = "Apply Active Trim Cut",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = "Keyframe-aligned lossless trim (${VideoMetadataExtractor.formatDuration(config.trimRange.effectiveDurationMs(source.durationMs))})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )
                            }
                        }
                        Switch(
                            checked = remuxState.applyTrim,
                            enabled = !remuxState.isRemuxing,
                            onCheckedChange = onApplyTrimToggle,
                            modifier = Modifier.testTag("convert_apply_trim_toggle"),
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

        // Error banner if remux failed
        remuxState.errorMessage?.let { err ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.errorContainer.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, colors.error.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Conversion error",
                        tint = colors.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textPrimary
                    )
                }
            }
        }

        // 4. Progress View OR Primary Convert CTA
        if (remuxState.isRemuxing) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.card,
                border = BorderStroke(1.dp, colors.accentCyanMid.copy(alpha = 0.55f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = remuxState.stageLabel.ifBlank { "Remuxing container..." },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${remuxState.progressPercent}%",
                            style = MonoMetricStyle,
                            color = colors.accentCyan,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    UltraSmoothProgressBar(progress = remuxState.progressPercent / 100f)
                    OutlinedButton(
                        onClick = onCancelRemux,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("convert_cancel_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cancel conversion",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cancel", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        } else {
            val canConvert = !remuxState.isInspecting && (selectedCompat == null || selectedCompat.isCompatible)
            val ctaShape = RoundedCornerShape(16.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ctaShape)
                    .background(
                        if (canConvert) {
                            Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint))
                        } else {
                            Brush.horizontalGradient(listOf(colors.elevated, colors.elevated))
                        }
                    )
                    .border(
                        width = 1.dp,
                        color = if (canConvert) Color.Transparent else colors.border,
                        shape = ctaShape
                    )
                    .clickable(enabled = canConvert, onClick = onStartRemux)
                    .padding(vertical = 15.dp, horizontal = 18.dp)
                    .testTag("convert_start_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = "Convert container without re-encoding",
                        tint = if (canConvert) CapCutDarkInk else colors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Export .${remuxState.selectedTarget.label} (Instant Remux)",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (canConvert) CapCutDarkInk else colors.textSecondary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // 5. Completed Lossless Export Result Card with Save / Save As / Share
        remuxState.result?.let { res ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.card,
                border = BorderStroke(1.dp, colors.success.copy(alpha = 0.55f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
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
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Conversion complete",
                                tint = colors.success,
                                modifier = Modifier.size(19.dp)
                            )
                            Column {
                                Text(
                                    text = ".${res.targetFormat.label} Ready (${String.format(Locale.US, "%.2fs", res.processingTimeMs / 1000.0)})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                                val audioDesc = res.audioCodecLabel ?: "No Audio"
                                Text(
                                    text = "${VideoMetadataExtractor.formatFileSize(res.outputSizeBytes)} • ${res.videoCodecLabel} + $audioDesc • Lossless",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Primary Save to Gallery button
                    val saveShape = RoundedCornerShape(14.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(saveShape)
                            .background(
                                if (res.savedToGallery) {
                                    Brush.horizontalGradient(listOf(colors.successContainer, colors.successContainer))
                                } else {
                                    Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint))
                                }
                            )
                            .border(
                                width = if (res.savedToGallery) 1.dp else 0.dp,
                                color = if (res.savedToGallery) colors.success.copy(alpha = 0.55f) else Color.Transparent,
                                shape = saveShape
                            )
                            .clickable(enabled = !remuxState.isSaving, onClick = onSaveToGallery)
                            .padding(vertical = 13.dp, horizontal = 16.dp)
                            .testTag("convert_save_gallery_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        val saveTint = if (res.savedToGallery) colors.success else CapCutDarkInk
                        if (remuxState.isSaving) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = saveTint,
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "Saving .${res.targetFormat.extension}...",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = saveTint,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Icon(
                                    imageVector = if (res.savedToGallery) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                                    contentDescription = "Save converted video to gallery",
                                    tint = saveTint,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (res.savedToGallery) "Saved to Gallery" else "Save .${res.targetFormat.label} to Gallery",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = saveTint,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    res.savedLocationLabel?.let { loc ->
                        Text(
                            text = "Saved to $loc",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.success
                        )
                    }

                    // Secondary Save As + Share Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onSaveAs,
                            enabled = !remuxState.isSaving,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("convert_save_as_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colors.border),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CreateNewFolder,
                                contentDescription = "Save converted video to folder",
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save As", style = MaterialTheme.typography.labelMedium)
                        }

                        OutlinedButton(
                            onClick = onShare,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("convert_share_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accentCyan)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share converted video",
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Share", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}
