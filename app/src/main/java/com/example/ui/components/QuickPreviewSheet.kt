package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.engine.QuickPreviewFrameResult
import com.example.engine.SingleFramePreviewRenderer
import com.example.model.EnhancementConfig
import com.example.model.StabilizationMode
import com.example.model.TargetResolution
import com.example.model.TrimRange
import com.example.model.VideoMetadata
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutBlack
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Prominent single-frame Quick Preview launch bar shown on the Ready Studio screen
 * right below the 2K/4K buttons so users can inspect output quality before full export.
 */
@Composable
fun QuickPreviewLaunchCard(
    config: EnhancementConfig,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    val activeFilterCount = remember(config) { config.activeFilterSummary().size }
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag("quick_preview_button"),
        shape = shape,
        color = colors.card,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.horizontalGradient(
                listOf(colors.accentCyan.copy(alpha = 0.6f), colors.accentCyanMid.copy(alpha = 0.6f))
            )
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(colors.accentCyan.copy(alpha = 0.22f), colors.accentCyanMid.copy(alpha = 0.22f))
                        )
                    )
                    .border(1.dp, colors.accentCyan.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Compare,
                    contentDescription = "Quick single-frame preview",
                    tint = colors.accentCyan,
                    modifier = Modifier.size(21.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Quick Preview (1 Frame)",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (activeFilterCount > 0) {
                        "Inspect $activeFilterCount active settings on a static frame first"
                    } else {
                        "Verify 2K/4K output quality before full video export"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.accentCyan.copy(alpha = 0.14f))
                    .border(1.dp, colors.accentCyan.copy(alpha = 0.55f), CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "Inspect",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accentCyan,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * Interactive single-frame Quick Preview modal sheet rendering the exact OpenGL ES 2.0
 * enhancement shader on a chosen frame with Before/After split curtain, 1x/2x/4x zoom & pan,
 * frame scrubber, 2K/4K toggle, and direct commit to full-length enhancement.
 */
@Composable
fun QuickPreviewSheetContent(
    source: VideoMetadata,
    config: EnhancementConfig,
    initialTimestampMs: Long,
    onDismiss: () -> Unit,
    onStartEnhance: (TargetResolution) -> Unit,
    onTemporalDenoiseChange: (Float) -> Unit = {},
    onTemporalDenoisePreviewToggle: (Boolean) -> Unit = {}
) {
    val colors = StudioTheme.colors
    val context = LocalContext.current
    val totalDurationMs = source.durationMs.coerceAtLeast(1L)
    val minTimestampMs = remember(config.trimRange, totalDurationMs) {
        if (config.trimRange.isTrimmed(totalDurationMs)) {
            config.trimRange.effectiveStartMs(totalDurationMs)
        } else 0L
    }
    val maxTimestampMs = remember(config.trimRange, totalDurationMs) {
        if (config.trimRange.isTrimmed(totalDurationMs)) {
            config.trimRange.effectiveEndMs(totalDurationMs)
        } else totalDurationMs
    }

    var selectedTarget by remember { mutableStateOf(TargetResolution.RES_4K) }
    var sliderTimestampMs by remember(source.uri, minTimestampMs, maxTimestampMs) {
        mutableLongStateOf(initialTimestampMs.coerceIn(minTimestampMs, maxTimestampMs))
    }
    var committedTimestampMs by remember(source.uri, minTimestampMs, maxTimestampMs) {
        mutableLongStateOf(initialTimestampMs.coerceIn(minTimestampMs, maxTimestampMs))
    }
    var renderRetryToken by remember { mutableIntStateOf(0) }

    var previewResult by remember { mutableStateOf<QuickPreviewFrameResult?>(null) }
    var isRendering by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var splitFraction by remember { mutableFloatStateOf(0.5f) }
    var zoomLevel by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var isHoldingOriginal by remember { mutableStateOf(false) }
    var temporalSliderValue by remember(config.temporalDenoiseAmount) {
        mutableFloatStateOf(config.temporalDenoiseAmount)
    }

    LaunchedEffect(source.uri, committedTimestampMs, selectedTarget, config, renderRetryToken) {
        isRendering = true
        errorMessage = null
        val renderOutcome = SingleFramePreviewRenderer.renderPreviewFrame(
            context = context,
            videoUri = source.uri,
            timestampMs = committedTimestampMs,
            durationMs = totalDurationMs,
            config = config,
            targetResolution = selectedTarget
        )
        renderOutcome
            .onSuccess { result ->
                previewResult = result
                isRendering = false
            }
            .onFailure { err ->
                errorMessage = err.message ?: "Failed to render preview frame."
                isRendering = false
            }
    }

    val (editedW, editedH) = remember(source.displayWidth, source.displayHeight, config) {
        config.computeEditedSourceDimensions(source.displayWidth, source.displayHeight)
    }
    val (targetW, targetH) = remember(editedW, editedH, selectedTarget) {
        selectedTarget.computeOutputDimensions(editedW, editedH)
    }
    val activeFilters = remember(config) { config.activeFilterSummary() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .testTag("quick_preview_sheet"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header row + 2K/4K resolution toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Quick Preview",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                val statusSubtitle = when {
                    isRendering -> "Rendering ${selectedTarget.badge} frame..."
                    previewResult != null -> {
                        val r = previewResult!!
                        val engineTag = if (r.usedGpuShader) "GPU Shader" else "CPU Filter"
                        "$engineTag • ${r.renderTimeMs} ms • ${r.previewWidth}×${r.previewHeight} preview"
                    }
                    else -> "Single-frame quality check"
                }
                Text(
                    text = statusSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isRendering) colors.accentCyan else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Strictly 2K & 4K target toggle
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.card)
                    .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TargetResolution.entries.forEach { res ->
                    val selected = res == selectedTarget
                    val bgColor = when {
                        selected && res == TargetResolution.RES_4K -> CapCutAqua
                        selected -> colors.accentCyanMid
                        else -> Color.Transparent
                    }
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(9.dp))
                            .background(bgColor)
                            .clickable {
                                if (selectedTarget != res) {
                                    selectedTarget = res
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag(
                                if (res == TargetResolution.RES_2K) {
                                    "quick_preview_target_2k"
                                } else {
                                    "quick_preview_target_4k"
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (res == TargetResolution.RES_2K) "2K" else "4K",
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                selected && res == TargetResolution.RES_4K -> CapCutDarkInk
                                selected -> Color.White
                                else -> colors.textSecondary
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Interactive Before / After Split-Screen Inspection Viewport
        QuickPreviewSplitViewport(
            result = previewResult,
            fallbackAspectRatio = (editedW.toFloat() / editedH.coerceAtLeast(1).toFloat()).coerceIn(0.6f, 2.2f),
            selectedTarget = selectedTarget,
            isRendering = isRendering,
            errorMessage = errorMessage,
            splitFraction = splitFraction,
            onSplitChange = { splitFraction = it.coerceIn(0.06f, 0.94f) },
            zoomLevel = zoomLevel,
            onZoomChange = { newZoom ->
                zoomLevel = newZoom
                if (newZoom <= 1.01f) {
                    panOffset = Offset.Zero
                }
            },
            panOffset = panOffset,
            onPanChange = { panOffset = it },
            isHoldingOriginal = isHoldingOriginal,
            onHoldOriginalChange = { isHoldingOriginal = it },
            onRetry = { renderRetryToken++ }
        )

        // Compact AI Temporal Denoise Real-Time Control Strip
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.card,
            border = BorderStroke(
                width = 1.dp,
                color = if (config.temporalDenoiseAmount > 0.005f && config.temporalDenoisePreviewEnabled) {
                    colors.accentCyan.copy(alpha = 0.5f)
                } else {
                    colors.border.copy(alpha = 0.7f)
                }
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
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
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "AI Temporal Denoise",
                            tint = if (temporalSliderValue > 0.005f) colors.accentCyan else colors.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "AI Temporal NR",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = "${(temporalSliderValue * 100f).roundToInt()}%",
                            style = MonoMetricStyle,
                            color = if (temporalSliderValue > 0.005f) colors.accentCyan else colors.textSecondary
                        )
                    }

                    val previewOn = config.temporalDenoisePreviewEnabled
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(
                                if (previewOn) colors.accentCyan.copy(alpha = 0.16f) else colors.panel
                            )
                            .border(
                                width = 1.dp,
                                color = if (previewOn) colors.accentCyan else colors.border,
                                shape = CircleShape
                            )
                            .clickable { onTemporalDenoisePreviewToggle(!previewOn) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("quick_preview_temporal_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = "Toggle real-time temporal denoise preview",
                            tint = if (previewOn) colors.accentCyan else colors.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (previewOn) "Preview ON" else "Preview OFF",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (previewOn) colors.accentCyan else colors.textSecondary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

                Slider(
                    value = temporalSliderValue,
                    onValueChange = { temporalSliderValue = it },
                    onValueChangeFinished = {
                        onTemporalDenoiseChange(temporalSliderValue)
                    },
                    valueRange = 0f..1f,
                    modifier = Modifier.testTag("quick_preview_temporal_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accentCyan,
                        activeTrackColor = colors.accentCyan,
                        inactiveTrackColor = colors.trackInactive
                    )
                )
            }
        }

        // Frame Timestamp Scrubber (-1s / Slider / +1s)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border.copy(alpha = 0.7f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (config.trimRange.isTrimmed(totalDurationMs)) {
                            "Inspect Frame (Trimmed Range)"
                        } else {
                            "Inspect Frame Timestamp"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textSecondary
                    )
                    Text(
                        text = "${TrimRange.formatPreciseTimecode(sliderTimestampMs)} / ${TrimRange.formatPreciseTimecode(maxTimestampMs)}",
                        style = MonoMetricStyle,
                        color = colors.accentCyan
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = {
                            val stepped = (sliderTimestampMs - 1000L).coerceIn(minTimestampMs, maxTimestampMs)
                            sliderTimestampMs = stepped
                            committedTimestampMs = stepped
                        },
                        enabled = sliderTimestampMs > minTimestampMs,
                        modifier = Modifier.testTag("quick_preview_step_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FastRewind,
                            contentDescription = "Previous second frame",
                            tint = if (sliderTimestampMs > minTimestampMs) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    val rangeSpan = (maxTimestampMs - minTimestampMs).coerceAtLeast(1L)
                    val sliderFraction = ((sliderTimestampMs - minTimestampMs).toFloat() / rangeSpan.toFloat()).coerceIn(0f, 1f)
                    Slider(
                        value = sliderFraction,
                        onValueChange = { frac ->
                            sliderTimestampMs = minTimestampMs + (frac * rangeSpan).roundToLong()
                        },
                        onValueChangeFinished = {
                            committedTimestampMs = sliderTimestampMs
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_preview_frame_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = colors.accentCyanMid,
                            activeTrackColor = colors.accentCyanMid,
                            inactiveTrackColor = colors.trackInactive
                        )
                    )

                    IconButton(
                        onClick = {
                            val stepped = (sliderTimestampMs + 1000L).coerceIn(minTimestampMs, maxTimestampMs)
                            sliderTimestampMs = stepped
                            committedTimestampMs = stepped
                        },
                        enabled = sliderTimestampMs < maxTimestampMs,
                        modifier = Modifier.testTag("quick_preview_step_forward_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FastForward,
                            contentDescription = "Next second frame",
                            tint = if (sliderTimestampMs < maxTimestampMs) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Resolution & Active Filter Pipeline Summary
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border.copy(alpha = 0.7f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Export Output",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textSecondary
                    )
                    Text(
                        text = "${source.resolutionText}  →  $targetW × $targetH",
                        style = MonoMetricStyle,
                        color = colors.textPrimary
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (activeFilters.isEmpty()) {
                        FilterPreviewChip(label = "Clean Upscale Only", accent = colors.accentBlue)
                    } else {
                        activeFilters.forEach { chip ->
                            FilterPreviewChip(label = chip, accent = colors.accentCyanMid)
                        }
                    }
                }

                if (config.stabilizationMode != StabilizationMode.OFF || config.hasSpeedEdits) {
                    Text(
                        text = "Deshake crop zoom is previewed here; full motion smoothing & speed pacing apply during full export.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }
        }

        // Footer CTAs: Back to Edit + Commit Full Enhance
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .height(52.dp)
                    .testTag("quick_preview_back_button"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.border),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary)
            ) {
                Text(
                    text = "Adjust",
                    style = MaterialTheme.typography.labelLarge
                )
            }

            val commitGradient = if (selectedTarget == TargetResolution.RES_4K) {
                listOf(CapCutAqua, CapCutMint)
            } else {
                listOf(colors.elevated, colors.card)
            }
            val commitBorder = if (selectedTarget == TargetResolution.RES_4K) {
                CapCutAqua
            } else {
                colors.border
            }
            val commitContentColor = if (selectedTarget == TargetResolution.RES_4K) {
                CapCutDarkInk
            } else {
                colors.textPrimary
            }
            val commitShape = RoundedCornerShape(14.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(commitShape)
                    .background(Brush.horizontalGradient(commitGradient))
                    .border(1.dp, commitBorder, commitShape)
                    .clickable { onStartEnhance(selectedTarget) }
                    .testTag("quick_preview_commit_enhance_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (selectedTarget == TargetResolution.RES_4K) {
                            Icons.Rounded.AutoAwesome
                        } else {
                            Icons.Rounded.HighQuality
                        },
                        contentDescription = "Start full video enhancement",
                        tint = if (selectedTarget == TargetResolution.RES_4K) CapCutDarkInk else colors.accentCyan,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = "Start Full ${selectedTarget.badge}",
                        style = MaterialTheme.typography.labelLarge,
                        color = commitContentColor,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun QuickPreviewSplitViewport(
    result: QuickPreviewFrameResult?,
    fallbackAspectRatio: Float,
    selectedTarget: TargetResolution,
    isRendering: Boolean,
    errorMessage: String?,
    splitFraction: Float,
    onSplitChange: (Float) -> Unit,
    zoomLevel: Float,
    onZoomChange: (Float) -> Unit,
    panOffset: Offset,
    onPanChange: (Offset) -> Unit,
    isHoldingOriginal: Boolean,
    onHoldOriginalChange: (Boolean) -> Unit,
    onRetry: () -> Unit
) {
    val colors = StudioTheme.colors
    val density = LocalDensity.current
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val latestSplitFraction by rememberUpdatedState(splitFraction)
    val latestPanOffset by rememberUpdatedState(panOffset)
    val frameAspect = if (result != null && result.previewHeight > 0) {
        (result.previewWidth.toFloat() / result.previewHeight.toFloat()).coerceIn(0.62f, 2.15f)
    } else {
        fallbackAspectRatio.coerceIn(0.62f, 2.15f)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = CapCutBlack,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 210.dp, max = 320.dp)
                .background(CapCutBlack),
            contentAlignment = Alignment.Center
        ) {
            if (errorMessage != null && result == null && !isRendering) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = colors.errorContainer.copy(alpha = 0.7f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = "Preview render error",
                            tint = colors.error,
                            modifier = Modifier.padding(10.dp).size(22.dp)
                        )
                    }
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD0D4DE)
                    )
                    OutlinedButton(
                        onClick = onRetry,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CapCutAqua.copy(alpha = 0.6f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Retry frame preview",
                            tint = CapCutAqua,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Retry Frame", color = Color.White)
                    }
                }
            } else {
                // Centered frame box sized to the edited video aspect ratio
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(frameAspect, matchHeightConstraintsFirst = frameAspect < 1f)
                        .clipToBounds()
                        .onSizeChanged { viewportSize = it }
                        .pointerInput(zoomLevel, viewportSize) {
                            if (zoomLevel <= 1.01f) {
                                detectHorizontalDragGestures { change, _ ->
                                    change.consume()
                                    if (viewportSize.width > 0) {
                                        onSplitChange(change.position.x / viewportSize.width.toFloat())
                                    }
                                }
                            } else {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val maxPanX = ((zoomLevel - 1f) * viewportSize.width / 2f).coerceAtLeast(0f)
                                    val maxPanY = ((zoomLevel - 1f) * viewportSize.height / 2f).coerceAtLeast(0f)
                                    val currentPan = latestPanOffset
                                    val nextX = (currentPan.x + dragAmount.x).coerceIn(-maxPanX, maxPanX)
                                    val nextY = (currentPan.y + dragAmount.y).coerceIn(-maxPanY, maxPanY)
                                    onPanChange(Offset(nextX, nextY))
                                }
                            }
                        }
                        .testTag("quick_preview_viewport")
                ) {
                    if (result != null) {
                        val beforeImage = remember(result) { result.originalBitmap.asImageBitmap() }
                        val afterImage = remember(result) { result.enhancedBitmap.asImageBitmap() }

                        // Base layer: Original (Before)
                        Image(
                            bitmap = beforeImage,
                            contentDescription = "Original video frame before enhancement",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoomLevel
                                    scaleY = zoomLevel
                                    translationX = panOffset.x
                                    translationY = panOffset.y
                                }
                        )

                        // Overlay layer: Enhanced (After) clipped to right of split curtain
                        if (!isHoldingOriginal) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .drawWithContent {
                                        clipRect(
                                            left = size.width * splitFraction,
                                            top = 0f,
                                            right = size.width,
                                            bottom = size.height
                                        ) {
                                            this@drawWithContent.drawContent()
                                        }
                                    }
                            ) {
                                Image(
                                    bitmap = afterImage,
                                    contentDescription = "Enhanced video frame after applying filters",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            scaleX = zoomLevel
                                            scaleY = zoomLevel
                                            translationX = panOffset.x
                                            translationY = panOffset.y
                                        }
                                )
                            }
                        }

                        // Glowing vertical split divider + draggable handle (always draggable even when zoomed)
                        if (!isHoldingOriginal && viewportSize.width > 0) {
                            val handleHalfPx = with(density) { 24.dp.toPx() }
                            val dividerX = (viewportSize.width * splitFraction).roundToInt()

                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(dividerX - handleHalfPx.roundToInt(), 0) }
                                    .width(48.dp)
                                    .fillMaxHeight()
                                    .pointerInput(viewportSize) {
                                        detectHorizontalDragGestures { change, dragAmount ->
                                            change.consume()
                                            if (viewportSize.width > 0) {
                                                val deltaFrac = dragAmount / viewportSize.width.toFloat()
                                                onSplitChange(latestSplitFraction + deltaFrac)
                                            }
                                        }
                                    }
                                    .testTag("quick_preview_split_handle"),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .fillMaxHeight()
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(CapCutAqua, CapCutMint, CapCutAqua)
                                            )
                                        )
                                )
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(CapCutBlack.copy(alpha = 0.9f))
                                        .border(1.5.dp, CapCutAqua, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CompareArrows,
                                        contentDescription = "Drag to compare before and after",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Top corner BEFORE / AFTER labels
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ViewportPillBadge(
                        text = if (isHoldingOriginal) "ORIGINAL (HOLDING)" else "BEFORE",
                        accent = Color.White
                    )
                    if (!isHoldingOriginal) {
                        ViewportPillBadge(
                            text = "AFTER • ${selectedTarget.badge}",
                            accent = if (selectedTarget == TargetResolution.RES_4K) CapCutAqua else CapCutMint
                        )
                    }
                }

                // Bottom corner Zoom pills (1x / 2x / 4x) + Hold for Original pill
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(CapCutBlack.copy(alpha = 0.82f))
                            .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                            .padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        listOf(1f to "1x", 2f to "2x", 4f to "4x").forEach { (scale, label) ->
                            val isSelected = kotlin.math.abs(zoomLevel - scale) < 0.05f
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .background(if (isSelected) CapCutAqua else Color.Transparent)
                                    .clickable { onZoomChange(scale) }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                    .testTag("quick_preview_zoom_$label")
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) CapCutDarkInk else Color.White.copy(alpha = 0.8f),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(
                                if (isHoldingOriginal) CapCutAqua
                                else CapCutBlack.copy(alpha = 0.82f)
                            )
                            .border(
                                1.dp,
                                if (isHoldingOriginal) CapCutAqua else Color.White.copy(alpha = 0.24f),
                                CircleShape
                            )
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onPress = {
                                        onHoldOriginalChange(true)
                                        tryAwaitRelease()
                                        onHoldOriginalChange(false)
                                    }
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("quick_preview_hold_original"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = "Hold to view original frame",
                            tint = if (isHoldingOriginal) CapCutDarkInk else Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Hold Original",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isHoldingOriginal) CapCutDarkInk else Color.White,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // Non-jarring rendering spinner overlay
                if (isRendering) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(CapCutBlack.copy(alpha = if (result == null) 0.85f else 0.48f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = CapCutBlack.copy(alpha = 0.92f),
                            border = BorderStroke(1.dp, CapCutAqua.copy(alpha = 0.6f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = CapCutAqua
                                )
                                Text(
                                    text = "Rendering ${selectedTarget.badge}...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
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
private fun ViewportPillBadge(
    text: String,
    accent: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CapCutBlack.copy(alpha = 0.82f))
            .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun FilterPreviewChip(
    label: String,
    accent: Color
) {
    val colors = StudioTheme.colors
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.42f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textPrimary,
            maxLines = 1
        )
    }
}
