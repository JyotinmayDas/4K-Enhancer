package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.CinemaLutEngine
import com.example.model.CinemaLutParams
import com.example.model.CustomCinemaLutPreset
import com.example.model.EnhancementConfig
import com.example.model.VideoMetadata
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class LutCreatorTab(val label: String, val icon: ImageVector) {
    TONE_CURVE("Tone Curve", Icons.Rounded.ShowChart),
    SAT_CURVE("Sat Curve", Icons.Rounded.Palette),
    COLOR_MATRIX("3×3 Matrix", Icons.Rounded.GridOn)
}

/**
 * Interactive 3D LUT Creator Studio allowing users to sculpt a 5-point Tone Curve,
 * 5-point Luma-vs-Saturation Curve, and 3x3 RGB Color Matrix + Split-Tone,
 * inspect live frame grading & exposure scopes, and save as a personalized cinema preset.
 */
@Composable
fun CustomLutCreatorSheetContent(
    source: VideoMetadata,
    previewFrame: Bitmap?,
    activeConfig: EnhancementConfig,
    editingPreset: CustomCinemaLutPreset?,
    existingCustomCount: Int,
    onSavePreset: (name: String, params: CinemaLutParams, editingId: String?) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    var creatorTab by remember { mutableStateOf(LutCreatorTab.TONE_CURVE) }
    var presetName by remember(editingPreset?.id) {
        mutableStateOf(
            editingPreset?.name ?: "My Cinema ${existingCustomCount + 1}"
        )
    }
    var draftParams by remember(editingPreset?.id) {
        mutableStateOf(
            editingPreset?.params?.copyWith()
                ?: if (activeConfig.isLutActive) activeConfig.activeLutParams.copyWith()
                else CinemaLutParams.identity()
        )
    }
    var selectedMatrixRow by remember { mutableIntStateOf(0) }
    var holdOriginal by remember { mutableStateOf(false) }
    var showScopes by remember { mutableStateOf(false) }

    // Live graded bitmap rendered from draftParams
    var gradedBitmap by remember(previewFrame) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(previewFrame, draftParams) {
        val src = previewFrame
        if (src == null || src.isRecycled) {
            val old = gradedBitmap
            gradedBitmap = null
            if (old != null && old !== src && !old.isRecycled) old.recycle()
            return@LaunchedEffect
        }
        val rendered = withContext(Dispatchers.Default) {
            CinemaLutEngine.applyLutToBitmap(
                source = src,
                params = draftParams,
                intensity = 1f
            )
        }
        val old = gradedBitmap
        gradedBitmap = rendered
        if (old != null && old !== src && old !== rendered && !old.isRecycled) {
            old.recycle()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            gradedBitmap?.let { if (!it.isRecycled) it.recycle() }
            gradedBitmap = null
        }
    }

    val liveSwatches = remember(draftParams) {
        CinemaLutEngine.computeSwatchColors(draftParams).map { Color(it) }
    }
    val scopePreviewConfig = remember(activeConfig, draftParams, presetName) {
        activeConfig.copy(
            activeCustomLut = CustomCinemaLutPreset(
                id = "draft_preview",
                name = presetName.ifBlank { "Draft LUT" },
                params = draftParams
            ),
            cinemaLutIntensity = 1.0f
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Row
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
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brush.linearGradient(liveSwatches))
                        .border(1.dp, colors.accentCyan.copy(alpha = 0.7f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column {
                    Text(
                        text = if (editingPreset != null) "Edit 3D LUT Preset" else "Custom 3D LUT Studio",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "17×17×17 Matrix + Tone & Sat Curves",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { draftParams = CinemaLutParams.identity() },
                    modifier = Modifier.testTag("custom_lut_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Reset LUT to neutral identity",
                        tint = colors.textSecondary
                    )
                }
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("custom_lut_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close custom LUT studio",
                        tint = colors.textPrimary
                    )
                }
            }
        }

        // Live Frame Preview Card + Hold Original Compare + Scopes Toggle
        val safeAspect = source.aspectRatio.coerceIn(0.6f, 2.2f)
        val shownBitmap = if (holdOriginal) previewFrame else (gradedBitmap ?: previewFrame)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.Black,
            border = BorderStroke(1.dp, colors.border)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 148.dp, max = 195.dp)
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                if (shownBitmap != null && !shownBitmap.isRecycled) {
                    Image(
                        bitmap = shownBitmap.asImageBitmap(),
                        contentDescription = if (holdOriginal) "Original frame" else "Custom LUT graded frame",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .aspectRatio(safeAspect, matchHeightConstraintsFirst = safeAspect < 1f)
                            .clip(RoundedCornerShape(10.dp))
                    )
                } else {
                    CircularProgressIndicator(
                        color = CapCutAqua,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Live 3-swatch pill top-left
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    liveSwatches.forEach { swatch ->
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(swatch)
                        )
                    }
                    Text(
                        text = if (holdOriginal) "ORIGINAL" else "CUSTOM LUT",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (holdOriginal) Color.White else CapCutAqua,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Top-right Scopes toggle & Hold-Original compare controls
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(if (showScopes) CapCutAqua else Color.Black.copy(alpha = 0.72f))
                            .border(1.dp, CapCutAqua.copy(alpha = 0.55f), CircleShape)
                            .clickable { showScopes = !showScopes }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("custom_lut_toggle_scopes_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Toggle exposure scopes",
                            tint = if (showScopes) CapCutDarkInk else Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Scopes",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (showScopes) CapCutDarkInk else Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(if (holdOriginal) Color.White else Color.Black.copy(alpha = 0.72f))
                            .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    holdOriginal = true
                                    try {
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            if (ev.changes.none { it.pressed }) break
                                        }
                                    } finally {
                                        holdOriginal = false
                                    }
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("custom_lut_compare_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Compare,
                            contentDescription = "Hold to view original frame",
                            tint = if (holdOriginal) CapCutDarkInk else Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Compare",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (holdOriginal) CapCutDarkInk else Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        if (showScopes) {
            ColorExposureScopesCard(
                previewFrame = previewFrame,
                config = scopePreviewConfig
            )
        }

        // 3-Tab Studio Switcher: Tone Curve | Sat Curve | 3x3 Matrix
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(colors.card)
                .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LutCreatorTab.entries.forEach { tab ->
                val selected = creatorTab == tab
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint))
                            else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                        )
                        .clickable { creatorTab = tab }
                        .padding(vertical = 8.dp, horizontal = 6.dp)
                        .testTag("custom_lut_tab_${tab.name.lowercase()}"),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) CapCutDarkInk else colors.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) CapCutDarkInk else colors.textSecondary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Active Tab Editor Panel
        when (creatorTab) {
            LutCreatorTab.TONE_CURVE -> {
                ToneCurveEditorSection(
                    params = draftParams,
                    onParamsChange = { draftParams = it }
                )
            }

            LutCreatorTab.SAT_CURVE -> {
                SaturationCurveEditorSection(
                    params = draftParams,
                    onParamsChange = { draftParams = it }
                )
            }

            LutCreatorTab.COLOR_MATRIX -> {
                ColorMatrixEditorSection(
                    params = draftParams,
                    selectedRow = selectedMatrixRow,
                    onSelectRow = { selectedMatrixRow = it },
                    onParamsChange = { draftParams = it }
                )
            }
        }

        // Preset Name + Save Preset Bar
        Surface(
            shape = RoundedCornerShape(16.dp),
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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Save as Cinema Preset",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (activeConfig.isLutActive) {
                        TextButton(
                            onClick = {
                                draftParams = activeConfig.activeLutParams.copyWith()
                            },
                            modifier = Modifier.testTag("custom_lut_seed_active_button")
                        ) {
                            Text(
                                text = "Copy ${activeConfig.activeLutLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accentCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it.take(28) },
                    label = { Text("Preset Name") },
                    placeholder = { Text("e.g. Moody Teal & Film") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_lut_name_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accentCyan,
                        unfocusedBorderColor = colors.border,
                        focusedLabelColor = colors.accentCyan,
                        unfocusedLabelColor = colors.textSecondary,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary
                    )
                )

                Button(
                    onClick = {
                        onSavePreset(presetName, draftParams, editingPreset?.id)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("save_custom_lut_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CapCutAqua,
                        contentColor = CapCutDarkInk
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (editingPreset != null) "Update 3D LUT Preset" else "Save 3D LUT Preset",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ToneCurveEditorSection(
    params: CinemaLutParams,
    onParamsChange: (CinemaLutParams) -> Unit
) {
    val colors = StudioTheme.colors
    val knotLabels = remember { listOf("Blk", "Shd", "Mid", "Hlt", "Wht") }

    Surface(
        shape = RoundedCornerShape(16.dp),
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
                Column {
                    Text(
                        text = "Master Luma Tone Curve",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Drag nodes up/down to lift shadows or roll off highlights",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }

            // Quick Curve Shapes
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CurvePresetChip("Linear", testTag = "tone_preset_linear") {
                    onParamsChange(
                        params.copyWith(
                            toneCurve = CinemaLutParams.IDENTITY_TONE_CURVE.copyOf(),
                            sCurveStrength = 0f,
                            fadeLift = 0f
                        )
                    )
                }
                CurvePresetChip("Filmic S", testTag = "tone_preset_filmic") {
                    onParamsChange(
                        params.copyWith(
                            toneCurve = floatArrayOf(0.02f, 0.19f, 0.50f, 0.81f, 0.96f),
                            sCurveStrength = 0.22f,
                            fadeLift = 0.02f
                        )
                    )
                }
                CurvePresetChip("Matte Lift", testTag = "tone_preset_matte") {
                    onParamsChange(
                        params.copyWith(
                            toneCurve = floatArrayOf(0.08f, 0.27f, 0.52f, 0.76f, 0.94f),
                            sCurveStrength = 0.10f,
                            fadeLift = 0.05f
                        )
                    )
                }
                CurvePresetChip("Crisp Punch", testTag = "tone_preset_crisp") {
                    onParamsChange(
                        params.copyWith(
                            toneCurve = floatArrayOf(0f, 0.15f, 0.52f, 0.86f, 1.0f),
                            sCurveStrength = 0.30f,
                            fadeLift = 0f
                        )
                    )
                }
            }

            // Interactive 5-Point Draggable Tone Curve Canvas
            Interactive5PointCurveCanvas(
                knots = params.toneCurve,
                minY = 0f,
                maxY = 1f,
                isIdentityDiagonal = true,
                curveColor = colors.accentCyan,
                testTag = "tone_curve_canvas",
                onKnotsChange = { updated ->
                    onParamsChange(params.copyWith(toneCurve = updated))
                }
            )

            // Knot Readout Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                knotLabels.forEachIndexed { idx, label ->
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.panel,
                        border = BorderStroke(1.dp, colors.border.copy(alpha = 0.6f))
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            Text(
                                text = String.format(Locale.US, "%.2f", params.toneCurve[idx]),
                                style = MonoMetricStyle,
                                color = colors.accentCyan
                            )
                        }
                    }
                }
            }

            // Filmic S-Curve & Matte Lift Sliders
            CreatorSliderRow(
                label = "S-Curve Contrast",
                valueText = "${(params.sCurveStrength * 100f).roundToInt()}%",
                value = params.sCurveStrength,
                range = 0f..0.80f,
                accent = colors.accentCyan,
                testTag = "custom_lut_scurve_slider",
                onValueChange = { onParamsChange(params.copyWith(sCurveStrength = it)) }
            )
            CreatorSliderRow(
                label = "Matte Black Lift",
                valueText = "${(params.fadeLift * 100f).roundToInt()}%",
                value = params.fadeLift,
                range = 0f..0.15f,
                accent = colors.accentBlue,
                testTag = "custom_lut_fade_slider",
                onValueChange = { onParamsChange(params.copyWith(fadeLift = it)) }
            )
        }
    }
}

@Composable
private fun SaturationCurveEditorSection(
    params: CinemaLutParams,
    onParamsChange: (CinemaLutParams) -> Unit
) {
    val colors = StudioTheme.colors
    val knotLabels = remember { listOf("Blk", "Shd", "Mid", "Hlt", "Wht") }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column {
                Text(
                    text = "Luma vs Saturation Curve",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Control color intensity per luminance zone (0.0x muted → 2.0x vivid)",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CurvePresetChip("Neutral 1.0x", testTag = "sat_preset_neutral") {
                    onParamsChange(
                        params.copyWith(
                            saturationCurve = CinemaLutParams.IDENTITY_SAT_CURVE.copyOf(),
                            lutSaturation = 1f
                        )
                    )
                }
                CurvePresetChip("Clean Shadows", testTag = "sat_preset_clean_shadows") {
                    onParamsChange(
                        params.copyWith(
                            saturationCurve = floatArrayOf(0.45f, 0.85f, 1.12f, 1.05f, 0.78f),
                            lutSaturation = 1.06f
                        )
                    )
                }
                CurvePresetChip("Pop Midtones", testTag = "sat_preset_pop_midtones") {
                    onParamsChange(
                        params.copyWith(
                            saturationCurve = floatArrayOf(0.75f, 1.05f, 1.42f, 1.22f, 0.88f),
                            lutSaturation = 1.10f
                        )
                    )
                }
                CurvePresetChip("Muted Film", testTag = "sat_preset_muted") {
                    onParamsChange(
                        params.copyWith(
                            saturationCurve = floatArrayOf(0.65f, 0.78f, 0.86f, 0.80f, 0.60f),
                            lutSaturation = 0.88f
                        )
                    )
                }
            }

            Interactive5PointCurveCanvas(
                knots = params.saturationCurve,
                minY = 0f,
                maxY = 2f,
                isIdentityDiagonal = false,
                curveColor = colors.accentCyanMid,
                testTag = "sat_curve_canvas",
                onKnotsChange = { updated ->
                    onParamsChange(params.copyWith(saturationCurve = updated))
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                knotLabels.forEachIndexed { idx, label ->
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.panel,
                        border = BorderStroke(1.dp, colors.border.copy(alpha = 0.6f))
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            Text(
                                text = String.format(Locale.US, "%.2fx", params.saturationCurve[idx]),
                                style = MonoMetricStyle,
                                color = colors.accentCyanMid
                            )
                        }
                    }
                }
            }

            CreatorSliderRow(
                label = "Master LUT Saturation",
                valueText = String.format(Locale.US, "%.2fx", params.lutSaturation),
                value = params.lutSaturation,
                range = 0f..1.80f,
                accent = colors.accentCyanMid,
                testTag = "custom_lut_master_sat_slider",
                onValueChange = { onParamsChange(params.copyWith(lutSaturation = it)) }
            )
        }
    }
}

