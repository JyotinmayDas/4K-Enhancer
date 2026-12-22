package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.BlurOff
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AudioCleanupPreset
import com.example.model.AudioDenoiseMode
import com.example.model.AudioNormalizationMode
import com.example.model.ClarityAnalysisState
import com.example.model.ClarityTier
import com.example.model.ColorGradingPreset
import com.example.model.DeblurMode
import com.example.model.EnhancementConfig
import com.example.model.EnhancementPresetProfile
import com.example.model.ExportFrameRate
import com.example.model.FrameInterpolationMode
import com.example.model.ExportQuality
import com.example.model.HardwareComputeCapabilities
import com.example.model.OfflineHardwareMode
import com.example.model.PerformanceMode
import com.example.model.StabilizationMode
import com.example.model.TargetResolution
import com.example.model.ThermalLevel
import com.example.model.ThermalSnapshot
import com.example.model.VideoMetadata
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Primary "Video Enhancer" option button. Clicking reveals:
 * 1) Offline Compute Engine (GPU Hardware / Offline CPU / RAM Buffer) with live cores & RAM info
 * 2) Export Frame Rate (30 FPS / 60 FPS / 120 FPS)
 * 3) Strictly 2 Upscale Options: 2K Upscale (QHD) or 4K Upscale (UHD)
 */
