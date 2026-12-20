package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.ExtractedFrameInfo
import com.example.engine.VideoFrameExporter
import com.example.model.EnhancedVideoResult
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutBlack
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.delay

/**
 * Interactive lossless PNG frame extractor sheet for enhanced 2K/4K videos.
 * Lets users scrub or step precisely (-1s / -0.1s / +0.1s / +1s) and save full-resolution PNG stills
 * directly to the device's Photo Gallery.
 */
@Composable
fun FrameExtractorSheetContent(
    result: EnhancedVideoResult,
    aspectRatio: Float,
    initialTimestampMs: Long,
    isSavingFrame: Boolean,
    lastSavedFrame: ExtractedFrameInfo?,
    savedFrameCount: Int,
    onSaveFramePng: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    val maxDurationMs = result.durationMs.coerceAtLeast(100L)
    var selectedTimeMs by remember(result.outputFile.absolutePath, initialTimestampMs) {
        mutableLongStateOf(initialTimestampMs.coerceIn(0L, maxDurationMs))
    }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isDecodingPreview by remember { mutableStateOf(true) }
    var previewError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(result.outputFile.absolutePath, selectedTimeMs) {
        isDecodingPreview = true
        previewError = null
        // Debounce rapid slider scrubs slightly for smooth decoding
        delay(90L)
        val decoded = VideoFrameExporter.extractPreviewFrame(result.outputFile, selectedTimeMs)
        decoded.onSuccess { bmp ->
            val previous = previewBitmap
            previewBitmap = bmp
            if (previous != null && previous !== bmp && !previous.isRecycled) {
                previous.recycle()
            }
            isDecodingPreview = false
        }.onFailure { err ->
            previewError = err.localizedMessage ?: "Could not preview this frame."
            isDecodingPreview = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.let { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
            previewBitmap = null
        }
    }

    val safeAspect = aspectRatio.coerceIn(0.6f, 2.2f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Sheet Header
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
                    imageVector = Icons.Rounded.PhotoCamera,
                    contentDescription = "Extract PNG frame",
                    tint = colors.accentCyanMid,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Extract Lossless PNG Frame",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "Full ${result.resolutionText} (${result.targetResolution.badge}) • Lossless PNG",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accentCyan
                    )
                }
            }

            if (savedFrameCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.successContainer)
                        .border(1.dp, colors.success.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "$savedFrameCount Saved",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.success
                    )
                }
            }
        }

        // Frame Preview Viewport
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CapCutBlack,
            border = BorderStroke(1.dp, colors.border)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 260.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = previewBitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Preview of extracted video frame",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(safeAspect, matchHeightConstraintsFirst = safeAspect < 1f)
                    )
                } else if (previewError != null) {
                    Text(
                        text = previewError ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFF6B81),
                        modifier = Modifier.padding(16.dp)
                    )
                }

                if (isDecodingPreview) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CapCutBlack.copy(alpha = 0.78f))
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = CapCutAqua,
                            strokeWidth = 2.dp
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CapCutBlack.copy(alpha = 0.82f))
                        .border(1.dp, CapCutAqua.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = VideoFrameExporter.formatPreciseTimestamp(selectedTimeMs),
                        style = MonoMetricStyle,
                        color = Color.White
                    )
                }
            }
        }

        // Timeline Scrubber & Precision Frame Step Controls
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "FRAME TIMESTAMP",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    Text(
                        text = "${VideoFrameExporter.formatPreciseTimestamp(selectedTimeMs)} / ${VideoFrameExporter.formatPreciseTimestamp(maxDurationMs)}",
                        style = MonoMetricStyle,
                        color = colors.accentCyan
                    )
                }

                Slider(
                    value = (selectedTimeMs.toFloat() / maxDurationMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { frac ->
                        selectedTimeMs = (frac * maxDurationMs).toLong().coerceIn(0L, maxDurationMs)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("frame_extractor_timeline_slider"),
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
                    FrameStepButton("-1.0s", Modifier.weight(1f)) {
                        selectedTimeMs = (selectedTimeMs - 1000L).coerceIn(0L, maxDurationMs)
                    }
                    FrameStepButton("-0.1s", Modifier.weight(1f)) {
                        selectedTimeMs = (selectedTimeMs - 100L).coerceIn(0L, maxDurationMs)
                    }
                    FrameStepButton("+0.1s", Modifier.weight(1f)) {
                        selectedTimeMs = (selectedTimeMs + 100L).coerceIn(0L, maxDurationMs)
                    }
                    FrameStepButton("+1.0s", Modifier.weight(1f)) {
                        selectedTimeMs = (selectedTimeMs + 1000L).coerceIn(0L, maxDurationMs)
                    }
                }
            }
        }

        // Last Saved PNG Confirmation Strip
        if (lastSavedFrame != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.successContainer,
                border = BorderStroke(1.dp, colors.success.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "PNG saved",
                        tint = colors.success,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Saved ${lastSavedFrame.width} × ${lastSavedFrame.height} PNG at ${VideoFrameExporter.formatPreciseTimestamp(lastSavedFrame.timestampMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textPrimary
                        )
                        Text(
                            text = lastSavedFrame.savedLocation,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.success
                        )
                    }
                }
            }
        }

        // Primary Action: Save Full-Resolution PNG to Photo Gallery
        val ctaShape = RoundedCornerShape(14.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ctaShape)
                .background(Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint)))
                .clickable(enabled = !isSavingFrame) { onSaveFramePng(selectedTimeMs) }
                .padding(vertical = 16.dp, horizontal = 20.dp)
                .testTag("save_frame_png_button"),
            contentAlignment = Alignment.Center
        ) {
            if (isSavingFrame) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = CapCutDarkInk,
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = "Extracting Full-Res PNG...",
                        style = MaterialTheme.typography.labelLarge,
                        color = CapCutDarkInk,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = "Save full-resolution PNG to Photo Gallery",
                        tint = CapCutDarkInk,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "SAVE FULL-RES PNG TO GALLERY",
                        style = MaterialTheme.typography.labelLarge,
                        color = CapCutDarkInk,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun FrameStepButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = StudioTheme.colors
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(colors.panel)
            .border(1.dp, colors.border, shape)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MonoMetricStyle,
            color = colors.textPrimary,
            fontWeight = FontWeight.SemiBold
        )
    }
}