@Composable
private fun ColorMatrixEditorSection(
    params: CinemaLutParams,
    selectedRow: Int,
    onSelectRow: (Int) -> Unit,
    onParamsChange: (CinemaLutParams) -> Unit
) {
    val colors = StudioTheme.colors
    val rowTitles = remember { listOf("Red Output", "Green Output", "Blue Output") }
    val rowAccents = listOf(Color(0xFFFF5252), Color(0xFF34D399), Color(0xFF448AFF))
    val activeRowArray = when (selectedRow) {
        0 -> params.row0
        1 -> params.row1
        else -> params.row2
    }

    val updateRowChannel: (Int, Float) -> Unit = { colIdx, newVal ->
        val updatedRow = activeRowArray.copyOf().apply { this[colIdx] = newVal }
        when (selectedRow) {
            0 -> onParamsChange(params.copyWith(row0 = updatedRow))
            1 -> onParamsChange(params.copyWith(row1 = updatedRow))
            else -> onParamsChange(params.copyWith(row2 = updatedRow))
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column {
                Text(
                    text = "3×3 RGB Color Matrix & Split-Tone",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Mix Red, Green, and Blue source channels into each output channel",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }

            // Matrix Quick Presets
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CurvePresetChip("Identity", testTag = "matrix_preset_identity") {
                    onParamsChange(
                        params.copyWith(
                            row0 = floatArrayOf(1f, 0f, 0f),
                            row1 = floatArrayOf(0f, 1f, 0f),
                            row2 = floatArrayOf(0f, 0f, 1f),
                            shadowTint = floatArrayOf(0f, 0f, 0f),
                            highlightTint = floatArrayOf(0f, 0f, 0f)
                        )
                    )
                }
                CurvePresetChip("Teal & Gold", testTag = "matrix_preset_teal_gold") {
                    onParamsChange(
                        params.copyWith(
                            row0 = floatArrayOf(1.10f, -0.02f, -0.06f),
                            row1 = floatArrayOf(-0.02f, 1.02f, 0.02f),
                            row2 = floatArrayOf(-0.08f, 0.06f, 1.06f),
                            shadowTint = floatArrayOf(-0.06f, 0.03f, 0.09f),
                            highlightTint = floatArrayOf(0.11f, 0.05f, -0.09f)
                        )
                    )
                }
                CurvePresetChip("Silver Bleach", testTag = "matrix_preset_bleach") {
                    onParamsChange(
                        params.copyWith(
                            row0 = floatArrayOf(0.72f, 0.24f, 0.04f),
                            row1 = floatArrayOf(0.16f, 0.78f, 0.06f),
                            row2 = floatArrayOf(0.10f, 0.24f, 0.68f),
                            shadowTint = floatArrayOf(-0.03f, 0.01f, 0.04f),
                            highlightTint = floatArrayOf(0.05f, 0.04f, -0.02f)
                        )
                    )
                }
                CurvePresetChip("Emerald Dusk", testTag = "matrix_preset_emerald") {
                    onParamsChange(
                        params.copyWith(
                            row0 = floatArrayOf(0.92f, 0.06f, -0.03f),
                            row1 = floatArrayOf(0.02f, 1.08f, 0.03f),
                            row2 = floatArrayOf(-0.04f, 0.08f, 0.96f),
                            shadowTint = floatArrayOf(-0.04f, 0.06f, 0.05f),
                            highlightTint = floatArrayOf(0.07f, 0.04f, -0.05f)
                        )
                    )
                }
            }

            // Output Row Selector Pills with live 3x3 coefficients preview
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowTitles.forEachIndexed { rowIdx, title ->
                    val selected = selectedRow == rowIdx
                    val accent = rowAccents[rowIdx]
                    val rowArr = when (rowIdx) {
                        0 -> params.row0
                        1 -> params.row1
                        else -> params.row2
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectRow(rowIdx) }
                            .testTag("matrix_row_selector_$rowIdx"),
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) accent.copy(alpha = 0.16f) else colors.panel,
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) accent else colors.border
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) accent else colors.textPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%.2f  %.2f  %.2f",
                                    rowArr[0],
                                    rowArr[1],
                                    rowArr[2]
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // RGB Source Weight Sliders for Selected Output Channel
            CreatorSliderRow(
                label = "Red Input → ${rowTitles[selectedRow]}",
                valueText = String.format(Locale.US, "%+.2f", activeRowArray[0]),
                value = activeRowArray[0],
                range = -0.50f..1.50f,
                accent = rowAccents[0],
                testTag = "matrix_slider_r",
                onValueChange = { updateRowChannel(0, it) }
            )
            CreatorSliderRow(
                label = "Green Input → ${rowTitles[selectedRow]}",
                valueText = String.format(Locale.US, "%+.2f", activeRowArray[1]),
                value = activeRowArray[1],
                range = -0.50f..1.50f,
                accent = rowAccents[1],
                testTag = "matrix_slider_g",
                onValueChange = { updateRowChannel(1, it) }
            )
            CreatorSliderRow(
                label = "Blue Input → ${rowTitles[selectedRow]}",
                valueText = String.format(Locale.US, "%+.2f", activeRowArray[2]),
                value = activeRowArray[2],
                range = -0.50f..1.50f,
                accent = rowAccents[2],
                testTag = "matrix_slider_b",
                onValueChange = { updateRowChannel(2, it) }
            )

            // Split-Tone Warm/Cool Balance Controls
            val shadowBalance = ((params.shadowTint[0] - params.shadowTint[2]) * 0.5f).coerceIn(-0.25f, 0.25f)
            val highlightBalance = ((params.highlightTint[0] - params.highlightTint[2]) * 0.5f).coerceIn(-0.25f, 0.25f)
            CreatorSliderRow(
                label = "Shadow Tint (Teal ↔ Warm)",
                valueText = String.format(Locale.US, "%+.0f", shadowBalance * 100f),
                value = shadowBalance,
                range = -0.25f..0.25f,
                accent = colors.accentCyan,
                testTag = "matrix_shadow_split_slider",
                onValueChange = { v ->
                    onParamsChange(
                        params.copyWith(
                            shadowTint = floatArrayOf(v, -abs(v) * 0.08f + if (v < 0) -v * 0.3f else v * 0.15f, -v)
                        )
                    )
                }
            )
            CreatorSliderRow(
                label = "Highlight Tint (Cool ↔ Gold)",
                valueText = String.format(Locale.US, "%+.0f", highlightBalance * 100f),
                value = highlightBalance,
                range = -0.25f..0.25f,
                accent = colors.warning,
                testTag = "matrix_highlight_split_slider",
                onValueChange = { v ->
                    onParamsChange(
                        params.copyWith(
                            highlightTint = floatArrayOf(v, v * 0.42f, -v * 0.85f)
                        )
                    )
                }
            )
        }
    }
}