@Composable
fun EnhanceActionButtonsSection(
    source: VideoMetadata,
    config: EnhancementConfig = EnhancementConfig(),
    onHardwareModeChange: (OfflineHardwareMode) -> Unit = {},
    onTargetFrameRateChange: (ExportFrameRate) -> Unit = {},
    onFrameInterpolationModeChange: (FrameInterpolationMode) -> Unit = {},
    onEnhance2K: () -> Unit,
    onEnhance4K: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    val context = LocalContext.current
    val hardwareCaps = remember(context) { HardwareComputeCapabilities.inspect(context) }
    var enhancerOptionsExpanded by rememberSaveable { mutableStateOf(false) }

    val (editedW, editedH) = config.computeEditedSourceDimensions(source.displayWidth, source.displayHeight)
    val (w2k, h2k) = TargetResolution.RES_2K.computeOutputDimensions(editedW, editedH)
    val (w4k, h4k) = TargetResolution.RES_4K.computeOutputDimensions(editedW, editedH)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Primary "Video Enhancer" option button
        val ctaShape = RoundedCornerShape(16.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clip(ctaShape)
                .background(Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint)))
                .border(1.dp, CapCutAqua, ctaShape)
                .clickable { enhancerOptionsExpanded = !enhancerOptionsExpanded }
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("video_enhancer_option_button"),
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
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(CapCutDarkInk.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = "Video Enhancer options",
                        tint = CapCutDarkInk,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Video Enhancer",
                        style = MaterialTheme.typography.titleMedium,
                        color = CapCutDarkInk,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    val fpsSummary = if (config.targetFrameRate != ExportFrameRate.FPS_30 &&
                        config.frameInterpolationMode != FrameInterpolationMode.BLEND
                    ) {
                        "${config.targetFrameRate.fps} FPS ${config.frameInterpolationMode.shortLabel}"
                    } else {
                        "${config.targetFrameRate.fps} FPS"
                    }
                    Text(
                        text = if (enhancerOptionsExpanded) {
                            "Choose 2K or 4K upscale • ${config.hardwareMode.shortLabel} • $fpsSummary"
                        } else {
                            "Tap to select 2K / 4K upscale • ${config.hardwareMode.shortLabel} • $fpsSummary"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = CapCutDarkInk.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Icon(
                imageVector = if (enhancerOptionsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (enhancerOptionsExpanded) "Hide upscale options" else "Show 2K and 4K upscale options",
                tint = CapCutDarkInk,
                modifier = Modifier.size(24.dp)
            )
        }

        AnimatedVisibility(
            visible = enhancerOptionsExpanded,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.card,
                border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.45f)),
                modifier = Modifier.testTag("video_enhancer_expanded_panel")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Offline Hardware Compute Engine (GPU / CPU / RAM)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Memory,
                                    contentDescription = "Offline hardware engine",
                                    tint = colors.accentCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Offline Hardware Engine",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = "${hardwareCaps.cpuCores} Cores • ${hardwareCaps.availableRamMb} MB Free RAM",
                                style = MonoMetricStyle,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OfflineHardwareMode.entries.forEach { mode ->
                                val selected = config.hardwareMode == mode
                                val modeIcon = when (mode) {
                                    OfflineHardwareMode.GPU -> Icons.Rounded.AutoAwesome
                                    OfflineHardwareMode.CPU -> Icons.Rounded.DeveloperBoard
                                    OfflineHardwareMode.RAM -> Icons.Rounded.Memory
                                }
                                val chipShape = RoundedCornerShape(12.dp)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(chipShape)
                                        .background(
                                            if (selected) colors.accentCyan.copy(alpha = 0.16f) else colors.panel
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (selected) colors.accentCyan else colors.border.copy(alpha = 0.65f),
                                            shape = chipShape
                                        )
                                        .clickable { onHardwareModeChange(mode) }
                                        .padding(vertical = 8.dp, horizontal = 6.dp)
                                        .testTag("enhancer_hardware_${mode.name.lowercase()}"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = modeIcon,
                                        contentDescription = mode.label,
                                        tint = if (selected) colors.accentCyan else colors.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = mode.shortLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) colors.textPrimary else colors.textSecondary,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = when (mode) {
                                            OfflineHardwareMode.GPU -> "GL Shader"
                                            OfflineHardwareMode.CPU -> "${hardwareCaps.cpuCores}T Offline"
                                            OfflineHardwareMode.RAM -> "${hardwareCaps.ramCacheBudgetMb}MB Ring"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) colors.accentCyan else colors.textSecondary.copy(alpha = 0.78f),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = colors.border.copy(alpha = 0.55f))

                    // 2. Export Frame Rate Selector (30 / 60 / 120 FPS)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Speed,
                                    contentDescription = "Export frame rate",
                                    tint = colors.accentCyanMid,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Export Frame Rate",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = "${config.targetFrameRate.label} • ${config.targetFrameRate.subtitle}",
                                style = MonoMetricStyle,
                                color = colors.accentCyanMid
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ExportFrameRate.entries.forEach { fpsOption ->
                                val selected = config.targetFrameRate == fpsOption
                                val chipShape = RoundedCornerShape(12.dp)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(chipShape)
                                        .background(
                                            if (selected) colors.accentCyanMid.copy(alpha = 0.16f) else colors.panel
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (selected) colors.accentCyanMid else colors.border.copy(alpha = 0.65f),
                                            shape = chipShape
                                        )
                                        .clickable { onTargetFrameRateChange(fpsOption) }
                                        .padding(vertical = 8.dp, horizontal = 6.dp)
                                        .testTag("enhancer_fps_${fpsOption.fps}"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = fpsOption.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) colors.textPrimary else colors.textSecondary,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = fpsOption.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) colors.accentCyanMid else colors.textSecondary.copy(alpha = 0.78f),
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(visible = config.targetFrameRate != ExportFrameRate.FPS_30) {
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
                                        text = config.frameInterpolationMode.subtitle,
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
                                        val isModeSelected = config.frameInterpolationMode == mode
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
                                                .clickable { onFrameInterpolationModeChange(mode) }
                                                .padding(vertical = 8.dp, horizontal = 4.dp)
                                                .testTag("enhancer_interp_${mode.name.lowercase()}"),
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

                    HorizontalDivider(color = colors.border.copy(alpha = 0.55f))

                    // 3. Strictly 2 Upscale Options: 2K or 4K
                    Text(
                        text = "Select Upscale Resolution",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GradientEnhanceTile(
                            title = "2K UPSCALE",
                            dimensions = "$w2k × $h2k • ${config.targetFrameRate.fps} FPS",
                            subtitle = "QHD • ${config.hardwareMode.shortLabel}",
                            icon = Icons.Rounded.HighQuality,
                            gradientColors = listOf(colors.elevated, colors.panel),
                            borderColor = colors.border,
                            contentTint = colors.textPrimary,
                            secondaryTint = colors.accentCyan,
                            iconBadgeBg = colors.accentCyan.copy(alpha = 0.14f),
                            testTag = "enhance_to_2k_button",
                            onClick = onEnhance2K,
                            modifier = Modifier.weight(1f)
                        )

                        GradientEnhanceTile(
                            title = "4K UPSCALE",
                            dimensions = "$w4k × $h4k • ${config.targetFrameRate.fps} FPS",
                            subtitle = "UHD • ${config.hardwareMode.shortLabel}",
                            icon = Icons.Rounded.AutoAwesome,
                            gradientColors = listOf(CapCutAqua, CapCutMint),
                            borderColor = CapCutAqua,
                            contentTint = CapCutDarkInk,
                            secondaryTint = CapCutDarkInk.copy(alpha = 0.85f),
                            iconBadgeBg = CapCutDarkInk.copy(alpha = 0.14f),
                            testTag = "enhance_to_4k_button",
                            onClick = onEnhance4K,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GradientEnhanceTile(
    title: String,
    dimensions: String,
    subtitle: String,
    icon: ImageVector,
    gradientColors: List<Color>,
    borderColor: Color,
    contentTint: Color,
    secondaryTint: Color,
    iconBadgeBg: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    val iconTint = if (contentTint == CapCutDarkInk) CapCutDarkInk else StudioTheme.colors.accentCyan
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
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
                    tint = iconTint,
                    modifier = Modifier.size(19.dp)
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = secondaryTint,
                fontWeight = FontWeight.SemiBold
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
                text = dimensions,
                style = MonoMetricStyle,
                color = secondaryTint
            )
        }
    }
}

/**
 * Clean CPU / GPU Thermal Limit card used inside the Performance bottom sheet and quick controls.
 */
@Composable
fun ThermalLimitCard(
    performanceMode: PerformanceMode,
    powerSaveMode: Boolean,
    autoThermalGuard: Boolean,
    thermalSnapshot: ThermalSnapshot,
    onPerformanceModeChange: (PerformanceMode) -> Unit,
    onPowerSaveModeToggle: (Boolean) -> Unit,
    onAutoThermalGuardToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    val powerProfile = com.example.model.ProcessingPowerProfile.resolve(
        powerSaveMode = powerSaveMode,
        performanceMode = performanceMode
    )
    val tempColor = when (thermalSnapshot.thermalLevel) {
        ThermalLevel.COOL -> colors.success
        ThermalLevel.WARM -> colors.warning
        ThermalLevel.HOT, ThermalLevel.CRITICAL -> colors.error
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.card,
        border = BorderStroke(
            width = 1.dp,
            color = if (powerSaveMode) colors.success.copy(alpha = 0.55f) else colors.border.copy(alpha = 0.7f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "CPU / GPU Limit",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary
                )

                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.panel)
                        .border(1.dp, tempColor.copy(alpha = 0.45f), CircleShape)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeviceThermostat,
                        contentDescription = "Device temperature",
                        tint = tempColor,
                        modifier = Modifier.size(13.dp)
                    )
                    val tempText = thermalSnapshot.temperatureCelsius?.let {
                        String.format(Locale.US, "%.1f°C • %s", it, thermalSnapshot.thermalLevel.label)
                    } ?: thermalSnapshot.thermalLevel.label
                    Text(
                        text = tempText,
                        style = MaterialTheme.typography.labelSmall,
                        color = tempColor
                    )
                }
            }

            // Dedicated Power Save Toggle Card (Thread Cap + Lowered Background Task Priority)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (powerSaveMode) colors.success.copy(alpha = 0.12f) else colors.panel,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (powerSaveMode) colors.success.copy(alpha = 0.65f) else colors.border.copy(alpha = 0.7f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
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
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (powerSaveMode) colors.success.copy(alpha = 0.2f)
                                        else colors.card
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BatterySaver,
                                    contentDescription = "Power Save mode",
                                    tint = if (powerSaveMode) colors.success else colors.textSecondary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "Power Save",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Caps worker threads & lowers background priority to stop overheating",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (powerSaveMode) colors.success else colors.textSecondary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = powerSaveMode,
                            onCheckedChange = onPowerSaveModeToggle,
                            modifier = Modifier.testTag("power_save_mode_toggle"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = colors.success,
                                uncheckedThumbColor = colors.textSecondary,
                                uncheckedTrackColor = colors.card,
                                uncheckedBorderColor = colors.border
                            )
                        )
                    }

                    // Live Worker Thread Count, Priority & GPU Kernel Readout
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PowerBudgetPill(
                            label = "Threads",
                            value = "${powerProfile.workerThreadCount} / ${powerProfile.totalCpuCores}",
                            accent = if (powerSaveMode) colors.success else colors.accentCyan,
                            modifier = Modifier.weight(1f)
                        )
                        PowerBudgetPill(
                            label = "Priority",
                            value = powerProfile.priorityLabel,
                            accent = if (powerSaveMode) colors.success else colors.accentCyanMid,
                            modifier = Modifier.weight(1.25f)
                        )
                        PowerBudgetPill(
                            label = "GPU Pass",
                            value = if (powerProfile.useLightweightGpuKernel) "Eco Cool" else "Full",
                            accent = if (powerProfile.useLightweightGpuKernel) colors.success else colors.accentBlue,
                            modifier = Modifier.weight(0.95f)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PerformanceMode.entries.forEach { mode ->
                    val selected = !powerSaveMode && performanceMode == mode
                    val accent = when (mode) {
                        PerformanceMode.ECO_COOL -> colors.success
                        PerformanceMode.BALANCED -> colors.accentCyan
                        PerformanceMode.MAX_SPEED -> colors.accentCyanMid
                    }
                    val modeIcon = when (mode) {
                        PerformanceMode.ECO_COOL -> Icons.Rounded.BatterySaver
                        PerformanceMode.BALANCED -> Icons.Rounded.Speed
                        PerformanceMode.MAX_SPEED -> Icons.Rounded.Bolt
                    }
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(shape)
                            .background(if (selected) accent.copy(alpha = 0.16f) else colors.panel)
                            .border(
                                width = 1.dp,
                                color = if (selected) accent else colors.border.copy(alpha = 0.65f),
                                shape = shape
                            )
                            .clickable { onPerformanceModeChange(mode) }
                            .padding(vertical = 10.dp, horizontal = 6.dp)
                            .testTag("performance_mode_${mode.name.lowercase()}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = modeIcon,
                            contentDescription = mode.label,
                            tint = if (selected) accent else colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) colors.textPrimary else colors.textSecondary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = mode.capSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) accent else colors.textSecondary.copy(alpha = 0.7f),
                            maxLines = 1
                        )
                    }
                }
            }

            Text(
                text = if (powerSaveMode) {
                    "Power Save active: worker pool capped to ${powerProfile.workerThreadCount} thread(s), lowest background priority (nice +19), 24 fps encoder rate cap & extra GPU cooldown."
                } else {
                    performanceMode.description
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (powerSaveMode) colors.success else colors.textSecondary
            )

            HorizontalDivider(color = colors.border.copy(alpha = 0.55f))

            FilterToggleRow(
                icon = Icons.Rounded.DeviceThermostat,
                title = "Auto Thermal Guard",
                subtitle = "Throttle automatically if phone warms above 40°C",
                checked = autoThermalGuard,
                onCheckedChange = onAutoThermalGuardToggle,
                testTag = "auto_thermal_guard_toggle"
            )
        }
    }
}

