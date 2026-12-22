package com.example.ui.components

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.AudioVolumeNormalizerProcessor
import com.example.model.AudioCleanupPreset
import com.example.model.AudioDenoiseMode
import com.example.model.AudioNormalizationMode
import com.example.model.CinemaLutEngine
import com.example.model.CinemaLutParams
import com.example.model.CinemaLutPreset
import com.example.model.ColorGradingPreset
import com.example.model.ContainerRemuxUiState
import com.example.model.CropPreset
import com.example.model.CropRect
import com.example.model.CustomCinemaLutPreset
import com.example.model.EnhancementConfig
import com.example.model.VideoContainerFormat
import com.example.model.VideoMetadata
import com.example.model.VideoMetadataEdit
import com.example.model.VocalClarityMode
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

enum class EditToolTab(val label: String, val icon: ImageVector) {
    LUT("LUT", Icons.Rounded.MovieFilter),
    TRIM("Trim", Icons.Rounded.ContentCut),
    SPEED("Speed", Icons.Rounded.Speed),
    CROP("Crop", Icons.Rounded.Crop),
    ADJUST("Adjust", Icons.Rounded.Brightness6),
    AUDIO("Audio", Icons.AutoMirrored.Rounded.VolumeUp),
    METADATA("Tags", Icons.Rounded.EditNote),
    CONVERT("Convert", Icons.Rounded.SwapHoriz)
}

/**
 * Redesigned Floating Cinema Edit Dock with dedicated LUT option front-and-center.
 */
@Composable
fun QuickEditToolsBar(
    config: EnhancementConfig,
    onOpenTab: (EditToolTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val speedChipLabel = if (config.hasSpeedEdits) {
        EnhancementConfig.formatSpeedLabel(config.effectivePlaybackSpeed)
    } else {
        "Speed"
    }
    val colors = StudioTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.panel,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QuickEditChip(
                icon = Icons.Rounded.MovieFilter,
                label = "LUT",
                active = config.isLutActive,
                featured = true,
                testTag = "quick_edit_lut_button",
                onClick = { onOpenTab(EditToolTab.LUT) },
                modifier = Modifier.widthIn(min = 60.dp)
            )
            QuickEditChip(
                icon = Icons.Rounded.ContentCut,
                label = "Trim",
                active = config.hasTrimEdits,
                testTag = "quick_edit_trim_button",
                onClick = { onOpenTab(EditToolTab.TRIM) },
                modifier = Modifier.widthIn(min = 58.dp)
            )
            QuickEditChip(
                icon = Icons.Rounded.Speed,
                label = speedChipLabel,
                active = config.hasSpeedEdits,
                testTag = "quick_edit_speed_button",
                onClick = { onOpenTab(EditToolTab.SPEED) },
                modifier = Modifier.widthIn(min = 58.dp)
            )
            QuickEditChip(
                icon = Icons.Rounded.Crop,
                label = "Crop",
                active = config.hasGeometryEdits,
                testTag = "quick_edit_crop_button",
                onClick = { onOpenTab(EditToolTab.CROP) },
                modifier = Modifier.widthIn(min = 58.dp)
            )
            QuickEditChip(
                icon = Icons.Rounded.Brightness6,
                label = "Adjust",
                active = config.hasColorEdits,
                testTag = "quick_edit_adjust_button",
                onClick = { onOpenTab(EditToolTab.ADJUST) },
                modifier = Modifier.widthIn(min = 58.dp)
            )
            QuickEditChip(
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                label = "Audio",
                active = config.hasAudioEdits,
                testTag = "quick_edit_audio_button",
                onClick = { onOpenTab(EditToolTab.AUDIO) },
                modifier = Modifier.widthIn(min = 58.dp)
            )
            QuickEditChip(
                icon = Icons.Rounded.EditNote,
                label = "Tags",
                active = config.metadataEdit.hasAnyMetadata,
                testTag = "quick_edit_metadata_button",
                onClick = { onOpenTab(EditToolTab.METADATA) },
                modifier = Modifier.widthIn(min = 58.dp)
            )
            QuickEditChip(
                icon = Icons.Rounded.SwapHoriz,
                label = "Convert",
                active = false,
                testTag = "quick_edit_convert_button",
                onClick = { onOpenTab(EditToolTab.CONVERT) },
                modifier = Modifier.widthIn(min = 58.dp)
            )
        }
    }
}

@Composable
private fun QuickEditChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    featured: Boolean = false
) {
    val shape = RoundedCornerShape(13.dp)
    val colors = StudioTheme.colors
    val bgBrush = when {
        active -> Brush.verticalGradient(
            listOf(colors.accentCyan.copy(alpha = 0.24f), colors.accentCyanMid.copy(alpha = 0.12f))
        )
        featured -> Brush.verticalGradient(
            listOf(colors.elevated, colors.card)
        )
        else -> Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
    }
    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(bgBrush)
            .border(
                width = 1.dp,
                color = when {
                    active -> colors.accentCyan.copy(alpha = 0.72f)
                    featured -> colors.accentCyan.copy(alpha = 0.35f)
                    else -> Color.Transparent
                },
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 8.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) colors.accentCyan else colors.textPrimary,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) colors.accentCyan else colors.textSecondary,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

