package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.engine.VideoEnhancerEngine
import com.example.engine.VideoMetadataExtractor
import com.example.model.EnhancementConfig
import com.example.model.ExportAudioCodec
import com.example.model.ExportContainerFormat
import com.example.model.ExportFrameRate
import com.example.model.ExportVideoCodec
import com.example.model.FrameInterpolationMode
import com.example.model.ExportQuality
import com.example.model.HardwareComputeCapabilities
import com.example.model.OfflineHardwareMode
import com.example.model.TargetResolution
import com.example.model.VideoMetadata
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Custom export configuration dialog presented prior to saving/exporting, allowing users to choose:
 * - Target resolution (2K QHD / 4K UHD)
 * - Target video bitrate (preset Mbps tiers + custom continuous Mbps slider)
 * - Audio codec (AAC compressed vs PCM uncompressed 16-bit LPCM)
 * - Container format (MP4 vs MKV Matroska)
 */
@Composable
fun ExportConfigDialog(
    source: VideoMetadata,
    initialConfig: EnhancementConfig,
    initialTarget: TargetResolution,
    confirmButtonLabel: String = "Start Export",
    onDismiss: () -> Unit,
    onConfirmExport: (
        target: TargetResolution,
        customBitrateMbps: Float,
        audioCodec: ExportAudioCodec,
        containerFormat: ExportContainerFormat,
        hardwareMode: OfflineHardwareMode,
        targetFrameRate: ExportFrameRate,
        frameInterpolationMode: FrameInterpolationMode,
        videoCodec: ExportVideoCodec
    ) -> Unit
) {
    val colors = StudioTheme.colors
    val context = LocalContext.current
    val hardwareCaps = remember(context) { HardwareComputeCapabilities.inspect(context) }

    var selectedTarget by remember(initialTarget) { mutableStateOf(initialTarget) }
    var bitrateMbps by remember(initialConfig, initialTarget) {
        mutableFloatStateOf(initialConfig.effectiveVideoBitrateMbps(initialTarget))
    }
    var selectedVideoCodec by remember(initialConfig) {
        mutableStateOf(initialConfig.effectiveExportVideoCodec())
    }
    var selectedAudioCodec by remember(initialConfig) {
        mutableStateOf(initialConfig.exportAudioCodec)
    }
    var selectedContainer by remember(initialConfig) {
        mutableStateOf(initialConfig.effectiveExportContainer())
    }
    var selectedHardwareMode by remember(initialConfig) {
        mutableStateOf(initialConfig.hardwareMode)
    }
    var selectedFrameRate by remember(initialConfig) {
        mutableStateOf(initialConfig.targetFrameRate)
    }
    var selectedInterpolationMode by remember(initialConfig) {
        mutableStateOf(initialConfig.frameInterpolationMode)
    }
    var compatibilityNote by remember { mutableStateOf<String?>(null) }

    val minMbps = EnhancementConfig.minBitrateMbpsFor(selectedTarget)
    val maxMbps = EnhancementConfig.maxBitrateMbpsFor(selectedTarget)
    val hasEffectiveAudio = source.hasAudio && initialConfig.preserveAudio

    val previewConfig = remember(
        initialConfig,
        bitrateMbps,
        selectedVideoCodec,
        selectedAudioCodec,
        selectedContainer,
        selectedHardwareMode,
        selectedFrameRate,
        selectedInterpolationMode
    ) {
        initialConfig.copy(
            customBitrateMbps = bitrateMbps,
            exportVideoCodec = selectedVideoCodec,
            exportAudioCodec = selectedAudioCodec,
            exportContainerFormat = selectedContainer,
            hardwareMode = selectedHardwareMode,
            targetFrameRate = selectedFrameRate,
            frameInterpolationMode = selectedInterpolationMode
        )
    }
    val (editedW, editedH) = previewConfig.computeEditedSourceDimensions(source.displayWidth, source.displayHeight)
    val (outW, outH) = selectedTarget.computeOutputDimensions(editedW, editedH)
    val hevcSupported = remember(outW, outH) {
        VideoEnhancerEngine.isVideoEncoderSupported(ExportVideoCodec.H265.mimeType, outW, outH)
    }
    val outputDurationMs = previewConfig.computeOutputDurationMs(source.durationMs)
    val estimatedSizeBytes = previewConfig.estimateOutputSizeBytes(
        target = selectedTarget,
        outputDurationMs = outputDurationMs,
        hasAudio = source.hasAudio
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp)
                .widthIn(max = 520.dp)
                .heightIn(max = 760.dp)
                .testTag("export_config_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = colors.panel,
            border = BorderStroke(1.dp, colors.border.copy(alpha = 0.8f)),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header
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
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(Brush.linearGradient(listOf(CapCutAqua, CapCutMint))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Custom Export Configuration",
                                tint = CapCutDarkInk,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Custom Export Setup",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Configure bitrate, audio codec & container prior to saving",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("export_config_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close export configuration dialog",
                            tint = colors.textSecondary
                        )
                    }
                }

                // Target Resolution Pills (Strictly 2K QHD and 4K UHD only)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TargetResolution.entries.forEach { res ->
                        val active = selectedTarget == res
                        val (rw, rh) = res.computeOutputDimensions(editedW, editedH)
                        val shape = RoundedCornerShape(12.dp)
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(shape)
                                .background(
                                    if (active) colors.accentCyan.copy(alpha = 0.14f) else colors.card
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (active) colors.accentCyan else colors.border.copy(alpha = 0.7f),
                                    shape = shape
                                )
                                .clickable {
                                    val wasPreset = ExportQuality.entries.firstOrNull {
                                        abs(it.mbpsFor(selectedTarget) - bitrateMbps) < 0.25f
                                    }
                                    selectedTarget = res
                                    bitrateMbps = if (wasPreset != null) {
                                        wasPreset.mbpsFor(res)
                                    } else {
                                        bitrateMbps.coerceIn(
                                            EnhancementConfig.minBitrateMbpsFor(res),
                                            EnhancementConfig.maxBitrateMbpsFor(res)
                                        )
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                                .testTag("export_config_res_${if (res == TargetResolution.RES_4K) "4k" else "2k"}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.HighQuality,
                                    contentDescription = res.badge,
                                    tint = if (active) colors.accentCyan else colors.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = res.badge,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) colors.textPrimary else colors.textSecondary,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                            Text(
                                text = "${rw}×${rh}",
                                style = MonoMetricStyle,
                                color = if (active) colors.accentCyan else colors.textSecondary
                            )
                        }
                    }
                }

                // Offline Hardware Compute Engine (GPU / CPU / RAM)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.card,
                    border = BorderStroke(1.dp, colors.border.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Memory,
                                    contentDescription = "Offline hardware engine",
                                    tint = colors.accentCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Offline Hardware",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                            }
                            Text(
                                text = "${hardwareCaps.cpuCores} Cores • ${hardwareCaps.availableRamMb} MB Free",
                                style = MonoMetricStyle,
                                color = colors.accentCyan
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OfflineHardwareMode.entries.forEach { mode ->
                                val isSelected = selectedHardwareMode == mode
                                val modeIcon = when (mode) {
                                    OfflineHardwareMode.GPU -> Icons.Rounded.AutoAwesome
                                    OfflineHardwareMode.CPU -> Icons.Rounded.DeveloperBoard
                                    OfflineHardwareMode.RAM -> Icons.Rounded.Memory
                                }
                                val shape = RoundedCornerShape(10.dp)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(shape)
                                        .background(
                                            if (isSelected) colors.accentCyan.copy(alpha = 0.16f) else colors.panel
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isSelected) colors.accentCyan else colors.border.copy(alpha = 0.6f),
                                            shape = shape
                                        )
                                        .clickable { selectedHardwareMode = mode }
                                        .padding(vertical = 8.dp, horizontal = 6.dp)
                                        .testTag("export_hardware_${mode.name.lowercase()}"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = modeIcon,
                                        contentDescription = mode.label,
                                        tint = if (isSelected) colors.accentCyan else colors.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = mode.shortLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isSelected) colors.textPrimary else colors.textSecondary,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                    Text(
                                        text = when (mode) {
                                            OfflineHardwareMode.GPU -> "GL Shader"
                                            OfflineHardwareMode.CPU -> "${hardwareCaps.cpuCores}T CPU"
                                            OfflineHardwareMode.RAM -> "${hardwareCaps.ramCacheBudgetMb}MB Ring"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSelected) colors.accentCyan else colors.textSecondary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // Export Frame Rate (30 / 60 / 120 FPS)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.card,
                    border = BorderStroke(1.dp, colors.border.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Speed,
                                    contentDescription = "Export frame rate",
                                    tint = colors.accentCyanMid,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Export Frame Rate",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                            }
                            Text(
                                text = "${selectedFrameRate.label} • ${selectedFrameRate.subtitle}",
                                style = MonoMetricStyle,
                                color = colors.accentCyanMid,
                                modifier = Modifier.testTag("export_fps_value_text")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ExportFrameRate.entries.forEach { fpsOption ->
                                val isSelected = selectedFrameRate == fpsOption
                                val shape = RoundedCornerShape(10.dp)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(shape)
                                        .background(
                                            if (isSelected) colors.accentCyanMid.copy(alpha = 0.16f) else colors.panel
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isSelected) colors.accentCyanMid else colors.border.copy(alpha = 0.6f),
                                            shape = shape
                                        )
                                        .clickable { selectedFrameRate = fpsOption }
                                        .padding(vertical = 8.dp, horizontal = 6.dp)
                                        .testTag("export_fps_${fpsOption.fps}"),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = fpsOption.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isSelected) colors.textPrimary else colors.textSecondary,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                    Text(
                                        text = fpsOption.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSelected) colors.accentCyanMid else colors.textSecondary
                                    )
                                }
                            }
                        }

                        androidx.compose.animation.AnimatedVisibility(
                            visible = selectedFrameRate != ExportFrameRate.FPS_30
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Frame Interpolation",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.textSecondary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = selectedInterpolationMode.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.accentCyan,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FrameInterpolationMode.entries.forEach { mode ->
                                        val isModeSelected = selectedInterpolationMode == mode
                                        val modeShape = RoundedCornerShape(10.dp)
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .clip(modeShape)
                                                .background(
                                                    if (isModeSelected) colors.accentCyan.copy(alpha = 0.16f) else colors.panel
                                                )
                                                .border(
                                                    width = 1.dp,
                                                    color = if (isModeSelected) colors.accentCyan else colors.border.copy(alpha = 0.55f),
                                                    shape = modeShape
                                                )
                                                .clickable { selectedInterpolationMode = mode }
                                                .padding(vertical = 8.dp, horizontal = 4.dp)
                                                .testTag("export_interp_${mode.name.lowercase()}"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = mode.shortLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (isModeSelected) colors.textPrimary else colors.textSecondary,
                                                fontWeight = if (isModeSelected) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 1. Target Bitrate Card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.card,
                    border = BorderStroke(1.dp, colors.border.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Speed,
                                    contentDescription = "Target video bitrate",
                                    tint = colors.accentCyanMid,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Target Bitrate",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                            }
                            Text(
                                text = EnhancementConfig.formatBitrateMbps(bitrateMbps),
                                style = MonoMetricStyle,
                                color = colors.accentCyan,
                                modifier = Modifier.testTag("export_bitrate_value_text")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ExportQuality.entries.forEach { preset ->
                                val presetMbps = preset.mbpsFor(selectedTarget)
                                val isSelected = abs(bitrateMbps - presetMbps) < 0.4f
                                val shape = RoundedCornerShape(10.dp)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(shape)
                                        .background(
                                            if (isSelected) colors.accentCyanMid.copy(alpha = 0.16f)
                                            else colors.panel
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isSelected) colors.accentCyanMid else colors.border.copy(alpha = 0.6f),
                                            shape = shape
                                        )
                                        .clickable { bitrateMbps = presetMbps }
                                        .padding(vertical = 8.dp, horizontal = 6.dp)
                                        .testTag("export_bitrate_preset_${preset.name.lowercase()}"),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isSelected) colors.textPrimary else colors.textSecondary,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                    Text(
                                        text = "${presetMbps.roundToInt()} Mbps",
                                        style = MonoMetricStyle,
                                        color = if (isSelected) colors.accentCyanMid else colors.textSecondary
                                    )
                                }
                            }
                        }

                        Slider(
                            value = bitrateMbps.coerceIn(minMbps, maxMbps),
                            onValueChange = { raw ->
                                val step = if (selectedTarget == TargetResolution.RES_4K) 2f else 1f
                                val snapped = ((raw / step).roundToInt() * step).coerceIn(minMbps, maxMbps)
                                bitrateMbps = snapped
                            },
                            valueRange = minMbps..maxMbps,
                            modifier = Modifier.testTag("export_target_bitrate_slider"),
                            colors = SliderDefaults.colors(
                                thumbColor = colors.accentCyan,
                                activeTrackColor = colors.accentCyanMid,
                                inactiveTrackColor = colors.trackInactive
                            )
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${minMbps.roundToInt()} Mbps (Compact)",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                            Text(
                                text = "${maxMbps.roundToInt()} Mbps (Master)",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                        }
                        Text(
                            text = selectedVideoCodec.bitrateEfficiencyNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accentCyanMid,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("export_bitrate_efficiency_note")
                        )
                    }
                }

                // 1b. Video Encoder Selector (H.264 vs H.265 / HEVC)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.card,
                    border = BorderStroke(1.dp, colors.border.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.HighQuality,
                                    contentDescription = "Video encoder",
                                    tint = colors.accentCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Video Encoder",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                            }
                            Text(
                                text = selectedVideoCodec.shortLabel,
                                style = MonoMetricStyle,
                                color = colors.accentCyan,
                                modifier = Modifier.testTag("export_video_codec_value_text")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ExportVideoCodec.entries.forEach { codec ->
                                val isSelected = selectedVideoCodec == codec
                                val isHevc = codec == ExportVideoCodec.H265
                                val shape = RoundedCornerShape(12.dp)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(shape)
                                        .background(
                                            if (isSelected) colors.accentCyan.copy(alpha = 0.15f)
                                            else colors.panel
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isSelected) colors.accentCyan else colors.border.copy(alpha = 0.65f),
                                            shape = shape
                                        )
                                        .clickable {
                                            selectedVideoCodec = codec
                                            val (resolvedContainer, containerNote) = ExportContainerFormat.resolveWithVideoCodecSelection(
                                                currentContainer = selectedContainer,
                                                desiredVideo = codec
                                            )
                                            selectedContainer = resolvedContainer
                                            val (resolvedAudio, audioNote) = ExportContainerFormat.resolveWithContainerSelection(
                                                desiredContainer = resolvedContainer,
                                                currentAudio = selectedAudioCodec
                                            )
                                            selectedAudioCodec = resolvedAudio
                                            compatibilityNote = when {
                                                containerNote != null && audioNote != null ->
                                                    "$containerNote Audio also switched to AAC."
                                                containerNote != null -> containerNote
                                                isHevc && !hevcSupported ->
                                                    "This device does not report ${outW}×${outH} HEVC encoding — export will safely fall back to H.264."
                                                else -> null
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("export_video_codec_${codec.name.lowercase()}"),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = codec.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (isSelected) colors.textPrimary else colors.textSecondary,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = "${codec.label} selected",
                                                tint = colors.accentCyan,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = when {
                                            codec == ExportVideoCodec.H264 -> "AVC • Universal MP4 / MKV"
                                            hevcSupported -> "HW Ready • MP4 Only"
                                            else -> "Fallback H.264 • MP4 Only"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isHevc && !hevcSupported) colors.accentBlue else colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Audio Codec Selector (AAC vs PCM)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.card,
                    border = BorderStroke(1.dp, colors.border.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Audiotrack,
                                    contentDescription = "Audio codec",
                                    tint = colors.accentCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Audio Codec",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                            }
                            Text(
                                text = if (hasEffectiveAudio) selectedAudioCodec.shortLabel else "Muted",
                                style = MonoMetricStyle,
                                color = if (hasEffectiveAudio) colors.accentCyan else colors.textSecondary
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ExportAudioCodec.entries.forEach { codec ->
                                val isSelected = selectedAudioCodec == codec
                                val shape = RoundedCornerShape(12.dp)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(shape)
                                        .background(
                                            when {
                                                !hasEffectiveAudio -> colors.panel.copy(alpha = 0.5f)
                                                isSelected -> colors.accentCyan.copy(alpha = 0.15f)
                                                else -> colors.panel
                                            }
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isSelected && hasEffectiveAudio) colors.accentCyan else colors.border.copy(alpha = 0.65f),
                                            shape = shape
                                        )
                                        .clickable(enabled = hasEffectiveAudio) {
                                            selectedAudioCodec = codec
                                            val (resolvedContainer, containerNote) = ExportContainerFormat.resolveWithAudioSelection(
                                                currentContainer = selectedContainer,
                                                desiredAudio = codec
                                            )
                                            selectedContainer = resolvedContainer
                                            val (resolvedVideo, videoNote) = ExportContainerFormat.resolveVideoWithContainerSelection(
                                                desiredContainer = resolvedContainer,
                                                currentVideo = selectedVideoCodec
                                            )
                                            selectedVideoCodec = resolvedVideo
                                            compatibilityNote = when {
                                                containerNote != null && videoNote != null ->
                                                    "$containerNote Encoder also switched to H.264."
                                                else -> containerNote ?: videoNote
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("export_audio_codec_${codec.name.lowercase()}"),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = codec.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (isSelected && hasEffectiveAudio) colors.textPrimary else colors.textSecondary,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (isSelected && hasEffectiveAudio) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = "${codec.label} selected",
                                                tint = colors.accentCyan,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (codec == ExportAudioCodec.AAC) "Compressed • 192 kbps" else "16-bit LPCM • Lossless",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Container Format Selector (MP4 vs MKV)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.card,
                    border = BorderStroke(1.dp, colors.border.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Movie,
                                    contentDescription = "Container format",
                                    tint = colors.accentCyanMid,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Container Format",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                            }
                            Text(
                                text = ".${selectedContainer.extension}",
                                style = MonoMetricStyle,
                                color = colors.accentCyanMid
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ExportContainerFormat.entries.forEach { container ->
                                val isSelected = selectedContainer == container
                                val shape = RoundedCornerShape(12.dp)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(shape)
                                        .background(
                                            if (isSelected) colors.accentCyanMid.copy(alpha = 0.16f)
                                            else colors.panel
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isSelected) colors.accentCyanMid else colors.border.copy(alpha = 0.65f),
                                            shape = shape
                                        )
                                        .clickable {
                                            selectedContainer = container
                                            val (resolvedAudio, audioNote) = ExportContainerFormat.resolveWithContainerSelection(
                                                desiredContainer = container,
                                                currentAudio = selectedAudioCodec
                                            )
                                            selectedAudioCodec = resolvedAudio
                                            val (resolvedVideo, videoNote) = ExportContainerFormat.resolveVideoWithContainerSelection(
                                                desiredContainer = container,
                                                currentVideo = selectedVideoCodec
                                            )
                                            selectedVideoCodec = resolvedVideo
                                            compatibilityNote = audioNote ?: videoNote
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("export_container_${container.name.lowercase()}"),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = container.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (isSelected) colors.textPrimary else colors.textSecondary,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = "${container.label} selected",
                                                tint = colors.accentCyanMid,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (container == ExportContainerFormat.MP4) "ISO BMFF • H.264 / HEVC" else "Matroska • H.264 • AAC/PCM",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(visible = compatibilityNote != null) {
                            compatibilityNote?.let { note ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.accentBlue.copy(alpha = 0.12f))
                                        .border(1.dp, colors.accentBlue.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = "Format compatibility info",
                                        tint = colors.accentBlue,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                // Live Output Summary Strip
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.elevated,
                    border = BorderStroke(1.dp, colors.border.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val fpsText = if (selectedFrameRate != ExportFrameRate.FPS_30 &&
                                selectedInterpolationMode != FrameInterpolationMode.BLEND
                            ) {
                                "${selectedFrameRate.fps} FPS (${selectedInterpolationMode.shortLabel})"
                            } else {
                                "${selectedFrameRate.fps} FPS"
                            }
                            Text(
                                text = "${selectedContainer.label} • ${outW}×${outH} • $fpsText • ${EnhancementConfig.formatBitrateMbps(bitrateMbps)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "~${VideoMetadataExtractor.formatFileSize(estimatedSizeBytes)}",
                                style = MonoMetricStyle,
                                color = colors.accentCyan,
                                modifier = Modifier.testTag("export_estimated_size_text")
                            )
                        }
                        val audioLabel = if (hasEffectiveAudio) selectedAudioCodec.label else "Muted"
                        val effectiveCodecSummary = if (selectedVideoCodec == ExportVideoCodec.H265 && !hevcSupported) {
                            "HEVC→H.264"
                        } else {
                            selectedVideoCodec.shortLabel
                        }
                        Text(
                            text = "$effectiveCodecSummary (${selectedHardwareMode.shortLabel})  •  $audioLabel Audio  •  ${VideoMetadataExtractor.formatDuration(outputDurationMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                        if (hasEffectiveAudio) {
                            val cleanupTags = buildList {
                                if (initialConfig.audioDenoise != com.example.model.AudioDenoiseMode.OFF) {
                                    add("Noise NR ${initialConfig.audioDenoise.label}")
                                }
                                if (initialConfig.audioNormalization != com.example.model.AudioNormalizationMode.OFF) {
                                    add("Norm ${initialConfig.audioNormalization.label}")
                                }
                                if (initialConfig.vocalClarity != com.example.model.VocalClarityMode.OFF) {
                                    add("Voice ${initialConfig.vocalClarity.label}")
                                }
                            }
                            if (cleanupTags.isNotEmpty()) {
                                Text(
                                    text = "Audio Cleanup: ${cleanupTags.joinToString(" • ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.accentCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("export_audio_cleanup_summary")
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = colors.border.copy(alpha = 0.5f))

                // Dialog Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(0.85f)
                            .height(50.dp)
                            .testTag("export_config_cancel_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textSecondary)
                    ) {
                        Text(
                            text = "Cancel",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    val ctaShape = RoundedCornerShape(14.dp)
                    Box(
                        modifier = Modifier
                            .weight(1.35f)
                            .height(50.dp)
                            .clip(ctaShape)
                            .background(Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint)))
                            .clickable {
                                onConfirmExport(
                                    selectedTarget,
                                    bitrateMbps,
                                    selectedAudioCodec,
                                    selectedContainer,
                                    selectedHardwareMode,
                                    selectedFrameRate,
                                    selectedInterpolationMode,
                                    selectedVideoCodec
                                )
                            }
                            .padding(horizontal = 14.dp)
                            .testTag("export_config_confirm_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$confirmButtonLabel (.${selectedContainer.extension})",
                            style = MaterialTheme.typography.labelLarge,
                            color = CapCutDarkInk,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