@Composable
private fun PowerBudgetPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.card)
            .border(1.dp, colors.border.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Streamlined tuning controls: Strength + compact Auto-Sharp clarity status + collapsible Advanced Filters.
 * Keeps the main screen simple and breathable while preserving 100% of fine-grained filters.
 */
@Composable
fun EnhancementTuningPanel(
    config: EnhancementConfig,
    hasAudio: Boolean,
    clarityState: ClarityAnalysisState,
    onStrengthChange: (Float) -> Unit,
    onLanczosToggle: (Boolean) -> Unit,
    onStabilizationChange: (StabilizationMode) -> Unit,
    onDeblurChange: (DeblurMode) -> Unit,
    onAutoUnsharpToggle: (Boolean) -> Unit,
    onReanalyzeClarity: () -> Unit,
    onSharpenChange: (Float) -> Unit,
    onDenoiseChange: (Float) -> Unit,
    onTemporalDenoiseChange: (Float) -> Unit = {},
    onTemporalDenoisePreviewToggle: (Boolean) -> Unit = {},
    onApplyPresetProfile: (EnhancementPresetProfile) -> Unit = {},
    onApplyColorGradingPreset: (ColorGradingPreset) -> Unit = {},
    onContrastChange: (Float) -> Unit,
    onSaturationChange: (Float) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onQualityChange: (ExportQuality) -> Unit,
    onPreserveAudioToggle: (Boolean) -> Unit,
    onAudioDenoiseChange: (AudioDenoiseMode) -> Unit = {},
    onAudioNormalizationChange: (AudioNormalizationMode) -> Unit = {},
    onApplyAudioCleanupPreset: (AudioCleanupPreset) -> Unit = {},
    onOpenAudioEditor: () -> Unit = {},
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    var filtersExpanded by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // One-Tap Enhancement Preset Profiles Carousel
        EnhancementProfilesCard(
            config = config,
            onSelectProfile = onApplyPresetProfile
        )

        // Unified Quick Settings Card (Strength + Auto-Unsharp Clarity)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border.copy(alpha = 0.7f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Strength Header & Slider
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Enhancement Strength",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "${(config.strength * 100).roundToInt()}%",
                            style = MonoMetricStyle,
                            color = colors.accentCyanMid
                        )
                    }

                    Slider(
                        value = config.strength,
                        onValueChange = onStrengthChange,
                        valueRange = 0f..1f,
                        modifier = Modifier.testTag("enhancement_strength_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = colors.accentCyanMid,
                            activeTrackColor = colors.accentCyanMid,
                            inactiveTrackColor = colors.trackInactive
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StrengthPresetChip(
                            label = "Subtle",
                            selected = (config.strength * 100).roundToInt() in 35..45,
                            onClick = { onStrengthChange(0.40f) },
                            modifier = Modifier.weight(1f)
                        )
                        StrengthPresetChip(
                            label = "Balanced",
                            selected = (config.strength * 100).roundToInt() in 70..80,
                            onClick = { onStrengthChange(0.75f) },
                            modifier = Modifier.weight(1f)
                        )
                        StrengthPresetChip(
                            label = "Ultra",
                            selected = (config.strength * 100).roundToInt() >= 95,
                            onClick = { onStrengthChange(1.0f) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                HorizontalDivider(color = colors.border.copy(alpha = 0.55f))

                // Compact Auto-Unsharp Clarity Row
                CompactAutoUnsharpRow(
                    clarityState = clarityState,
                    autoUnsharpEnabled = config.autoUnsharpEnabled,
                    currentSharpenAmount = config.sharpenAmount,
                    onAutoUnsharpToggle = onAutoUnsharpToggle,
                    onReanalyze = onReanalyzeClarity
                )

                HorizontalDivider(color = colors.border.copy(alpha = 0.55f))

                // Compact Video Stabilization (Deshake) Selector
                CompactStabilizationSection(
                    selectedMode = config.stabilizationMode,
                    onModeSelected = onStabilizationChange
                )

                HorizontalDivider(color = colors.border.copy(alpha = 0.55f))

                // Compact Motion De-Blur Selector
                CompactDeblurSection(
                    selectedMode = config.deblurMode,
                    onModeSelected = onDeblurChange
                )
            }
        }

        // AI Temporal Denoise Card (Low-Light Grain Removal + Real-Time Preview Toggle)
        AiTemporalDenoiseCard(
            amount = config.temporalDenoiseAmount,
            previewEnabled = config.temporalDenoisePreviewEnabled,
            tierLabel = config.temporalDenoiseTierLabel,
            onAmountChange = onTemporalDenoiseChange,
            onPreviewToggle = onTemporalDenoisePreviewToggle
        )

        // Audio Cleanup Card (Background Noise Reduction + Auto Volume Normalization)
        AudioCleanupCard(
            config = config,
            hasAudio = hasAudio,
            onApplyPreset = onApplyAudioCleanupPreset,
            onAudioDenoiseChange = onAudioDenoiseChange,
            onAudioNormalizationChange = onAudioNormalizationChange,
            onOpenMoreAudioControls = onOpenAudioEditor
        )

        // Collapsible Advanced Filters & Export Quality Accordion (Collapsed by default for clean UI)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border.copy(alpha = 0.7f))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { filtersExpanded = !filtersExpanded }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("toggle_filters_accordion"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Advanced filters and quality",
                            tint = colors.accentCyanMid,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "Filters & Export Quality",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary
                            )
                            val containerLabel = config.effectiveExportContainer().label
                            val audioLabel = if (config.preserveAudio) config.exportAudioCodec.label else "Muted"
                            Text(
                                text = "${config.hardwareMode.shortLabel} • ${config.targetFrameRate.fps} FPS • $containerLabel • $audioLabel • ${config.activeFilterSummary().take(2).joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Icon(
                        imageVector = if (filtersExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (filtersExpanded) "Collapse filters" else "Expand filters",
                        tint = colors.textSecondary
                    )
                }

                AnimatedVisibility(
                    visible = filtersExpanded,
                    enter = expandVertically(),
                    exit = shrinkVertically()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HorizontalDivider(color = colors.border.copy(alpha = 0.55f))

                        FilterToggleRow(
                            icon = Icons.Rounded.ZoomOutMap,
                            title = "Lanczos Upscaling",
                            subtitle = "High-precision sharp resampling",
                            checked = config.lanczosEnabled,
                            onCheckedChange = onLanczosToggle,
                            testTag = "lanczos_toggle"
                        )

                        FilterSliderRow(
                            icon = Icons.Rounded.Hd,
                            label = if (config.autoUnsharpEnabled) "Sharpen (Auto)" else "Sharpen",
                            valueText = "${(config.sharpenAmount * 100).roundToInt()}%",
                            value = config.sharpenAmount,
                            range = 0f..1f,
                            accentColor = colors.accentCyanMid,
                            onValueChange = onSharpenChange,
                            testTag = "sharpen_slider"
                        )

                        FilterSliderRow(
                            icon = Icons.Rounded.Grain,
                            label = "Denoise",
                            valueText = "${(config.denoiseAmount * 100).roundToInt()}%",
                            value = config.denoiseAmount,
                            range = 0f..1f,
                            accentColor = colors.accentBlue,
                            onValueChange = onDenoiseChange,
                            testTag = "denoise_slider"
                        )

                        // Quick Cinematic Color Grading Presets Row (Cinematic, Warm, Cool, Vivid)
                        val activeColorGrade = remember(config) { ColorGradingPreset.matchConfig(config) }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Color Grade",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.textSecondary
                                )
                                Text(
                                    text = activeColorGrade?.label ?: "Custom",
                                    style = MonoMetricStyle,
                                    color = if (activeColorGrade != null) colors.accentCyan else colors.textSecondary
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ColorGradingPreset.entries.forEach { preset ->
                                    val selected = activeColorGrade == preset
                                    val chipShape = RoundedCornerShape(10.dp)
                                    val swatchBrush = remember(preset) {
                                        Brush.horizontalGradient(preset.swatchColors.map { Color(it) })
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .clip(chipShape)
                                            .background(
                                                if (selected) colors.accentCyan.copy(alpha = 0.16f)
                                                else colors.panel
                                            )
                                            .border(
                                                width = 1.dp,
                                                color = if (selected) colors.accentCyan else colors.border.copy(alpha = 0.65f),
                                                shape = chipShape
                                            )
                                            .clickable { onApplyColorGradingPreset(preset) }
                                            .padding(horizontal = 6.dp, vertical = 7.dp)
                                            .testTag("enhance_color_grade_${preset.name.lowercase()}"),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(CircleShape)
                                                .background(swatchBrush)
                                        )
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) colors.textPrimary else colors.textSecondary,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        FilterSliderRow(
                            icon = Icons.Rounded.Contrast,
                            label = "Contrast",
                            valueText = formatSignedPercent(config.contrastDelta),
                            value = config.contrastDelta,
                            range = -0.30f..0.40f,
                            accentColor = colors.accentCyan,
                            onValueChange = onContrastChange,
                            testTag = "contrast_slider"
                        )

                        FilterSliderRow(
                            icon = Icons.Rounded.ColorLens,
                            label = "Saturation",
                            valueText = formatSignedPercent(config.saturationDelta),
                            value = config.saturationDelta,
                            range = -0.30f..0.40f,
                            accentColor = colors.accentCyanMid,
                            onValueChange = onSaturationChange,
                            testTag = "saturation_slider"
                        )

                        FilterSliderRow(
                            icon = Icons.Rounded.Brightness6,
                            label = "Brightness",
                            valueText = formatSignedPercent(config.brightnessDelta),
                            value = config.brightnessDelta,
                            range = -0.25f..0.25f,
                            accentColor = colors.accentBlue,
                            onValueChange = onBrightnessChange,
                            testTag = "brightness_slider"
                        )

                        HorizontalDivider(color = colors.border.copy(alpha = 0.55f))

                        // Export Quality Selector
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "${config.effectiveExportContainer().label} Quality (H.264 / ${config.exportAudioCodec.label})",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ExportQuality.entries.forEach { quality ->
                                    val selected = config.exportQuality == quality && config.customBitrateMbps == null
                                    val shape = RoundedCornerShape(12.dp)
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .clip(shape)
                                            .background(if (selected) colors.elevated else colors.panel)
                                            .border(
                                                width = 1.dp,
                                                color = if (selected) colors.accentCyanMid else colors.border.copy(alpha = 0.65f),
                                                shape = shape
                                            )
                                            .clickable { onQualityChange(quality) }
                                            .padding(vertical = 9.dp, horizontal = 6.dp)
                                            .testTag("quality_${quality.name.lowercase()}"),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = quality.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) colors.textPrimary else colors.textSecondary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }

                        FilterToggleRow(
                            icon = Icons.Rounded.MusicNote,
                            title = "Keep Original Audio",
                            subtitle = if (hasAudio) "Preserve ${config.exportAudioCodec.label} audio track" else "No audio track in source",
                            checked = config.preserveAudio && hasAudio,
                            enabled = hasAudio,
                            onCheckedChange = onPreserveAudioToggle,
                            testTag = "preserve_audio_toggle"
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = onReset,
                                modifier = Modifier.testTag("reset_filters_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Reset filters",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Reset Defaults",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactAutoUnsharpRow(
    clarityState: ClarityAnalysisState,
    autoUnsharpEnabled: Boolean,
    currentSharpenAmount: Float,
    onAutoUnsharpToggle: (Boolean) -> Unit,
    onReanalyze: () -> Unit
) {
    val colors = StudioTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = "Auto sharp clarity",
                    tint = colors.accentCyanMid,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = "Auto-Sharp Clarity",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Medium
                    )
                    val statusLine = when (clarityState) {
                        is ClarityAnalysisState.Analyzing -> "Analyzing frames..."
                        is ClarityAnalysisState.Completed -> {
                            val a = clarityState.analysis
                            val recPct = (a.recommendedUnsharp * 100).roundToInt()
                            val curPct = (currentSharpenAmount * 100).roundToInt()
                            if (autoUnsharpEnabled) {
                                "${a.tier.label} (${a.clarityScore}/100) • Sharp $recPct%"
                            } else {
                                "${a.tier.label} • Manual $curPct%"
                            }
                        }
                        is ClarityAnalysisState.Failed -> "Manual sharpen mode"
                        is ClarityAnalysisState.Idle -> "Auto-tunes unsharp filter"
                    }
                    val statusColor = when (clarityState) {
                        is ClarityAnalysisState.Analyzing -> colors.accentCyan
                        is ClarityAnalysisState.Completed -> when (clarityState.analysis.tier) {
                            ClarityTier.SOFT -> colors.warning
                            ClarityTier.MODERATE -> colors.accentCyan
                            ClarityTier.SHARP, ClarityTier.ULTRA_CRISP -> colors.success
                        }
                        else -> colors.textSecondary
                    }
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onReanalyze,
                    modifier = Modifier.testTag("reanalyze_clarity_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Re-analyze clarity",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Switch(
                    checked = autoUnsharpEnabled,
                    onCheckedChange = onAutoUnsharpToggle,
                    modifier = Modifier.testTag("auto_unsharp_toggle"),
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

        if (clarityState is ClarityAnalysisState.Analyzing) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape),
                color = colors.accentCyanMid,
                trackColor = colors.trackInactive
            )
        }
    }
}

