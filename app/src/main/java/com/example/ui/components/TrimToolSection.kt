package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.view.TextureView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.model.TrimRange
import com.example.model.VideoMetadata
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutBlack
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private enum class TrimDragTarget {
    NONE,
    START_HANDLE,
    END_HANDLE,
    PLAYHEAD
}

/**
 * Interactive precision Trim tool featuring:
 * - Live ExoPlayer video viewport that loops strictly within the trimmed segment
 * - Multi-frame thumbnail filmstrip scrubber with tactile draggable Start/End handles
 * - 0.1s & 0.5s frame-step nudge controls and "Set at Playhead" quick-cut actions
 */
@Composable
fun TrimToolSection(
    source: VideoMetadata,
    trimRange: TrimRange,
    onUpdateTrimRange: (startMs: Long, endMs: Long) -> Unit,
    onResetTrim: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = StudioTheme.colors
    val totalDurationMs = source.durationMs.coerceAtLeast(1L)
    val effStartMs = trimRange.effectiveStartMs(totalDurationMs)
    val effEndMs = trimRange.effectiveEndMs(totalDurationMs)
    val clippedDurationMs = (effEndMs - effStartMs).coerceAtLeast(0L)
    val isTrimmed = trimRange.isTrimmed(totalDurationMs)
    val safeAspect = source.aspectRatio.coerceIn(0.6f, 2.2f)

    val player = remember(source.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(source.uri))
            repeatMode = Player.REPEAT_MODE_OFF
            playWhenReady = false
            prepare()
            if (effStartMs > 0L) {
                seekTo(effStartMs)
            }
        }
    }

    var isPlaying by remember(source.uri) { mutableStateOf(false) }
    var playheadMs by remember(source.uri) { mutableLongStateOf(effStartMs) }
    var filmstripFrames by remember(source.uri) { mutableStateOf<List<Bitmap>>(emptyList()) }

    val latestStartMs by rememberUpdatedState(effStartMs)
    val latestEndMs by rememberUpdatedState(effEndMs)

    // Decode 8 evenly spaced thumbnail frames for the filmstrip timeline
    LaunchedEffect(source.uri, totalDurationMs) {
        val frames = decodeFilmstripThumbnails(context, source.uri, totalDurationMs, count = 8)
        val old = filmstripFrames
        filmstripFrames = frames
        old.forEach { bmp -> if (!bmp.isRecycled) bmp.recycle() }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
            filmstripFrames.forEach { bmp -> if (!bmp.isRecycled) bmp.recycle() }
            filmstripFrames = emptyList()
        }
    }

    // Loop playback strictly inside [effStartMs, effEndMs] and update live playhead
    LaunchedEffect(player) {
        while (true) {
            val pos = player.currentPosition.coerceIn(0L, totalDurationMs)
            if (player.isPlaying) {
                if (pos >= latestEndMs - 30L || pos < latestStartMs - 150L) {
                    player.seekTo(latestStartMs)
                    playheadMs = latestStartMs
                } else {
                    playheadMs = pos
                }
            }
            delay(50L)
        }
    }

    val seekPreviewTo: (Long) -> Unit = { targetMs ->
        val clamped = targetMs.coerceIn(0L, totalDurationMs)
        player.pause()
        player.seekTo(clamped)
        playheadMs = clamped
    }

    val togglePlayTrimmed: () -> Unit = {
        if (player.isPlaying) {
            player.pause()
        } else {
            val startAt = if (playheadMs < effStartMs || playheadMs >= effEndMs - 80L) {
                effStartMs
            } else {
                playheadMs
            }
            player.seekTo(startAt)
            playheadMs = startAt
            player.play()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Trim Video Preview Viewport
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CapCutBlack,
            border = BorderStroke(1.dp, colors.border.copy(alpha = 0.85f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 175.dp, max = 230.dp)
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .aspectRatio(safeAspect, matchHeightConstraintsFirst = safeAspect < 1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = togglePlayTrimmed)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                player.setVideoTextureView(this)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Live playhead timecode pill (top-left)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CapCutBlack.copy(alpha = 0.85f))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = TrimRange.formatPreciseTimecode(playheadMs),
                        style = MonoMetricStyle,
                        color = Color.White
                    )
                }

                // Selected clip duration badge (top-right)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CapCutBlack.copy(alpha = 0.85f))
                        .border(
                            width = 1.dp,
                            color = if (isTrimmed) CapCutAqua.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Clip ${String.format(Locale.US, "%.2fs", clippedDurationMs / 1000f)}",
                        style = MonoMetricStyle,
                        color = if (isTrimmed) CapCutAqua else Color.White.copy(alpha = 0.78f)
                    )
                }

                // Play / Pause trimmed clip overlay button (bottom-left)
                IconButton(
                    onClick = togglePlayTrimmed,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(CapCutAqua, CapCutMint)))
                        .testTag("trim_preview_play_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause trimmed preview" else "Play trimmed preview",
                        tint = CapCutDarkInk,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // 2. Filmstrip Timeline Scrubber with Draggable Start/End Handles
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border.copy(alpha = 0.85f))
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCut,
                            contentDescription = "Trim timeline",
                            tint = colors.accentCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Drag handles to trim start & end",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary
                        )
                    }
                    if (isTrimmed) {
                        val cutMs = (totalDurationMs - clippedDurationMs).coerceAtLeast(0L)
                        Text(
                            text = "-${String.format(Locale.US, "%.1fs", cutMs / 1000f)}",
                            style = MonoMetricStyle,
                            color = colors.success
                        )
                    }
                }

                TrimFilmstripTimeline(
                    totalDurationMs = totalDurationMs,
                    startMs = effStartMs,
                    endMs = effEndMs,
                    playheadMs = playheadMs,
                    thumbnails = filmstripFrames,
                    onStartChanged = { newStart ->
                        onUpdateTrimRange(newStart, effEndMs)
                        seekPreviewTo(newStart)
                    },
                    onEndChanged = { newEnd ->
                        onUpdateTrimRange(effStartMs, newEnd)
                        seekPreviewTo(newEnd)
                    },
                    onPlayheadScrub = { newPos ->
                        seekPreviewTo(newPos)
                    }
                )

                // Timeline edge labels
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "00:00.00",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary.copy(alpha = 0.78f)
                    )
                    Text(
                        text = TrimRange.formatPreciseTimecode(totalDurationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary.copy(alpha = 0.78f)
                    )
                }
            }
        }

        // 3. Precision Micro-Nudge Cards for Start (In) & End (Out)
        TrimPointPrecisionCard(
            label = "Start Cut (In)",
            timecodeMs = effStartMs,
            accent = colors.accentCyan,
            testTagPrefix = "trim_start",
            onNudgeMs = { deltaMs ->
                val minDur = minOf(TrimRange.MIN_TRIM_DURATION_MS, totalDurationMs)
                val target = (effStartMs + deltaMs).coerceIn(0L, (effEndMs - minDur).coerceAtLeast(0L))
                onUpdateTrimRange(target, effEndMs)
                seekPreviewTo(target)
            },
            onSetToPlayhead = {
                val minDur = minOf(TrimRange.MIN_TRIM_DURATION_MS, totalDurationMs)
                val target = playheadMs.coerceIn(0L, (effEndMs - minDur).coerceAtLeast(0L))
                onUpdateTrimRange(target, effEndMs)
                seekPreviewTo(target)
            }
        )

        TrimPointPrecisionCard(
            label = "End Cut (Out)",
            timecodeMs = effEndMs,
            accent = colors.accentCyanMid,
            testTagPrefix = "trim_end",
            onNudgeMs = { deltaMs ->
                val minDur = minOf(TrimRange.MIN_TRIM_DURATION_MS, totalDurationMs)
                val target = (effEndMs + deltaMs).coerceIn(
                    (effStartMs + minDur).coerceAtMost(totalDurationMs),
                    totalDurationMs
                )
                onUpdateTrimRange(effStartMs, target)
                seekPreviewTo(target)
            },
            onSetToPlayhead = {
                val minDur = minOf(TrimRange.MIN_TRIM_DURATION_MS, totalDurationMs)
                val target = playheadMs.coerceIn(
                    (effStartMs + minDur).coerceAtMost(totalDurationMs),
                    totalDurationMs
                )
                onUpdateTrimRange(effStartMs, target)
                seekPreviewTo(target)
            }
        )

        // 4. Footer Reset Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (isTrimmed) {
                    "Output: ${TrimRange.formatPreciseTimecode(clippedDurationMs)} of ${TrimRange.formatPreciseTimecode(totalDurationMs)}"
                } else {
                    "Full video length selected"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
            TextButton(
                onClick = {
                    onResetTrim()
                    seekPreviewTo(0L)
                },
                enabled = isTrimmed,
                modifier = Modifier.testTag("edit_reset_trim_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reset trim",
                    tint = if (isTrimmed) colors.textPrimary else colors.textSecondary.copy(alpha = 0.5f),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Reset Trim",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isTrimmed) colors.textPrimary else colors.textSecondary.copy(alpha = 0.5f)
                )
            }
        }
    }
}