@Composable
private fun Interactive5PointCurveCanvas(
    knots: FloatArray,
    minY: Float,
    maxY: Float,
    isIdentityDiagonal: Boolean,
    curveColor: Color,
    testTag: String,
    onKnotsChange: (FloatArray) -> Unit
) {
    val latestKnots by rememberUpdatedState(knots.copyOf())
    val latestOnChange by rememberUpdatedState(onKnotsChange)
    var activeKnotIdx by remember { mutableIntStateOf(-1) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0A0D14))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
            .pointerInput(minY, maxY) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val pad = 16.dp.toPx()
                    val plotW = (w - pad * 2f).coerceAtLeast(1f)
                    val plotH = (h - pad * 2f).coerceAtLeast(1f)

                    val normX = ((down.position.x - pad) / plotW).coerceIn(0f, 1f)
                    val idx = (normX * 4f).roundToInt().coerceIn(0, 4)
                    activeKnotIdx = idx

                    fun updateAtPosition(posY: Float) {
                        val fracY = (1f - (posY - pad) / plotH).coerceIn(0f, 1f)
                        val mappedY = (minY + fracY * (maxY - minY)).coerceIn(minY, maxY)
                        val next = latestKnots.copyOf()
                        if (idx in next.indices) {
                            next[idx] = mappedY
                            latestOnChange(next)
                        }
                    }

                    down.consume()
                    updateAtPosition(down.position.y)

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        updateAtPosition(change.position.y)
                    }
                    activeKnotIdx = -1
                }
            }
            .testTag(testTag)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pad = 16.dp.toPx()
            val plotW = (size.width - pad * 2f).coerceAtLeast(1f)
            val plotH = (size.height - pad * 2f).coerceAtLeast(1f)
            val rangeY = (maxY - minY).coerceAtLeast(0.01f)

            fun xFor(t: Float): Float = pad + t * plotW
            fun yFor(v: Float): Float {
                val frac = ((v - minY) / rangeY).coerceIn(0f, 1f)
                return pad + (1f - frac) * plotH
            }

            // 4x4 Pro Grid
            val gridStroke = 1.dp.toPx()
            for (i in 0..4) {
                val frac = i / 4f
                val gx = pad + frac * plotW
                val gy = pad + frac * plotH
                val lineColor = Color.White.copy(alpha = if (i == 2) 0.16f else 0.08f)
                drawLine(lineColor, Offset(gx, pad), Offset(gx, pad + plotH), strokeWidth = gridStroke)
                drawLine(lineColor, Offset(pad, gy), Offset(pad + plotW, gy), strokeWidth = gridStroke)
            }

            // Identity Guide (Diagonal for Tone, Horizontal 1.0x for Sat)
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            if (isIdentityDiagonal) {
                drawLine(
                    color = Color.White.copy(alpha = 0.28f),
                    start = Offset(xFor(0f), yFor(0f)),
                    end = Offset(xFor(1f), yFor(1f)),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = dashEffect
                )
            } else {
                val midY = yFor(1.0f)
                drawLine(
                    color = Color.White.copy(alpha = 0.28f),
                    start = Offset(pad, midY),
                    end = Offset(pad + plotW, midY),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = dashEffect
                )
            }

            // Sample smooth cubic Hermite curve
            val samples = 64
            val strokePath = Path()
            val fillPath = Path()
            for (s in 0..samples) {
                val t = s.toFloat() / samples.toFloat()
                val v = CinemaLutEngine.eval5PointCurve(t, knots, minY, maxY)
                val px = xFor(t)
                val py = yFor(v)
                if (s == 0) {
                    strokePath.moveTo(px, py)
                    fillPath.moveTo(px, pad + plotH)
                    fillPath.lineTo(px, py)
                } else {
                    strokePath.lineTo(px, py)
                    fillPath.lineTo(px, py)
                }
            }
            fillPath.lineTo(xFor(1f), pad + plotH)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(curveColor.copy(alpha = 0.28f), Color.Transparent),
                    startY = pad,
                    endY = pad + plotH
                )
            )
            drawPath(
                path = strokePath,
                color = curveColor,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // 5 Control Nodes
            for (i in 0 until 5) {
                val kx = xFor(i / 4f)
                val ky = yFor(knots.getOrElse(i) { minY })
                val isActive = activeKnotIdx == i
                val radius = if (isActive) 9.dp.toPx() else 6.5.dp.toPx()

                if (isActive) {
                    drawCircle(
                        color = curveColor.copy(alpha = 0.30f),
                        radius = 15.dp.toPx(),
                        center = Offset(kx, ky)
                    )
                }
                drawCircle(
                    color = Color(0xFF0A0D14),
                    radius = radius,
                    center = Offset(kx, ky)
                )
                drawCircle(
                    color = if (isActive) Color.White else curveColor,
                    radius = radius,
                    center = Offset(kx, ky),
                    style = Stroke(width = 2.2.dp.toPx())
                )
            }
        }
    }
}

@Composable
private fun CurvePresetChip(
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    val colors = StudioTheme.colors
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .background(colors.panel)
            .border(1.dp, colors.border, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textPrimary,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun CreatorSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    val colors = StudioTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textPrimary,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = valueText,
                style = MonoMetricStyle,
                color = accent
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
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