@Composable
private fun CompactStabilizationSection(
    selectedMode: StabilizationMode,
    onModeSelected: (StabilizationMode) -> Unit
) {
    val colors = StudioTheme.colors
    val active = selectedMode != StabilizationMode.OFF
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    imageVector = Icons.Rounded.CenterFocusStrong,
                    contentDescription = "Video stabilization deshake",
                    tint = if (active) colors.accentCyan else colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = "Stabilize Video (Deshake)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (active) {
                            "Reduces handheld shake • ${selectedMode.subtitle}"
                        } else {
                            "Reduces handheld camera jitter"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (active) colors.accentCyan else colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StabilizationMode.entries.forEach { mode ->
                val isSelected = selectedMode == mode
                val shape = CircleShape
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(shape)
                        .background(
                            when {
                                isSelected && mode != StabilizationMode.OFF -> colors.accentCyan.copy(alpha = 0.18f)
                                isSelected -> colors.accentCyanMid.copy(alpha = 0.18f)
                                else -> colors.panel
                            }
                        )
                        .border(
                            width = 1.dp,
                            color = when {
                                isSelected && mode != StabilizationMode.OFF -> colors.accentCyan
                                isSelected -> colors.accentCyanMid
                                else -> colors.border.copy(alpha = 0.65f)
                            },
                            shape = shape
                        )
                        .clickable { onModeSelected(mode) }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                        .testTag("stabilization_mode_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isSelected && mode != StabilizationMode.OFF -> colors.accentCyan
                            isSelected -> colors.textPrimary
                            else -> colors.textSecondary
                        },
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactDeblurSection(
    selectedMode: DeblurMode,
    onModeSelected: (DeblurMode) -> Unit
) {
    val colors = StudioTheme.colors
    val active = selectedMode != DeblurMode.OFF
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.BlurOff,
                contentDescription = "Motion de-blur filter",
                tint = if (active) colors.accentCyanMid else colors.textSecondary,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Motion De-Blur",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = if (active) {
                        "Directional unsharp refinement • ${selectedMode.subtitle}"
                    } else {
                        "Targets handheld motion blur"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (active) colors.accentCyanMid else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            DeblurMode.entries.forEach { mode ->
                val isSelected = selectedMode == mode
                val shape = CircleShape
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(shape)
                        .background(
                            when {
                                isSelected && mode != DeblurMode.OFF -> colors.accentCyanMid.copy(alpha = 0.2f)
                                isSelected -> colors.accentCyan.copy(alpha = 0.14f)
                                else -> colors.panel
                            }
                        )
                        .border(
                            width = 1.dp,
                            color = when {
                                isSelected && mode != DeblurMode.OFF -> colors.accentCyanMid
                                isSelected -> colors.accentCyan
                                else -> colors.border.copy(alpha = 0.65f)
                            },
                            shape = shape
                        )
                        .clickable { onModeSelected(mode) }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                        .testTag("deblur_mode_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isSelected && mode != DeblurMode.OFF -> colors.textPrimary
                            isSelected -> colors.accentCyan
                            else -> colors.textSecondary
                        },
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun StrengthPresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    val shape = CircleShape
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(if (selected) colors.accentCyanMid.copy(alpha = 0.2f) else colors.panel)
            .border(
                width = 1.dp,
                color = if (selected) colors.accentCyanMid else colors.border.copy(alpha = 0.65f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.textPrimary else colors.textSecondary
        )
    }
}

@Composable
private fun FilterToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    enabled: Boolean = true
) {
    val colors = StudioTheme.colors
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
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (checked && enabled) colors.accentCyanMid else colors.textSecondary,
                modifier = Modifier.size(18.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled) colors.textPrimary else colors.textSecondary,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.testTag(testTag),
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

@Composable
private fun FilterSliderRow(
    icon: ImageVector,
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accentColor: Color,
    onValueChange: (Float) -> Unit,
    testTag: String
) {
    val colors = StudioTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                    imageVector = icon,
                    contentDescription = label,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary
                )
            }
            Text(
                text = valueText,
                style = MonoMetricStyle,
                color = accentColor
            )
        }

        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = colors.trackInactive
            )
        )
    }
}