@Composable
private fun TrimFilmstripTimeline(
    totalDurationMs: Long,
    startMs: Long,
    endMs: Long,
    playheadMs: Long,
    thumbnails: List<Bitmap>,
    onStartChanged: (Long) -> Unit,
    onEndChanged: (Long) -> Unit,
    onPlayheadScrub: (Long) -> Unit
) {
    val density = LocalDensity.current
    val handleVisualWidth = 14.dp
    val handleVisualWidthPx = with(density) { handleVisualWidth.toPx() }
    val handleTouchSlopPx = with(density) { 28.dp.toPx() }

    val latestTotal by rememberUpdatedState(totalDurationMs.coerceAtLeast(1L))
    val latestStart by rememberUpdatedState(startMs)
    val latestEnd by rememberUpdatedState(endMs)
    val latestOnStart by rememberUpdatedState(onStartChanged)
    val latestOnEnd by rememberUpdatedState(onEndChanged)
    val latestOnPlayhead by rememberUpdatedState(onPlayheadScrub)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .testTag("trim_filmstrip_timeline")
    ) {
        val totalWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val trackLeftPx = handleVisualWidthPx
        val trackRightPx = (totalWidthPx - handleVisualWidthPx).coerceAtLeast(trackLeftPx + 1f)
        val trackSpanPx = (trackRightPx - trackLeftPx).coerceAtLeast(1f)

        val startFrac = (startMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
        val endFrac = (endMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
        val playFrac = (playheadMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)

        val startXPx = trackLeftPx + startFrac * trackSpanPx
        val endXPx = trackLeftPx + endFrac * trackSpanPx
        val playXPx = trackLeftPx + playFrac * trackSpanPx

        fun xToMs(xPx: Float): Long {
            val frac = ((xPx - trackLeftPx) / trackSpanPx).coerceIn(0f, 1f)
            return (frac * latestTotal).roundToLong()
        }

        // Background filmstrip track
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = handleVisualWidth, vertical = 4.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(CapCutBlack)
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
        ) {
            if (thumbnails.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxSize()) {
                    thumbnails.forEach { bmp ->
                        if (!bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }
            } else {
                // Subtle shimmering placeholder bars while frames decode
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    repeat(8) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.White.copy(alpha = 0.14f))
                        )
                    }
                }
            }
        }

        // Dimmed trimmed-out overlays + Glowing active selection frame + Playhead line
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(trackLeftPx, trackSpanPx) {
                    detectTapGestures { offset ->
                        val targetMs = xToMs(offset.x)
                        val clamped = targetMs.coerceIn(latestStart, latestEnd)
                        latestOnPlayhead(clamped)
                    }
                }
                .pointerInput(trackLeftPx, trackSpanPx) {
                    var activeTarget = TrimDragTarget.NONE
                    var dragStartPointerX = 0f
                    var dragInitialStartMs = 0L
                    var dragInitialEndMs = 0L

                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragStartPointerX = offset.x
                            dragInitialStartMs = latestStart
                            dragInitialEndMs = latestEnd

                            val curStartX = trackLeftPx + (latestStart.toFloat() / latestTotal.toFloat()) * trackSpanPx
                            val curEndX = trackLeftPx + (latestEnd.toFloat() / latestTotal.toFloat()) * trackSpanPx
                            val distStart = abs(offset.x - (curStartX - handleVisualWidthPx * 0.5f))
                            val distEnd = abs(offset.x - (curEndX + handleVisualWidthPx * 0.5f))

                            activeTarget = when {
                                distStart <= handleTouchSlopPx && distStart <= distEnd -> TrimDragTarget.START_HANDLE
                                distEnd <= handleTouchSlopPx -> TrimDragTarget.END_HANDLE
                                else -> TrimDragTarget.PLAYHEAD
                            }
                            if (activeTarget == TrimDragTarget.PLAYHEAD) {
                                latestOnPlayhead(xToMs(offset.x).coerceIn(latestStart, latestEnd))
                            }
                        },
                        onDragEnd = { activeTarget = TrimDragTarget.NONE },
                        onDragCancel = { activeTarget = TrimDragTarget.NONE },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val deltaPx = change.position.x - dragStartPointerX
                            val deltaMs = ((deltaPx / trackSpanPx) * latestTotal).roundToLong()
                            val minDur = minOf(TrimRange.MIN_TRIM_DURATION_MS, latestTotal)

                            when (activeTarget) {
                                TrimDragTarget.START_HANDLE -> {
                                    val maxAllowedStart = (latestEnd - minDur).coerceAtLeast(0L)
                                    val nextStart = (dragInitialStartMs + deltaMs).coerceIn(0L, maxAllowedStart)
                                    latestOnStart(nextStart)
                                }
                                TrimDragTarget.END_HANDLE -> {
                                    val minAllowedEnd = (latestStart + minDur).coerceAtMost(latestTotal)
                                    val nextEnd = (dragInitialEndMs + deltaMs).coerceIn(minAllowedEnd, latestTotal)
                                    latestOnEnd(nextEnd)
                                }
                                TrimDragTarget.PLAYHEAD -> {
                                    val nextPos = xToMs(change.position.x).coerceIn(latestStart, latestEnd)
                                    latestOnPlayhead(nextPos)
                                }
                                TrimDragTarget.NONE -> Unit
                            }
                        }
                    )
                }
        ) {
            val topY = 4.dp.toPx()
            val bottomY = size.height - 4.dp.toPx()
            val stripH = (bottomY - topY).coerceAtLeast(1f)
            val scrimColor = CapCutBlack.copy(alpha = 0.74f)

            // Dim left cut region
            if (startXPx > trackLeftPx) {
                drawRect(
                    color = scrimColor,
                    topLeft = Offset(trackLeftPx, topY),
                    size = Size((startXPx - trackLeftPx).coerceAtLeast(0f), stripH)
                )
            }
            // Dim right cut region
            if (endXPx < trackRightPx) {
                drawRect(
                    color = scrimColor,
                    topLeft = Offset(endXPx, topY),
                    size = Size((trackRightPx - endXPx).coerceAtLeast(0f), stripH)
                )
            }

            // Active top and bottom glowing rails
            val railStroke = 2.5.dp.toPx()
            val railBrush = Brush.horizontalGradient(
                colors = listOf(CapCutAqua, CapCutMint),
                startX = startXPx,
                endX = endXPx.coerceAtLeast(startXPx + 1f)
            )
            drawLine(
                brush = railBrush,
                start = Offset(startXPx, topY + railStroke / 2f),
                end = Offset(endXPx, topY + railStroke / 2f),
                strokeWidth = railStroke
            )
            drawLine(
                brush = railBrush,
                start = Offset(startXPx, bottomY - railStroke / 2f),
                end = Offset(endXPx, bottomY - railStroke / 2f),
                strokeWidth = railStroke
            )

            // Live playhead needle
            drawLine(
                color = Color.White,
                start = Offset(playXPx, 1.dp.toPx()),
                end = Offset(playXPx, size.height - 1.dp.toPx()),
                strokeWidth = 2.dp.toPx()
            )
            drawCircle(
                color = Color.White,
                radius = 3.5.dp.toPx(),
                center = Offset(playXPx, 4.dp.toPx())
            )
        }

        // Tactile Left (Start) Handle pill
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = (startXPx - handleVisualWidthPx).roundToInt(),
                        y = with(density) { 2.dp.roundToPx() }
                    )
                }
                .width(handleVisualWidth)
                .height(60.dp)
                .clip(RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 3.dp, bottomEnd = 3.dp))
                .background(CapCutAqua)
                .testTag("trim_start_handle"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(22.dp)
                    .clip(CircleShape)
                    .background(CapCutDarkInk)
            )
        }

        // Tactile Right (End) Handle pill
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = endXPx.roundToInt(),
                        y = with(density) { 2.dp.roundToPx() }
                    )
                }
                .width(handleVisualWidth)
                .height(60.dp)
                .clip(RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 8.dp, bottomEnd = 8.dp))
                .background(CapCutMint)
                .testTag("trim_end_handle"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(22.dp)
                    .clip(CircleShape)
                    .background(CapCutDarkInk)
            )
        }
    }
}