/**
 * Interactive 7-tab Edit Tools bottom sheet (Trim, Speed, Crop, Adjust, Audio, Tags, Convert)
 * with live visual & video preview plus standalone lossless container remuxing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditToolsSheetContent(
    source: VideoMetadata,
    config: EnhancementConfig,
    remuxState: ContainerRemuxUiState,
    customLuts: List<CustomCinemaLutPreset>,
    initialTab: EditToolTab,
    onUpdateTrimRange: (startMs: Long, endMs: Long) -> Unit,
    onResetTrim: () -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onPreserveAudioPitchToggle: (Boolean) -> Unit,
    onResetSpeed: () -> Unit,
    onSelectCropPreset: (CropPreset) -> Unit,
    onUpdateCropRect: (CropRect) -> Unit,
    onRotate90: () -> Unit,
    onToggleFlipH: () -> Unit,
    onToggleFlipV: () -> Unit,
    onResetGeometry: () -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onSaturationChange: (Float) -> Unit,
    onWarmthChange: (Float) -> Unit,
    onSelectCinemaLut: (CinemaLutPreset) -> Unit,
    onSelectCustomLut: (CustomCinemaLutPreset) -> Unit,
    onImportCubeLut: () -> Unit = {},
    onSaveCustomLut: (name: String, params: CinemaLutParams, editingId: String?) -> Unit,
    onDeleteCustomLut: (String) -> Unit,
    onCinemaLutIntensityChange: (Float) -> Unit,
    onApplyColorGradingPreset: (ColorGradingPreset) -> Unit = {},
    onResetColors: () -> Unit,
    onPreserveAudioToggle: (Boolean) -> Unit,
    onAudioGainChange: (Float) -> Unit,
    onAudioNormalizationChange: (AudioNormalizationMode) -> Unit,
    onAudioDenoiseChange: (AudioDenoiseMode) -> Unit,
    onVocalClarityChange: (VocalClarityMode) -> Unit,
    onApplyAudioCleanupPreset: (AudioCleanupPreset) -> Unit = {},
    onResetAudio: () -> Unit,
    onUpdateMetadata: (VideoMetadataEdit) -> Unit,
    onInspectForRemux: () -> Unit,
    onSelectRemuxTarget: (VideoContainerFormat) -> Unit,
    onRemuxIncludeAudioToggle: (Boolean) -> Unit,
    onRemuxApplyTrimToggle: (Boolean) -> Unit,
    onStartRemux: () -> Unit,
    onCancelRemux: () -> Unit,
    onSaveRemuxToGallery: () -> Unit,
    onSaveRemuxAs: () -> Unit,
    onShareRemux: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    var previewFrame by remember(source.uri) { mutableStateOf<Bitmap?>(null) }
    var showCustomLutCreator by remember { mutableStateOf(false) }
    var editingCustomLut by remember { mutableStateOf<CustomCinemaLutPreset?>(null) }

    LaunchedEffect(activeTab, source.uri) {
        if (activeTab == EditToolTab.CONVERT) {
            onInspectForRemux()
        }
    }

    LaunchedEffect(source.uri) {
        val decoded = decodeSampleFrame(context, source.uri, source.durationMs)
        val old = previewFrame
        previewFrame = decoded
        if (old != null && old !== decoded && !old.isRecycled) {
            old.recycle()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            previewFrame?.let { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
            previewFrame = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + Done
        val colors = StudioTheme.colors
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Edit Video",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
            TextButton(
                onClick = onDone,
                modifier = Modifier.testTag("edit_tools_done_button")
            ) {
                Text(
                    text = "Done",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accentCyan
                )
            }
        }

        // 7-Tab Scrollable Pill Switcher: Trim | Speed | Crop | Adjust | Audio | Tags | Convert
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.card)
                .border(1.dp, colors.border.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
                .horizontalScroll(rememberScrollState())
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            EditToolTab.entries.forEach { tab ->
                val selected = activeTab == tab
                Column(
                    modifier = Modifier
                        .widthIn(min = 60.dp)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint))
                            else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                        )
                        .clickable { activeTab = tab }
                        .padding(vertical = 8.dp, horizontal = 8.dp)
                        .testTag("edit_tab_${tab.name.lowercase()}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) CapCutDarkInk else colors.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) CapCutDarkInk else colors.textSecondary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        // Live Frame Preview for LUT, Crop & Adjust tabs
        if (activeTab == EditToolTab.LUT || activeTab == EditToolTab.CROP || activeTab == EditToolTab.ADJUST) {
            LiveEditPreviewCard(
                bitmap = previewFrame,
                source = source,
                config = config,
                showCropGrid = activeTab == EditToolTab.CROP
            )
        }

        when (activeTab) {
            EditToolTab.LUT -> {
                LutToolSection(
                    previewFrame = previewFrame,
                    config = config,
                    customLuts = customLuts,
                    onSelectCinemaLut = onSelectCinemaLut,
                    onSelectCustomLut = onSelectCustomLut,
                    onImportCubeLut = onImportCubeLut,
                    onOpenLutCreator = {
                        editingCustomLut = null
                        showCustomLutCreator = true
                    },
                    onEditCustomLut = { preset ->
                        editingCustomLut = preset
                        showCustomLutCreator = true
                    },
                    onDeleteCustomLut = onDeleteCustomLut,
                    onCinemaLutIntensityChange = onCinemaLutIntensityChange
                )
            }

            EditToolTab.TRIM -> {
                TrimToolSection(
                    source = source,
                    trimRange = config.trimRange,
                    onUpdateTrimRange = onUpdateTrimRange,
                    onResetTrim = onResetTrim
                )
            }

            EditToolTab.SPEED -> {
                SpeedToolSection(
                    source = source,
                    config = config,
                    onPlaybackSpeedChange = onPlaybackSpeedChange,
                    onPreserveAudioPitchToggle = onPreserveAudioPitchToggle,
                    onResetSpeed = onResetSpeed
                )
            }

            EditToolTab.CROP -> {
                CropToolSection(
                    config = config,
                    onSelectCropPreset = onSelectCropPreset,
                    onUpdateCropRect = onUpdateCropRect,
                    onRotate90 = onRotate90,
                    onToggleFlipH = onToggleFlipH,
                    onToggleFlipV = onToggleFlipV,
                    onResetGeometry = onResetGeometry
                )
            }

            EditToolTab.ADJUST -> {
                ColorAdjustToolSection(
                    previewFrame = previewFrame,
                    config = config,
                    customLuts = customLuts,
                    onBrightnessChange = onBrightnessChange,
                    onContrastChange = onContrastChange,
                    onSaturationChange = onSaturationChange,
                    onWarmthChange = onWarmthChange,
                    onSelectCinemaLut = onSelectCinemaLut,
                    onSelectCustomLut = onSelectCustomLut,
                    onImportCubeLut = onImportCubeLut,
                    onOpenLutCreator = {
                        editingCustomLut = null
                        showCustomLutCreator = true
                    },
                    onEditCustomLut = { preset ->
                        editingCustomLut = preset
                        showCustomLutCreator = true
                    },
                    onDeleteCustomLut = onDeleteCustomLut,
                    onCinemaLutIntensityChange = onCinemaLutIntensityChange,
                    onApplyColorGradingPreset = onApplyColorGradingPreset,
                    onResetColors = onResetColors
                )
            }

            EditToolTab.AUDIO -> {
                AudioAdjustToolSection(
                    hasAudio = source.hasAudio,
                    config = config,
                    onPreserveAudioToggle = onPreserveAudioToggle,
                    onAudioGainChange = onAudioGainChange,
                    onAudioNormalizationChange = onAudioNormalizationChange,
                    onAudioDenoiseChange = onAudioDenoiseChange,
                    onVocalClarityChange = onVocalClarityChange,
                    onApplyAudioCleanupPreset = onApplyAudioCleanupPreset,
                    onResetAudio = onResetAudio
                )
            }

            EditToolTab.METADATA -> {
                MetadataEditToolSection(
                    metadata = config.metadataEdit,
                    sourceName = source.displayName,
                    onUpdateMetadata = onUpdateMetadata
                )
            }

            EditToolTab.CONVERT -> {
                ConvertToolSection(
                    source = source,
                    config = config,
                    remuxState = remuxState,
                    onSelectTarget = onSelectRemuxTarget,
                    onIncludeAudioToggle = onRemuxIncludeAudioToggle,
                    onApplyTrimToggle = onRemuxApplyTrimToggle,
                    onStartRemux = onStartRemux,
                    onCancelRemux = onCancelRemux,
                    onSaveToGallery = onSaveRemuxToGallery,
                    onSaveAs = onSaveRemuxAs,
                    onShare = onShareRemux
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
    }

    if (showCustomLutCreator) {
        val modalColors = StudioTheme.colors
        ModalBottomSheet(
            onDismissRequest = {
                showCustomLutCreator = false
                editingCustomLut = null
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = modalColors.panel,
            contentColor = modalColors.textPrimary
        ) {
            CustomLutCreatorSheetContent(
                source = source,
                previewFrame = previewFrame,
                activeConfig = config,
                editingPreset = editingCustomLut,
                existingCustomCount = customLuts.size,
                onSavePreset = { name, params, editingId ->
                    onSaveCustomLut(name, params, editingId)
                    showCustomLutCreator = false
                    editingCustomLut = null
                },
                onCancel = {
                    showCustomLutCreator = false
                    editingCustomLut = null
                }
            )
        }
    }
}

@Composable
private fun LiveEditPreviewCard(
    bitmap: Bitmap?,
    source: VideoMetadata,
    config: EnhancementConfig,
    showCropGrid: Boolean
) {
    val safeAspect = source.aspectRatio.coerceIn(0.6f, 2.2f)
    val previewColorFilter = remember(
        config.effectiveBrightness,
        config.effectiveContrast,
        config.effectiveSaturation,
        config.effectiveWarmth
    ) {
        buildPreviewColorFilter(
            brightness = config.effectiveBrightness,
            contrast = config.effectiveContrast,
            saturation = config.effectiveSaturation,
            warmth = config.effectiveWarmth
        )
    }

    var gradedBitmap by remember(bitmap) { mutableStateOf<Bitmap?>(null) }
    val lutActive = config.isLutActive

    LaunchedEffect(bitmap, config.cinemaLut, config.activeCustomLut, config.effectiveLutIntensity) {
        val src = bitmap
        if (src == null || src.isRecycled || !lutActive) {
            val prev = gradedBitmap
            gradedBitmap = null
            if (prev != null && prev !== src && !prev.isRecycled) {
                prev.recycle()
            }
            return@LaunchedEffect
        }
        val rendered = withContext(Dispatchers.Default) {
            val activeCustom = config.activeCustomLut
            if (activeCustom != null) {
                CinemaLutEngine.applyCustomLutToBitmap(
                    source = src,
                    preset = activeCustom,
                    intensity = config.effectiveLutIntensity
                )
            } else {
                CinemaLutEngine.applyLutToBitmap(
                    source = src,
                    params = config.activeLutParams,
                    intensity = config.effectiveLutIntensity
                )
            }
        }
        val prev = gradedBitmap
        gradedBitmap = rendered
        if (prev != null && prev !== src && prev !== rendered && !prev.isRecycled) {
            prev.recycle()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            gradedBitmap?.let { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
            gradedBitmap = null
        }
    }

    val displayBitmap = if (lutActive && gradedBitmap != null && gradedBitmap?.isRecycled == false) {
        gradedBitmap
    } else {
        bitmap
    }

    val (editedW, editedH) = config.computeEditedSourceDimensions(source.displayWidth, source.displayHeight)
    val colors = StudioTheme.colors

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Black,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 175.dp, max = 235.dp)
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            if (displayBitmap != null && !displayBitmap.isRecycled) {
                Box(
                    modifier = Modifier
                        .aspectRatio(safeAspect, matchHeightConstraintsFirst = safeAspect < 1f)
                        .clip(RoundedCornerShape(10.dp))
                ) {
                    Image(
                        bitmap = displayBitmap.asImageBitmap(),
                        contentDescription = "Live video edit preview",
                        contentScale = ContentScale.FillBounds,
                        colorFilter = previewColorFilter,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationZ = config.rotationDegrees.toFloat()
                                scaleX = if (config.flipHorizontal) -1f else 1f
                                scaleY = if (config.flipVertical) -1f else 1f
                            }
                    )

                    if (showCropGrid) {
                        val crop = config.cropRect
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val leftPx = size.width * crop.left
                            val topPx = size.height * crop.top
                            val rightPx = size.width * crop.right
                            val bottomPx = size.height * crop.bottom
                            val cropW = (rightPx - leftPx).coerceAtLeast(1f)
                            val cropH = (bottomPx - topPx).coerceAtLeast(1f)
                            val scrim = Color.Black.copy(alpha = 0.62f)

                            // Outer dimmed regions
                            drawRect(scrim, Offset.Zero, Size(size.width, topPx))
                            drawRect(scrim, Offset(0f, bottomPx), Size(size.width, size.height - bottomPx))
                            drawRect(scrim, Offset(0f, topPx), Size(leftPx, cropH))
                            drawRect(scrim, Offset(rightPx, topPx), Size(size.width - rightPx, cropH))

                            // Rule of thirds lines inside crop area
                            val gridColor = Color.White.copy(alpha = 0.35f)
                            for (i in 1..2) {
                                val gx = leftPx + cropW * (i / 3f)
                                val gy = topPx + cropH * (i / 3f)
                                drawLine(gridColor, Offset(gx, topPx), Offset(gx, bottomPx), strokeWidth = 1.dp.toPx())
                                drawLine(gridColor, Offset(leftPx, gy), Offset(rightPx, gy), strokeWidth = 1.dp.toPx())
                            }

                            // Crisp luminous crop border
                            drawRect(
                                color = CapCutAqua,
                                topLeft = Offset(leftPx, topPx),
                                size = Size(cropW, cropH),
                                style = Stroke(width = 2.dp.toPx())
                            )
                        }
                    }
                }
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = CapCutAqua,
                    strokeWidth = 2.dp
                )
            }

            if (lutActive && !showCropGrid) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .border(1.dp, CapCutAqua.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${config.activeLutLabel} • ${(config.effectiveLutIntensity * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = CapCutAqua
                    )
                }
            }

            // Output crop/transform size badge
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Crop: $editedW × $editedH",
                    style = MaterialTheme.typography.labelSmall,
                    color = CapCutAqua
                )
            }
        }
    }
}

@Composable
private fun CropToolSection(
    config: EnhancementConfig,
    onSelectCropPreset: (CropPreset) -> Unit,
    onUpdateCropRect: (CropRect) -> Unit,
    onRotate90: () -> Unit,
    onToggleFlipH: () -> Unit,
    onToggleFlipV: () -> Unit,
    onResetGeometry: () -> Unit
) {
    val colors = StudioTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Aspect Ratio Presets
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CropPreset.entries.forEach { preset ->
                val selected = config.cropPreset == preset
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(if (selected) colors.accentCyan.copy(alpha = 0.16f) else colors.card)
                        .border(
                            width = 1.dp,
                            color = if (selected) colors.accentCyan else colors.border,
                            shape = CircleShape
                        )
                        .clickable { onSelectCropPreset(preset) }
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                        .testTag("crop_preset_${preset.name.lowercase()}")
                ) {
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) colors.textPrimary else colors.textSecondary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        // Rotate & Flip Action Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TransformChip(
                icon = Icons.AutoMirrored.Rounded.RotateRight,
                label = if (config.rotationDegrees % 360 == 0) "Rotate" else "${config.rotationDegrees}°",
                active = config.rotationDegrees % 360 != 0,
                testTag = "edit_rotate_90_button",
                onClick = onRotate90,
                modifier = Modifier.weight(1f)
            )
            TransformChip(
                icon = Icons.Rounded.Flip,
                label = "Flip H",
                active = config.flipHorizontal,
                testTag = "edit_flip_h_button",
                onClick = onToggleFlipH,
                modifier = Modifier.weight(1f)
            )
            TransformChip(
                icon = Icons.Rounded.Flip,
                label = "Flip V",
                active = config.flipVertical,
                testTag = "edit_flip_v_button",
                onClick = onToggleFlipV,
                modifier = Modifier.weight(1f)
            )
            TransformChip(
                icon = Icons.Rounded.Refresh,
                label = "Reset",
                active = false,
                testTag = "edit_reset_crop_button",
                onClick = onResetGeometry,
                modifier = Modifier.weight(1f)
            )
        }

        // Fine Horizontal & Vertical Crop Range Sliders
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Horizontal Bounds", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                    Text(
                        text = "${(config.cropRect.widthFraction * 100).roundToInt()}% width",
                        style = MonoMetricStyle,
                        color = colors.accentCyan
                    )
                }
                RangeSlider(
                    value = config.cropRect.left..config.cropRect.right,
                    onValueChange = { range ->
                        if (range.endInclusive - range.start >= 0.15f) {
                            onUpdateCropRect(
                                config.cropRect.copy(
                                    left = range.start.coerceIn(0f, 0.85f),
                                    right = range.endInclusive.coerceIn(0.15f, 1f)
                                )
                            )
                        }
                    },
                    valueRange = 0f..1f,
                    modifier = Modifier.testTag("crop_horizontal_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accentCyan,
                        activeTrackColor = colors.accentCyan,
                        inactiveTrackColor = colors.trackInactive
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Vertical Bounds", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                    Text(
                        text = "${(config.cropRect.heightFraction * 100).roundToInt()}% height",
                        style = MonoMetricStyle,
                        color = colors.accentCyanMid
                    )
                }
                RangeSlider(
                    value = config.cropRect.top..config.cropRect.bottom,
                    onValueChange = { range ->
                        if (range.endInclusive - range.start >= 0.15f) {
                            onUpdateCropRect(
                                config.cropRect.copy(
                                    top = range.start.coerceIn(0f, 0.85f),
                                    bottom = range.endInclusive.coerceIn(0.15f, 1f)
                                )
                            )
                        }
                    },
                    valueRange = 0f..1f,
                    modifier = Modifier.testTag("crop_vertical_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accentCyanMid,
                        activeTrackColor = colors.accentCyanMid,
                        inactiveTrackColor = colors.trackInactive
                    )
                )
            }
        }
    }
}

@Composable
private fun TransformChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    val colors = StudioTheme.colors
    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(if (active) colors.accentCyan.copy(alpha = 0.18f) else colors.card)
            .border(
                width = 1.dp,
                color = if (active) colors.accentCyan else colors.border,
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) colors.accentCyan else colors.textPrimary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) colors.textPrimary else colors.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun LutToolSection(
    previewFrame: Bitmap?,
    config: EnhancementConfig,
    customLuts: List<CustomCinemaLutPreset>,
    onSelectCinemaLut: (CinemaLutPreset) -> Unit,
    onSelectCustomLut: (CustomCinemaLutPreset) -> Unit,
    onImportCubeLut: () -> Unit,
    onOpenLutCreator: () -> Unit,
    onEditCustomLut: (CustomCinemaLutPreset) -> Unit,
    onDeleteCustomLut: (String) -> Unit,
    onCinemaLutIntensityChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CinemaLutPresetCard(
            previewFrame = previewFrame,
            config = config,
            customLuts = customLuts,
            onSelectCinemaLut = onSelectCinemaLut,
            onSelectCustomLut = onSelectCustomLut,
            onImportCubeLut = onImportCubeLut,
            onOpenLutCreator = onOpenLutCreator,
            onEditCustomLut = onEditCustomLut,
            onDeleteCustomLut = onDeleteCustomLut,
            onCinemaLutIntensityChange = onCinemaLutIntensityChange
        )
        ColorExposureScopesCard(
            previewFrame = previewFrame,
            config = config
        )
    }
}

@Composable
private fun ColorAdjustToolSection(
    previewFrame: Bitmap?,
    config: EnhancementConfig,
    customLuts: List<CustomCinemaLutPreset>,
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onSaturationChange: (Float) -> Unit,
    onWarmthChange: (Float) -> Unit,
    onSelectCinemaLut: (CinemaLutPreset) -> Unit,
    onSelectCustomLut: (CustomCinemaLutPreset) -> Unit,
    onImportCubeLut: () -> Unit,
    onOpenLutCreator: () -> Unit,
    onEditCustomLut: (CustomCinemaLutPreset) -> Unit,
    onDeleteCustomLut: (String) -> Unit,
    onCinemaLutIntensityChange: (Float) -> Unit,
    onApplyColorGradingPreset: (ColorGradingPreset) -> Unit = {},
    onResetColors: () -> Unit
) {
    val colors = StudioTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Real-Time RGB Histogram & Rec.709 Luma Waveform Exposure Monitor
        ColorExposureScopesCard(
            previewFrame = previewFrame,
            config = config
        )

        // One-Tap Cinematic Color Grading Presets (Cinematic, Warm, Cool, Vivid)
        ColorGradingPresetsCard(
            config = config,
            onSelectPreset = onApplyColorGradingPreset
        )

        // Cinema LUT Preset Selector Card (also accessible directly via the dedicated LUT tab)
        CinemaLutPresetCard(
            previewFrame = previewFrame,
            config = config,
            customLuts = customLuts,
            onSelectCinemaLut = onSelectCinemaLut,
            onSelectCustomLut = onSelectCustomLut,
            onImportCubeLut = onImportCubeLut,
            onOpenLutCreator = onOpenLutCreator,
            onEditCustomLut = onEditCustomLut,
            onDeleteCustomLut = onDeleteCustomLut,
            onCinemaLutIntensityChange = onCinemaLutIntensityChange
        )

        // Precision Manual Color Sliders
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                EditSliderRow(
                    icon = Icons.Rounded.Brightness6,
                    label = "Brightness",
                    value = config.brightnessDelta,
                    range = -0.30f..0.30f,
                    accent = colors.accentBlue,
                    testTag = "edit_brightness_slider",
                    onValueChange = onBrightnessChange
                )
                EditSliderRow(
                    icon = Icons.Rounded.Contrast,
                    label = "Contrast",
                    value = config.contrastDelta,
                    range = -0.35f..0.45f,
                    accent = colors.accentCyan,
                    testTag = "edit_contrast_slider",
                    onValueChange = onContrastChange
                )
                EditSliderRow(
                    icon = Icons.Rounded.ColorLens,
                    label = "Saturation",
                    value = config.saturationDelta,
                    range = -0.50f..0.50f,
                    accent = colors.accentCyanMid,
                    testTag = "edit_saturation_slider",
                    onValueChange = onSaturationChange
                )
                EditSliderRow(
                    icon = Icons.Rounded.WbSunny,
                    label = "Warmth",
                    value = config.warmthDelta,
                    range = -0.30f..0.30f,
                    accent = colors.warning,
                    testTag = "edit_warmth_slider",
                    onValueChange = onWarmthChange
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onResetColors,
                        modifier = Modifier.testTag("edit_reset_colors_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Reset color adjustments",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reset Colors", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorGradingPresetsCard(
    config: EnhancementConfig,
    onSelectPreset: (ColorGradingPreset) -> Unit
) {
    val colors = StudioTheme.colors
    val activePreset = remember(config) { ColorGradingPreset.matchConfig(config) }

    Surface(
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MovieFilter,
                        contentDescription = "Color grading presets",
                        tint = colors.accentCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Color Grading Presets",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary
                    )
                }
                Text(
                    text = activePreset?.label ?: "Custom",
                    style = MonoMetricStyle,
                    color = if (activePreset != null) colors.accentCyan else colors.textSecondary,
                    modifier = Modifier.testTag("active_color_grade_label")
                )
            }

            val rows = remember { ColorGradingPreset.entries.chunked(2) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEach { rowPresets ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowPresets.forEach { preset ->
                            val isSelected = activePreset == preset
                            val shape = RoundedCornerShape(12.dp)
                            val swatchBrush = remember(preset) {
                                Brush.horizontalGradient(preset.swatchColors.map { Color(it) })
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(shape)
                                    .background(
                                        if (isSelected) colors.accentCyan.copy(alpha = 0.14f)
                                        else colors.panel
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) colors.accentCyan else colors.border.copy(alpha = 0.7f),
                                        shape = shape
                                    )
                                    .clickable { onSelectPreset(preset) }
                                    .padding(horizontal = 10.dp, vertical = 9.dp)
                                    .testTag("color_grade_preset_${preset.name.lowercase()}"),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape)
                                        .background(swatchBrush)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isSelected) colors.textPrimary else colors.textSecondary,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "${preset.label} preset active",
                                            tint = colors.accentCyan,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = preset.subtitle,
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
}

@Composable
private fun CinemaLutPresetCard(
    previewFrame: Bitmap?,
    config: EnhancementConfig,
    customLuts: List<CustomCinemaLutPreset>,
    onSelectCinemaLut: (CinemaLutPreset) -> Unit,
    onSelectCustomLut: (CustomCinemaLutPreset) -> Unit,
    onImportCubeLut: () -> Unit,
    onOpenLutCreator: () -> Unit,
    onEditCustomLut: (CustomCinemaLutPreset) -> Unit,
    onDeleteCustomLut: (String) -> Unit,
    onCinemaLutIntensityChange: (Float) -> Unit
) {
    val colors = StudioTheme.colors
    var lutThumbnails by remember { mutableStateOf<Map<CinemaLutPreset, Bitmap>>(emptyMap()) }
    var customThumbnails by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }

    LaunchedEffect(previewFrame) {
        val source = previewFrame
        if (source == null || source.isRecycled) {
            val prev = lutThumbnails
            lutThumbnails = emptyMap()
            prev.values.forEach { if (!it.isRecycled) it.recycle() }
            return@LaunchedEffect
        }
        val generated = withContext(Dispatchers.Default) {
            val aspect = source.width.toFloat() / source.height.coerceAtLeast(1).toFloat()
            val thumbW = 96
            val thumbH = (thumbW / aspect.coerceIn(0.6f, 2.2f)).roundToInt().coerceIn(48, 128)
            val scaledBase = Bitmap.createScaledBitmap(source, thumbW, thumbH, true)
            val map = linkedMapOf<CinemaLutPreset, Bitmap>()
            CinemaLutPreset.entries.forEach { preset ->
                map[preset] = CinemaLutEngine.applyLutToBitmap(
                    source = scaledBase,
                    preset = preset,
                    intensity = 1f
                )
            }
            if (!scaledBase.isRecycled) {
                scaledBase.recycle()
            }
            map
        }
        val prev = lutThumbnails
        lutThumbnails = generated
        prev.values.forEach { if (!it.isRecycled) it.recycle() }
    }

    LaunchedEffect(previewFrame, customLuts) {
        val source = previewFrame
        if (source == null || source.isRecycled || customLuts.isEmpty()) {
            val prev = customThumbnails
            customThumbnails = emptyMap()
            prev.values.forEach { if (!it.isRecycled) it.recycle() }
            return@LaunchedEffect
        }
        val generated = withContext(Dispatchers.Default) {
            val aspect = source.width.toFloat() / source.height.coerceAtLeast(1).toFloat()
            val thumbW = 96
            val thumbH = (thumbW / aspect.coerceIn(0.6f, 2.2f)).roundToInt().coerceIn(48, 128)
            val scaledBase = Bitmap.createScaledBitmap(source, thumbW, thumbH, true)
            val map = linkedMapOf<String, Bitmap>()
            customLuts.forEach { custom ->
                map[custom.id] = CinemaLutEngine.applyCustomLutToBitmap(
                    source = scaledBase,
                    preset = custom,
                    intensity = 1f
                )
            }
            if (!scaledBase.isRecycled) {
                scaledBase.recycle()
            }
            map
        }
        val prev = customThumbnails
        customThumbnails = generated
        prev.values.forEach { if (!it.isRecycled) it.recycle() }
    }

    DisposableEffect(Unit) {
        onDispose {
            lutThumbnails.values.forEach { if (!it.isRecycled) it.recycle() }
            lutThumbnails = emptyMap()
            customThumbnails.values.forEach { if (!it.isRecycled) it.recycle() }
            customThumbnails = emptyMap()
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MovieFilter,
                            contentDescription = "Cinema LUT presets",
                            tint = colors.accentCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "Cinema LUT Presets",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (!config.isLutActive && config.activeCustomLut == null && config.cinemaLut == CinemaLutPreset.NONE) {
                                    "Tap a look or craft your own 3D LUT"
                                } else {
                                    "${config.activeLutLabel} • ${config.activeLutTagline}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (config.isLutActive) colors.accentCyan else colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (config.isLutActive) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.accentCyan.copy(alpha = 0.14f))
                                .border(1.dp, colors.accentCyan.copy(alpha = 0.45f), CircleShape)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "${(config.effectiveLutIntensity * 100f).roundToInt()}%",
                                style = MonoMetricStyle,
                                color = colors.accentCyan
                            )
                        }
                    }
                }

                // Import .cube & Create LUT actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.panel)
                            .border(1.dp, colors.accentCyan.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .clickable(onClick = onImportCubeLut)
                            .padding(horizontal = 10.dp, vertical = 9.dp)
                            .testTag("import_cube_lut_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = "Import .cube LUT file",
                            tint = colors.accentCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Import .cube",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accentCyan,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CapCutAqua.copy(alpha = 0.16f))
                            .border(1.dp, CapCutAqua.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenLutCreator)
                            .padding(horizontal = 10.dp, vertical = 9.dp)
                            .testTag("open_custom_lut_creator_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Create custom 3D LUT",
                            tint = colors.accentCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Create LUT",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accentCyan,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Neutral Original First
                    CinemaLutFilmstripItem(
                        label = CinemaLutPreset.NONE.label,
                        tagline = CinemaLutPreset.NONE.tagline,
                        swatches = CinemaLutPreset.NONE.params.swatchColors.map { Color(it) },
                        thumbnail = lutThumbnails[CinemaLutPreset.NONE],
                        selected = config.activeCustomLut == null && config.cinemaLut == CinemaLutPreset.NONE,
                        isCustom = false,
                        testTag = "lut_preset_none",
                        onClick = { onSelectCinemaLut(CinemaLutPreset.NONE) }
                    )

                    // Personalized User 3D LUT Presets
                    customLuts.forEach { customPreset ->
                        val isSelected = config.activeCustomLut?.id == customPreset.id
                        CinemaLutFilmstripItem(
                            label = customPreset.name,
                            tagline = customPreset.tagline,
                            swatches = customPreset.params.swatchColors.map { Color(it) },
                            thumbnail = customThumbnails[customPreset.id],
                            selected = isSelected,
                            isCustom = true,
                            badgeText = if (customPreset.isCubeLut) "${customPreset.cubeSize}³" else "3D",
                            testTag = "custom_lut_preset_${customPreset.id}",
                            onClick = { onSelectCustomLut(customPreset) }
                        )
                    }

                    // Built-in Cinema LUT Presets
                    CinemaLutPreset.entries
                        .filter { it != CinemaLutPreset.NONE }
                        .forEach { preset ->
                            val isSelected = config.activeCustomLut == null && config.cinemaLut == preset
                            CinemaLutFilmstripItem(
                                label = preset.label,
                                tagline = preset.tagline,
                                swatches = preset.params.swatchColors.map { Color(it) },
                                thumbnail = lutThumbnails[preset],
                                selected = isSelected,
                                isCustom = false,
                                testTag = "lut_preset_${preset.name.lowercase()}",
                                onClick = { onSelectCinemaLut(preset) }
                            )
                        }
                }

                // Active Custom LUT Manage Bar (Edit / Delete)
                val activeCustom = config.activeCustomLut
                if (activeCustom != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.panel)
                            .border(1.dp, colors.accentCyan.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeCustom.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accentCyan,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (activeCustom.isCubeLut) {
                                    "Imported .cube 3D LUT (${activeCustom.cubeSize}³)"
                                } else {
                                    "Saved Personal 3D LUT"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (!activeCustom.isCubeLut) {
                                TextButton(
                                    onClick = { onEditCustomLut(activeCustom) },
                                    modifier = Modifier.testTag("edit_active_custom_lut_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "Edit custom LUT",
                                        tint = colors.accentCyan,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Edit", style = MaterialTheme.typography.labelSmall, color = colors.accentCyan)
                                }
                            }
                            TextButton(
                                onClick = { onDeleteCustomLut(activeCustom.id) },
                                modifier = Modifier.testTag("delete_active_custom_lut_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete custom LUT",
                                    tint = colors.error,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Delete", style = MaterialTheme.typography.labelSmall, color = colors.error)
                            }
                        }
                    }
                }

                if (config.activeCustomLut != null || config.cinemaLut != CinemaLutPreset.NONE) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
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
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "LUT Intensity",
                                    tint = colors.accentCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "LUT Intensity",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textPrimary
                                )
                            }
                            Text(
                                text = "${(config.cinemaLutIntensity * 100f).roundToInt()}%",
                                style = MonoMetricStyle,
                                color = colors.accentCyan
                            )
                        }
                        Slider(
                            value = config.cinemaLutIntensity,
                            onValueChange = onCinemaLutIntensityChange,
                            valueRange = 0f..1f,
                            modifier = Modifier.testTag("edit_lut_intensity_slider"),
                            colors = SliderDefaults.colors(
                                thumbColor = colors.accentCyan,
                                activeTrackColor = colors.accentCyan,
                                inactiveTrackColor = colors.trackInactive
                            )
                        )
                    }
                }
            }
        }
    }


@Composable
private fun CinemaLutFilmstripItem(
    label: String,
    tagline: String,
    swatches: List<Color>,
    thumbnail: Bitmap?,
    selected: Boolean,
    isCustom: Boolean,
    badgeText: String = "3D",
    testTag: String,
    onClick: () -> Unit
) {
    val colors = StudioTheme.colors
    val cardShape = RoundedCornerShape(12.dp)

    Column(
        modifier = Modifier
            .width(88.dp)
            .minimumInteractiveComponentSize()
            .clip(cardShape)
            .background(if (selected) colors.accentCyan.copy(alpha = 0.14f) else colors.panel)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) colors.accentCyan else colors.border,
                shape = cardShape
            )
            .clickable(onClick = onClick)
            .padding(5.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Brush.linearGradient(swatches))
        ) {
            if (thumbnail != null && !thumbnail.isRecycled) {
                Image(
                    bitmap = thumbnail.asImageBitmap(),
                    contentDescription = "$label LUT preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (isCustom) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(3.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(CapCutAqua)
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = CapCutDarkInk,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            // Bottom-left 3-dot palette indicator
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                swatches.forEach { dotColor ->
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                }
            }

            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(CapCutAqua),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected LUT",
                        tint = CapCutDarkInk,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) colors.accentCyan else colors.textPrimary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = tagline,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EditSliderRow(
    icon: ImageVector,
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    val pct = (value * 100f).roundToInt()
    val formatted = if (pct > 0) "+$pct%" else "$pct%"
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
                    tint = accent,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary
                )
            }
            Text(
                text = formatted,
                style = MonoMetricStyle,
                color = accent
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = colors.trackInactive
            )
        )
    }
}

@Composable
private fun AudioAdjustToolSection(
    hasAudio: Boolean,
    config: EnhancementConfig,
    onPreserveAudioToggle: (Boolean) -> Unit,
    onAudioGainChange: (Float) -> Unit,
    onAudioNormalizationChange: (AudioNormalizationMode) -> Unit,
    onAudioDenoiseChange: (AudioDenoiseMode) -> Unit,
    onVocalClarityChange: (VocalClarityMode) -> Unit,
    onApplyAudioCleanupPreset: (AudioCleanupPreset) -> Unit,
    onResetAudio: () -> Unit
) {
    val colors = StudioTheme.colors
    val audioActive = hasAudio && config.preserveAudio
    val linearPct = (AudioVolumeNormalizerProcessor.dbToLinear(config.audioGainDb) * 100.0).roundToInt()
    val gainSign = if (config.audioGainDb > 0.05f) "+" else ""
    val gainLabel = String.format(Locale.US, "%s%.1f dB (%d%%)", gainSign, config.audioGainDb, linearPct)
    val limiterEngaged = audioActive && (
        config.audioNormalization != AudioNormalizationMode.OFF ||
            config.audioDenoise != AudioDenoiseMode.OFF ||
            config.vocalClarity != VocalClarityMode.OFF ||
            config.audioGainDb > 0.1f
        )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Audio Track Toggle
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
                        imageVector = if (audioActive) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                        contentDescription = "Audio track",
                        tint = if (audioActive) colors.accentCyan else colors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Output Audio Track",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary
                        )
                        Text(
                            text = when {
                                !hasAudio -> "Source video contains no audio track"
                                !config.preserveAudio -> "Audio muted in exported video"
                                config.audioDenoise != AudioDenoiseMode.OFF || config.vocalClarity != VocalClarityMode.OFF ->
                                    "4-Band DSP Denoise, Vocal Clarity & Limiter active"
                                else -> "${config.exportAudioCodec.label} audio with real-time DSP gain & limiter"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                }
                Switch(
                    checked = audioActive,
                    enabled = hasAudio,
                    onCheckedChange = onPreserveAudioToggle,
                    modifier = Modifier.testTag("edit_audio_enable_toggle"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = colors.accentCyanMid,
                        uncheckedThumbColor = colors.textSecondary,
                        uncheckedTrackColor = colors.trackInactive,
                        uncheckedBorderColor = colors.border
                    )
                )
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.7f))

            // Quick Audio Cleanup Presets (Noise Reduction + Normalization + Vocal Clarity)
            val activeCleanupPreset = AudioCleanupPreset.matchConfig(config)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Quick Cleanup Presets",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (hasAudio) colors.textPrimary else colors.textSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AudioCleanupPreset.entries.forEach { preset ->
                        val selected = audioActive && activeCleanupPreset == preset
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
                                    color = if (selected) colors.accentCyan else colors.border,
                                    shape = shape
                                )
                                .clickable(enabled = hasAudio) { onApplyAudioCleanupPreset(preset) }
                                .padding(vertical = 8.dp, horizontal = 4.dp)
                                .testTag("edit_audio_preset_${preset.name.lowercase()}"),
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
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.7f))

            // Multi-Band Audio Denoiser Selector (4-Band LR4 Crossover + Adaptive Noise Gate)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Multi-band audio denoiser",
                            tint = colors.accentCyan,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = "Multi-Band Audio Denoiser",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (audioActive) colors.textPrimary else colors.textSecondary
                        )
                    }
                    if (audioActive && config.audioDenoise != AudioDenoiseMode.OFF) {
                        Text(
                            text = "4-Band • -${config.audioDenoise.maxBandAttenuationDb.roundToInt()} dB",
                            style = MonoMetricStyle,
                            color = colors.accentCyan
                        )
                    }
                }

                Text(
                    text = "Suppresses wind (<150Hz), room hum, and high-frequency mic hiss across 4 Linkwitz-Riley bands",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AudioDenoiseMode.entries.forEach { mode ->
                        val selected = config.audioDenoise == mode
                        val shape = RoundedCornerShape(12.dp)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(shape)
                                .background(
                                    if (selected && audioActive) colors.accentCyan.copy(alpha = 0.16f)
                                    else colors.panel
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (selected && audioActive) colors.accentCyan else colors.border,
                                    shape = shape
                                )
                                .clickable(enabled = audioActive) { onAudioDenoiseChange(mode) }
                                .padding(vertical = 9.dp, horizontal = 4.dp)
                                .testTag("audio_denoise_${mode.name.lowercase()}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    !audioActive -> colors.textSecondary.copy(alpha = 0.45f)
                                    selected -> colors.textPrimary
                                    else -> colors.textSecondary
                                },
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Text(
                                text = mode.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    !audioActive -> colors.textSecondary.copy(alpha = 0.35f)
                                    selected -> colors.accentCyan
                                    else -> colors.textSecondary.copy(alpha = 0.8f)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.7f))

            // Vocal Clarity Enhancer (De-Mud + 2.4kHz Formant Presence + Air + De-Esser)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = "Vocal clarity enhancer",
                            tint = colors.accentCyanMid,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = "Vocal Clarity Enhancer",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (audioActive) colors.textPrimary else colors.textSecondary
                        )
                    }
                    if (audioActive && config.vocalClarity != VocalClarityMode.OFF) {
                        Text(
                            text = "+${String.format(Locale.US, "%.1f", config.vocalClarity.presenceBoostDb)} dB @ 2.4kHz",
                            style = MonoMetricStyle,
                            color = colors.accentCyanMid
                        )
                    }
                }

                Text(
                    text = "Cuts 280Hz boxiness, lifts 2.4kHz speech intelligibility & air with soft de-essing",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VocalClarityMode.entries.forEach { mode ->
                        val selected = config.vocalClarity == mode
                        val shape = RoundedCornerShape(12.dp)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(shape)
                                .background(
                                    if (selected && audioActive) colors.accentCyanMid.copy(alpha = 0.16f)
                                    else colors.panel
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (selected && audioActive) colors.accentCyanMid else colors.border,
                                    shape = shape
                                )
                                .clickable(enabled = audioActive) { onVocalClarityChange(mode) }
                                .padding(vertical = 9.dp, horizontal = 4.dp)
                                .testTag("vocal_clarity_${mode.name.lowercase()}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    !audioActive -> colors.textSecondary.copy(alpha = 0.45f)
                                    selected -> colors.textPrimary
                                    else -> colors.textSecondary
                                },
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Text(
                                text = mode.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    !audioActive -> colors.textSecondary.copy(alpha = 0.35f)
                                    selected -> colors.accentCyanMid
                                    else -> colors.textSecondary.copy(alpha = 0.8f)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.7f))

            // Auto Loudness Normalization Selector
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
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "Loudness normalization",
                            tint = colors.accentCyanMid,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = "Auto Loudness Normalization",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (audioActive) colors.textPrimary else colors.textSecondary
                        )
                    }
                    if (limiterEngaged) {
                        Text(
                            text = "Limiter On",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.success
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioNormalizationMode.entries.forEach { mode ->
                        val selected = config.audioNormalization == mode
                        val shape = RoundedCornerShape(12.dp)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(shape)
                                .background(
                                    if (selected && audioActive) colors.accentCyan.copy(alpha = 0.16f)
                                    else colors.panel
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (selected && audioActive) colors.accentCyan else colors.border,
                                    shape = shape
                                )
                                .clickable(enabled = audioActive) { onAudioNormalizationChange(mode) }
                                .padding(vertical = 10.dp, horizontal = 6.dp)
                                .testTag("audio_norm_${mode.name.lowercase()}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    !audioActive -> colors.textSecondary.copy(alpha = 0.45f)
                                    selected -> colors.textPrimary
                                    else -> colors.textSecondary
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = mode.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    !audioActive -> colors.textSecondary.copy(alpha = 0.35f)
                                    selected -> colors.accentCyan
                                    else -> colors.textSecondary.copy(alpha = 0.8f)
                                },
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Manual Volume Boost / Trim Slider (-18 dB to +18 dB)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Volume Gain / Boost",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (audioActive) colors.textPrimary else colors.textSecondary
                    )
                    Text(
                        text = gainLabel,
                        style = MonoMetricStyle,
                        color = if (audioActive) colors.accentCyan else colors.textSecondary
                    )
                }

                Slider(
                    value = config.audioGainDb,
                    onValueChange = { onAudioGainChange((it * 2f).roundToInt() / 2f) },
                    enabled = audioActive,
                    valueRange = -18f..18f,
                    modifier = Modifier.testTag("edit_audio_gain_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accentCyan,
                        activeTrackColor = colors.accentCyan,
                        inactiveTrackColor = colors.trackInactive
                    )
                )

                // Quick dB preset pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val presets = listOf(-6f to "-6 dB", 0f to "0 dB", 6f to "+6 dB", 12f to "+12 dB")
                    presets.forEach { (db, text) ->
                        val isSelected = kotlin.math.abs(config.audioGainDb - db) < 0.3f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .background(
                                    if (isSelected && audioActive) colors.accentCyan.copy(alpha = 0.16f)
                                    else colors.panel
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected && audioActive) colors.accentCyan else colors.border,
                                    shape = CircleShape
                                )
                                .clickable(enabled = audioActive) { onAudioGainChange(db) }
                                .padding(vertical = 8.dp)
                                .testTag("audio_gain_preset_${db.roundToInt()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected && audioActive) colors.accentCyan else colors.textSecondary
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onResetAudio,
                    enabled = hasAudio,
                    modifier = Modifier.testTag("edit_reset_audio_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Reset audio settings",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset Audio", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun MetadataEditToolSection(
    metadata: VideoMetadataEdit,
    sourceName: String,
    onUpdateMetadata: (VideoMetadataEdit) -> Unit
) {
    val colors = StudioTheme.colors
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.accentCyan,
        unfocusedBorderColor = colors.border,
        focusedTextColor = colors.textPrimary,
        unfocusedTextColor = colors.textPrimary,
        focusedLabelColor = colors.accentCyan,
        unfocusedLabelColor = colors.textSecondary,
        cursorColor = colors.accentCyan,
        focusedContainerColor = colors.card,
        unfocusedContainerColor = colors.card
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Tags are embedded into the exported MP4 file and Android Gallery metadata.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )

        OutlinedTextField(
            value = metadata.title,
            onValueChange = { onUpdateMetadata(metadata.copy(title = it)) },
            label = { Text("Title (also sets export filename)") },
            placeholder = { Text(sourceName.substringBeforeLast('.'), color = colors.textSecondary.copy(alpha = 0.6f)) },
            singleLine = true,
            colors = fieldColors,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("metadata_title_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = metadata.artist,
                onValueChange = { onUpdateMetadata(metadata.copy(artist = it)) },
                label = { Text("Author / Artist") },
                singleLine = true,
                colors = fieldColors,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("metadata_artist_input")
            )
            OutlinedTextField(
                value = metadata.year,
                onValueChange = { input ->
                    val filtered = input.filter { it.isDigit() }.take(4)
                    onUpdateMetadata(metadata.copy(year = filtered))
                },
                label = { Text("Year") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = fieldColors,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(0.8f)
                    .testTag("metadata_year_input")
            )
        }

        OutlinedTextField(
            value = metadata.album,
            onValueChange = { onUpdateMetadata(metadata.copy(album = it)) },
            label = { Text("Album / Project") },
            singleLine = true,
            colors = fieldColors,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("metadata_album_input")
        )

        OutlinedTextField(
            value = metadata.comment,
            onValueChange = { onUpdateMetadata(metadata.copy(comment = it)) },
            label = { Text("Description / Comment") },
            maxLines = 3,
            colors = fieldColors,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("metadata_comment_input")
        )

        if (metadata.hasAnyMetadata) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = { onUpdateMetadata(VideoMetadataEdit()) },
                    modifier = Modifier.testTag("metadata_clear_button")
                ) {
                    Text("Clear All Tags", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                }
            }
        }
    }
}

private fun buildPreviewColorFilter(
    brightness: Float,
    contrast: Float,
    saturation: Float,
    warmth: Float
): ColorFilter {
    val satMatrix = ColorMatrix().apply { setToSaturation(saturation.coerceIn(0f, 2f)) }
    val bShift = brightness * 255f
    val cTranslate = (1f - contrast) * 128f
    val rWarm = warmth * 40f
    val gWarm = warmth * 8f
    val bWarm = -warmth * 40f

    val gradeMatrix = ColorMatrix(
        floatArrayOf(
            contrast, 0f, 0f, 0f, bShift + cTranslate + rWarm,
            0f, contrast, 0f, 0f, bShift + cTranslate + gWarm,
            0f, 0f, contrast, 0f, bShift + cTranslate + bWarm,
            0f, 0f, 0f, 1f, 0f
        )
    )
    gradeMatrix.timesAssign(satMatrix)
    return ColorFilter.colorMatrix(gradeMatrix)
}

private suspend fun decodeSampleFrame(
    context: android.content.Context,
    uri: Uri,
    durationMs: Long
): Bitmap? = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val timeUs = (durationMs.coerceAtLeast(1000L) * 150L).coerceAtMost(2_000_000L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(
                timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                720,
                480
            )
        } else {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }
    } catch (_: Throwable) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}