@Composable
private fun AiTemporalDenoiseCard(
    amount: Float,
    previewEnabled: Boolean,
    tierLabel: String,
    onAmountChange: (Float) -> Unit,
    onPreviewToggle: (Boolean) -> Unit
) {
    val colors = StudioTheme.colors
    val isActive = amount > 0.005f
    val pct = (amount * 100f).roundToInt()

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.card,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) colors.accentCyan.copy(alpha = 0.5f) else colors.border.copy(alpha = 0.7f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isActive) colors.accentCyan.copy(alpha = 0.16f) else colors.panel
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "AI temporal denoise",
                            tint = if (isActive) colors.accentCyan else colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "AI Temporal Denoise",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = if (isActive && !previewEnabled) {
                                "Preview bypassed — still applied on export"
                            } else {
                                "Motion-adaptive low-light grain removal"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isActive && !previewEnabled) colors.warning else colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (isActive) colors.accentCyan.copy(alpha = 0.16f) else colors.panel
                        )
                        .border(
                            width = 1.dp,
                            color = if (isActive) colors.accentCyan.copy(alpha = 0.55f) else colors.border,
                            shape = CircleShape
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isActive) "$tierLabel • $pct%" else "Off",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive) colors.accentCyan else colors.textSecondary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }

            Slider(
                value = amount,
                onValueChange = onAmountChange,
                valueRange = 0f..1f,
                modifier = Modifier.testTag("temporal_denoise_slider"),
                colors = SliderDefaults.colors(
                    thumbColor = colors.accentCyan,
                    activeTrackColor = colors.accentCyan,
                    inactiveTrackColor = colors.trackInactive
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StrengthPresetChip(
                    label = "Off",
                    selected = pct == 0,
                    onClick = { onAmountChange(0f) },
                    modifier = Modifier.weight(1f)
                )
                StrengthPresetChip(
                    label = "Light",
                    selected = pct in 25..38,
                    onClick = { onAmountChange(0.32f) },
                    modifier = Modifier.weight(1f)
                )
                StrengthPresetChip(
                    label = "Night",
                    selected = pct in 58..72,
                    onClick = { onAmountChange(0.65f) },
                    modifier = Modifier.weight(1f)
                )
                StrengthPresetChip(
                    label = "Max",
                    selected = pct >= 90,
                    onClick = { onAmountChange(0.95f) },
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.55f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = "Live Preview",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (previewEnabled) {
                            "Shows real-time temporal denoise in Quick Preview"
                        } else {
                            "Bypassed in preview for instant A/B grain check"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = previewEnabled,
                    onCheckedChange = onPreviewToggle,
                    modifier = Modifier.testTag("temporal_denoise_preview_toggle"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = colors.accentCyan,
                        uncheckedThumbColor = colors.textSecondary,
                        uncheckedTrackColor = colors.panel,
                        uncheckedBorderColor = colors.border
                    )
                )
            }
        }
    }
}