@Composable
private fun TrimPointPrecisionCard(
    label: String,
    timecodeMs: Long,
    accent: Color,
    testTagPrefix: String,
    onNudgeMs: (Long) -> Unit,
    onSetToPlayhead: () -> Unit
) {
    val colors = StudioTheme.colors
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border.copy(alpha = 0.8f))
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = TrimRange.formatPreciseTimecode(timecodeMs),
                        style = MonoMetricStyle,
                        color = accent,
                        fontWeight = FontWeight.Bold
                    )
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.14f))
                            .border(1.dp, accent.copy(alpha = 0.55f), CircleShape)
                            .clickable(onClick = onSetToPlayhead)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("${testTagPrefix}_set_playhead_button")
                    ) {
                        Text(
                            text = "Set Here",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // 0.1s & 0.5s precision steppers
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val steps = listOf(
                    -500L to "-0.5s",
                    -100L to "-0.1s",
                    100L to "+0.1s",
                    500L to "+0.5s"
                )
                steps.forEach { (delta, text) ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.panel)
                            .border(1.dp, colors.border.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                            .clickable { onNudgeMs(delta) }
                            .padding(vertical = 9.dp)
                            .testTag("${testTagPrefix}_step_${delta}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = text,
                            style = MonoMetricStyle,
                            color = colors.textPrimary
                        )
                    }
                }
            }
        }
    }
}

private suspend fun decodeFilmstripThumbnails(
    context: Context,
    uri: Uri,
    durationMs: Long,
    count: Int
): List<Bitmap> = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    val frames = mutableListOf<Bitmap>()
    try {
        retriever.setDataSource(context, uri)
        val safeDuration = durationMs.coerceAtLeast(1000L)
        for (i in 0 until count) {
            val fraction = (i + 0.5f) / count.toFloat()
            val timeUs = (safeDuration * fraction * 1000f).roundToLong().coerceAtLeast(0L)
            val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    160,
                    120
                )
            } else {
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            if (bmp != null) {
                frames.add(bmp)
            }
        }
    } catch (_: Throwable) {
        // Gracefully fall back to whatever frames succeeded
    } finally {
        runCatching { retriever.release() }
    }
    frames
}