@Composable
private fun EnhancementProfilesCard(
    config: EnhancementConfig,
    onSelectProfile: (EnhancementPresetProfile) -> Unit
) {
    val colors = StudioTheme.colors
    val activeProfile = remember(config) { EnhancementPresetProfile.matchConfig(config) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.card,
        border = BorderStroke(
            width = 1.dp,
            color = if (activeProfile != null) {
                Color(activeProfile.accentHex).copy(alpha = 0.55f)
            } else {
                colors.border.copy(alpha = 0.7f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = "Preset enhancement profiles",
                        tint = colors.accentCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Enhancement Profiles",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (activeProfile != null) {
                                Color(activeProfile.accentHex).copy(alpha = 0.16f)
                            } else {
                                colors.panel
                            }
                        )
                        .border(
                            width = 1.dp,
                            color = if (activeProfile != null) {
                                Color(activeProfile.accentHex).copy(alpha = 0.5f)
                            } else {
                                colors.border
                            },
                            shape = CircleShape
                        )
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = activeProfile?.title ?: "Custom",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (activeProfile != null) Color(activeProfile.accentHex) else colors.textSecondary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                EnhancementPresetProfile.entries.forEach { profile ->
                    val isSelected = activeProfile == profile
                    val accent = Color(profile.accentHex)
                    val profileIcon = when (profile) {
                        EnhancementPresetProfile.CINEMATIC_4K -> Icons.Rounded.MovieFilter
                        EnhancementPresetProfile.ANIME_UPSCALE -> Icons.Rounded.AutoAwesome
                        EnhancementPresetProfile.OLD_FOOTAGE -> Icons.Rounded.AutoFixHigh
                        EnhancementPresetProfile.NIGHT_CLEAN -> Icons.Rounded.Grain
                        EnhancementPresetProfile.ACTION_CRISP -> Icons.Rounded.Speed
                        EnhancementPresetProfile.NATURAL_CLEAN -> Icons.Rounded.HighQuality
                    }
                    val cardShape = RoundedCornerShape(14.dp)

                    Column(
                        modifier = Modifier
                            .width(156.dp)
                            .minimumInteractiveComponentSize()
                            .clip(cardShape)
                            .background(
                                if (isSelected) {
                                    Brush.verticalGradient(
                                        listOf(accent.copy(alpha = 0.22f), colors.panel)
                                    )
                                } else {
                                    Brush.verticalGradient(listOf(colors.panel, colors.panel))
                                }
                            )
                            .border(
                                width = if (isSelected) 1.4.dp else 1.dp,
                                color = if (isSelected) accent else colors.border.copy(alpha = 0.7f),
                                shape = cardShape
                            )
                            .clickable { onSelectProfile(profile) }
                            .padding(12.dp)
                            .testTag("preset_profile_${profile.name.lowercase()}"),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(accent.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = profileIcon,
                                    contentDescription = profile.title,
                                    tint = accent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }

                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Active preset profile",
                                    tint = accent,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Text(
                                    text = profile.badge,
                                    style = MonoMetricStyle,
                                    color = accent
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = profile.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = profile.subtitle,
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
    }
}

@Composable
private fun AudioCleanupCard(
    config: EnhancementConfig,
    hasAudio: Boolean,
    onApplyPreset: (AudioCleanupPreset) -> Unit,
    onAudioDenoiseChange: (AudioDenoiseMode) -> Unit,
    onAudioNormalizationChange: (AudioNormalizationMode) -> Unit,
    onOpenMoreAudioControls: () -> Unit
) {
    val colors = StudioTheme.colors
    val audioActive = hasAudio && config.preserveAudio
    val cleanupActive = audioActive && (
        config.audioDenoise != AudioDenoiseMode.OFF ||
            config.audioNormalization != AudioNormalizationMode.OFF ||
            config.vocalClarity != com.example.model.VocalClarityMode.OFF ||
            kotlin.math.abs(config.audioGainDb) >= 0.5f
        )
    val activePreset = AudioCleanupPreset.matchConfig(config)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.card,
        border = BorderStroke(
            width = 1.dp,
            color = if (cleanupActive) colors.accentCyan.copy(alpha = 0.5f) else colors.border.copy(alpha = 0.7f)
        ),
        modifier = Modifier.testTag("audio_cleanup_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (cleanupActive) colors.accentCyan.copy(alpha = 0.16f) else colors.panel
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (audioActive) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                            contentDescription = "Audio cleanup",
                            tint = if (cleanupActive) colors.accentCyan else colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "Audio Cleanup",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = when {
                                !hasAudio -> "No audio track detected in source video"
                                !config.preserveAudio -> "Audio muted for exported video"
                                cleanupActive -> "Noise reduction & loudness limiter active"
                                else -> "Background noise reduction & normalization"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (cleanupActive) colors.accentCyan.copy(alpha = 0.16f) else colors.panel
                        )
                        .border(
                            width = 1.dp,
                            color = if (cleanupActive) colors.accentCyan.copy(alpha = 0.55f) else colors.border,
                            shape = CircleShape
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = when {
                            !hasAudio -> "No Audio"
                            !config.preserveAudio -> "Muted"
                            activePreset != null && activePreset != AudioCleanupPreset.ORIGINAL -> activePreset.label
                            cleanupActive -> "Custom"
                            else -> "Off"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (cleanupActive) colors.accentCyan else colors.textSecondary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }

            // One-tap Audio Cleanup Presets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AudioCleanupPreset.entries.forEach { preset ->
                    val selected = audioActive && activePreset == preset
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(shape)
                            .background(
                                if (selected) colors.accentCyan.copy(alpha = 0.16f) else colors.panel
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) colors.accentCyan else colors.border.copy(alpha = 0.7f),
                                shape = shape
                            )
                            .clickable(enabled = hasAudio) { onApplyPreset(preset) }
                            .padding(vertical = 8.dp, horizontal = 4.dp)
                            .testTag("studio_audio_preset_${preset.name.lowercase()}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                !hasAudio -> colors.textSecondary.copy(alpha = 0.45f)
                                selected -> colors.textPrimary
                                else -> colors.textSecondary
                            },
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = preset.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                !hasAudio -> colors.textSecondary.copy(alpha = 0.35f)
                                selected -> colors.accentCyan
                                else -> colors.textSecondary.copy(alpha = 0.8f)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.55f))

            // Background Noise Reduction (4-Band LR4 DSP)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Background noise reduction",
                            tint = colors.accentCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Background Noise Reduction",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (audioActive) colors.textPrimary else colors.textSecondary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = if (audioActive && config.audioDenoise != AudioDenoiseMode.OFF) {
                            "-${config.audioDenoise.maxBandAttenuationDb.roundToInt()} dB"
                        } else {
                            "Off"
                        },
                        style = MonoMetricStyle,
                        color = if (audioActive && config.audioDenoise != AudioDenoiseMode.OFF) {
                            colors.accentCyan
                        } else {
                            colors.textSecondary
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AudioDenoiseMode.entries.forEach { mode ->
                        val selected = audioActive && config.audioDenoise == mode
                        val shape = RoundedCornerShape(10.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(shape)
                                .background(
                                    if (selected) colors.accentCyan.copy(alpha = 0.16f) else colors.panel
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (selected) colors.accentCyan else colors.border.copy(alpha = 0.65f),
                                    shape = shape
                                )
                                .clickable(enabled = audioActive) { onAudioDenoiseChange(mode) }
                                .padding(vertical = 8.dp, horizontal = 4.dp)
                                .testTag("studio_audio_denoise_${mode.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    !audioActive -> colors.textSecondary.copy(alpha = 0.45f)
                                    selected -> colors.textPrimary
                                    else -> colors.textSecondary
                                },
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Volume Normalization (Auto Loudness + Soft Limiter)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "Volume normalization",
                            tint = colors.accentCyanMid,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Volume Normalization",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (audioActive) colors.textPrimary else colors.textSecondary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = if (audioActive && config.audioNormalization != AudioNormalizationMode.OFF) {
                            config.audioNormalization.subtitle
                        } else {
                            "Off"
                        },
                        style = MonoMetricStyle,
                        color = if (audioActive && config.audioNormalization != AudioNormalizationMode.OFF) {
                            colors.accentCyanMid
                        } else {
                            colors.textSecondary
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AudioNormalizationMode.entries.forEach { mode ->
                        val selected = audioActive && config.audioNormalization == mode
                        val shape = RoundedCornerShape(10.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(shape)
                                .background(
                                    if (selected) colors.accentCyanMid.copy(alpha = 0.16f) else colors.panel
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (selected) colors.accentCyanMid else colors.border.copy(alpha = 0.65f),
                                    shape = shape
                                )
                                .clickable(enabled = audioActive) { onAudioNormalizationChange(mode) }
                                .padding(vertical = 8.dp, horizontal = 4.dp)
                                .testTag("studio_audio_norm_${mode.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    !audioActive -> colors.textSecondary.copy(alpha = 0.45f)
                                    selected -> colors.textPrimary
                                    else -> colors.textSecondary
                                },
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Footer shortcut to fine-tune Vocal Clarity EQ & manual dB gain
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Applied offline during 2K / 4K export",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onOpenMoreAudioControls,
                    enabled = hasAudio,
                    modifier = Modifier.testTag("studio_open_full_audio_button")
                ) {
                    Text(
                        text = "Vocal EQ & Gain",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hasAudio) colors.accentCyan else colors.textSecondary
                    )
                }
            }
        }
    }
}

private fun formatSignedPercent(value: Float): String {
    val pct = (value * 100).roundToInt()
    return when {
        pct > 0 -> "+$pct%"
        else -> "$pct%"
    }
}
