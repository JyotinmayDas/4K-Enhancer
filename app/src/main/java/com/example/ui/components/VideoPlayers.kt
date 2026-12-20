package com.example.ui.components

import android.graphics.Rect
import android.net.Uri
import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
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
import com.example.engine.VideoMetadataExtractor
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutBlack
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutElevated
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Clean ExoPlayer preview card backed by TextureView for original or enhanced video playback.
 */
@Composable
fun SingleVideoPreviewCard(
    videoUri: Uri,
    aspectRatio: Float,
    badgeLabel: String,
    badgeColor: Color,
    modifier: Modifier = Modifier,
    onPositionChanged: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val colors = StudioTheme.colors
    val safeAspect = aspectRatio.coerceIn(0.56f, 2.35f)

    val player = remember(videoUri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(videoUri))
            repeatMode = Player.REPEAT_MODE_ALL
            playWhenReady = false
            prepare()
        }
    }

    var isPlaying by remember(videoUri) { mutableStateOf(false) }
    var isMuted by remember(videoUri) { mutableStateOf(false) }
    var currentPosMs by remember(videoUri) { mutableLongStateOf(0L) }
    var durationMs by remember(videoUri) { mutableLongStateOf(0L) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (player.duration > 0L) {
                    durationMs = player.duration
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player) {
        while (true) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            currentPosMs = pos
            onPositionChanged(pos)
            if (player.duration > 0L) {
                durationMs = player.duration
            }
            delay(200L)
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.card,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.border)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 200.dp, max = 330.dp)
                    .background(CapCutBlack),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(safeAspect, matchHeightConstraintsFirst = safeAspect < 1f)
                        .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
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

                // Top-left live stream badge
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(CapCutBlack.copy(alpha = 0.82f))
                        .border(1.dp, badgeColor.copy(alpha = 0.65f), RoundedCornerShape(7.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Center CapCut frosted play overlay when paused
                if (!isPlaying) {
                    IconButton(
                        onClick = { player.play() },
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(CapCutBlack.copy(alpha = 0.72f))
                            .border(1.5.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                            .testTag("preview_play_overlay_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play video preview",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }

            // Sleek playback controls bar
            PlaybackControlBar(
                isPlaying = isPlaying,
                isMuted = isMuted,
                currentPosMs = currentPosMs,
                durationMs = durationMs,
                onTogglePlay = {
                    if (player.isPlaying) player.pause() else player.play()
                },
                onToggleMute = {
                    isMuted = !isMuted
                    player.volume = if (isMuted) 0f else 1f
                },
                onSeek = { targetMs ->
                    player.seekTo(targetMs)
                    currentPosMs = targetMs
                    onPositionChanged(targetMs)
                }
            )
        }
    }
}

/**
 * Interactive Before & After split-screen video comparison player.
 * Uses dual lockstep TextureViews with live View.clipBounds invalidation, supporting both
 * direct viewport dragging/tapping and a dedicated precision split-screen slider deck.
 */
@Composable
fun BeforeAfterComparisonCard(
    originalUri: Uri,
    enhancedUri: Uri,
    aspectRatio: Float,
    enhancedBadge: String,
    modifier: Modifier = Modifier,
    originalTrimStartMs: Long = 0L,
    originalTrimEndMs: Long? = null,
    originalPlaybackSpeed: Float = 1.0f,
    originalResolutionText: String? = null,
    enhancedResolutionText: String? = null,
    onPositionChanged: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val colors = StudioTheme.colors
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val safeAspect = aspectRatio.coerceIn(0.56f, 2.35f)
    val safeOriginalSpeed = originalPlaybackSpeed.coerceIn(0.25f, 4.0f)

    val originalPlayer = remember(originalUri, enhancedUri, originalTrimStartMs, originalTrimEndMs, safeOriginalSpeed) {
        ExoPlayer.Builder(context).build().apply {
            val originalItem = if (originalTrimStartMs > 0L || originalTrimEndMs != null) {
                val clipBuilder = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(originalTrimStartMs.coerceAtLeast(0L))
                if (originalTrimEndMs != null) {
                    clipBuilder.setEndPositionMs(originalTrimEndMs)
                }
                MediaItem.Builder()
                    .setUri(originalUri)
                    .setClippingConfiguration(clipBuilder.build())
                    .build()
            } else {
                MediaItem.fromUri(originalUri)
            }
            setMediaItem(originalItem)
            setPlaybackSpeed(safeOriginalSpeed)
            repeatMode = Player.REPEAT_MODE_ALL
            volume = 0f
            playWhenReady = false
            prepare()
        }
    }

    val enhancedPlayer = remember(originalUri, enhancedUri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(enhancedUri))
            repeatMode = Player.REPEAT_MODE_ALL
            volume = 1f
            playWhenReady = false
            prepare()
        }
    }

    var splitFraction by remember(originalUri, enhancedUri) {
        mutableFloatStateOf(SplitComparisonMath.DEFAULT_SPLIT_FRACTION)
    }
    var splitOrientation by remember { mutableStateOf(SplitOrientation.VERTICAL) }
    var snapJob by remember { mutableStateOf<Job?>(null) }
    var peekOriginal by remember { mutableStateOf(false) }
    var viewportWidthPx by remember { mutableFloatStateOf(1f) }
    var viewportHeightPx by remember { mutableFloatStateOf(1f) }
    var isPlaying by remember(originalUri, enhancedUri) { mutableStateOf(false) }
    var isMuted by remember(originalUri, enhancedUri) { mutableStateOf(false) }
    var currentPosMs by remember(originalUri, enhancedUri) { mutableLongStateOf(0L) }
    var durationMs by remember(originalUri, enhancedUri) { mutableLongStateOf(0L) }

    val latestSplitFraction by rememberUpdatedState(splitFraction)
    val latestOrientation by rememberUpdatedState(splitOrientation)
    val latestPeekOriginal by rememberUpdatedState(peekOriginal)
    val latestViewportWidthPx by rememberUpdatedState(viewportWidthPx)
    val latestViewportHeightPx by rememberUpdatedState(viewportHeightPx)

    fun setSplitImmediate(target: Float) {
        snapJob?.cancel()
        splitFraction = SplitComparisonMath.clampFraction(target)
    }

    fun snapSplitAnimated(target: Float) {
        snapJob?.cancel()
        val start = splitFraction
        val clampedTarget = SplitComparisonMath.clampFraction(target)
        snapJob = coroutineScope.launch {
            Animatable(start).animateTo(
                targetValue = clampedTarget,
                animationSpec = tween(durationMillis = 180)
            ) {
                splitFraction = value
            }
        }
    }

    fun togglePlayback() {
        if (enhancedPlayer.isPlaying) {
            enhancedPlayer.pause()
            originalPlayer.pause()
        } else {
            val mappedOriginalPos = SplitComparisonMath.mapEnhancedToOriginalPositionMs(
                enhancedPosMs = enhancedPlayer.currentPosition,
                originalPlaybackSpeed = safeOriginalSpeed
            )
            originalPlayer.seekTo(mappedOriginalPos)
            originalPlayer.play()
            enhancedPlayer.play()
        }
    }

    DisposableEffect(originalPlayer, enhancedPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing && originalPlayer.isPlaying) {
                    originalPlayer.pause()
                    val mapped = SplitComparisonMath.mapEnhancedToOriginalPositionMs(
                        enhancedPosMs = enhancedPlayer.currentPosition,
                        originalPlaybackSpeed = safeOriginalSpeed
                    )
                    originalPlayer.seekTo(mapped)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (enhancedPlayer.duration > 0L) {
                    durationMs = enhancedPlayer.duration
                }
            }
        }
        enhancedPlayer.addListener(listener)
        onDispose {
            enhancedPlayer.removeListener(listener)
            originalPlayer.release()
            enhancedPlayer.release()
        }
    }

    LaunchedEffect(originalPlayer, enhancedPlayer, safeOriginalSpeed) {
        while (true) {
            val pos = enhancedPlayer.currentPosition.coerceAtLeast(0L)
            currentPosMs = pos
            onPositionChanged(pos)
            if (enhancedPlayer.duration > 0L) {
                durationMs = enhancedPlayer.duration
            }
            val bothReady =
                originalPlayer.playbackState == Player.STATE_READY &&
                    enhancedPlayer.playbackState == Player.STATE_READY
            if (bothReady) {
                val expectedOriginalPos = SplitComparisonMath.mapEnhancedToOriginalPositionMs(
                    enhancedPosMs = pos,
                    originalPlaybackSpeed = safeOriginalSpeed
                )
                val drift = kotlin.math.abs(originalPlayer.currentPosition - expectedOriginalPos)
                val driftThreshold = if (enhancedPlayer.isPlaying) 110L else 40L
                if (drift > driftThreshold) {
                    originalPlayer.seekTo(expectedOriginalPos)
                }
            }
            delay(85L)
        }
    }

    fun applyClip(
        tv: TextureView,
        fraction: Float,
        orientation: SplitOrientation,
        holdOriginal: Boolean
    ) {
        val w = tv.width
        val h = tv.height
        if (w > 0 && h > 0) {
            val clip = SplitComparisonMath.computeEnhancedClipRect(
                widthPx = w,
                heightPx = h,
                splitFraction = fraction,
                orientation = orientation,
                holdOriginal = holdOriginal
            )
            tv.clipBounds = Rect(clip.left, clip.top, clip.right, clip.bottom)
            tv.invalidate()
        }
    }

    val beforePct = SplitComparisonMath.beforePercent(splitFraction)
    val afterPct = SplitComparisonMath.afterPercent(splitFraction)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.card,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.border)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 215.dp, max = 355.dp)
                    .background(CapCutBlack),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(safeAspect, matchHeightConstraintsFirst = safeAspect < 1f)
                        .clipToBounds()
                        .onSizeChanged { size ->
                            viewportWidthPx = size.width.toFloat().coerceAtLeast(1f)
                            viewportHeightPx = size.height.toFloat().coerceAtLeast(1f)
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val next = when (latestOrientation) {
                                    SplitOrientation.VERTICAL -> SplitComparisonMath.applyDragDelta(
                                        currentFraction = latestSplitFraction,
                                        dragDeltaPx = dragAmount.x,
                                        spanPx = latestViewportWidthPx
                                    )
                                    SplitOrientation.HORIZONTAL -> SplitComparisonMath.applyDragDelta(
                                        currentFraction = latestSplitFraction,
                                        dragDeltaPx = dragAmount.y,
                                        spanPx = latestViewportHeightPx
                                    )
                                }
                                setSplitImmediate(next)
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    snapSplitAnimated(SplitComparisonMath.DEFAULT_SPLIT_FRACTION)
                                },
                                onTap = { offset ->
                                    val next = when (latestOrientation) {
                                        SplitOrientation.VERTICAL -> SplitComparisonMath.pointerPositionToFraction(
                                            pointerPx = offset.x,
                                            spanPx = latestViewportWidthPx
                                        )
                                        SplitOrientation.HORIZONTAL -> SplitComparisonMath.pointerPositionToFraction(
                                            pointerPx = offset.y,
                                            spanPx = latestViewportHeightPx
                                        )
                                    }
                                    snapSplitAnimated(next)
                                }
                            )
                        }
                        .testTag("before_after_split_viewport")
                ) {
                    // Bottom layer: Original video
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                originalPlayer.setVideoTextureView(this)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Top layer: Enhanced video clipped dynamically at splitFraction
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                isOpaque = false
                                enhancedPlayer.setVideoTextureView(this)
                                addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                                    applyClip(
                                        tv = v as TextureView,
                                        fraction = latestSplitFraction,
                                        orientation = latestOrientation,
                                        holdOriginal = latestPeekOriginal
                                    )
                                }
                            }
                        },
                        update = { tv ->
                            applyClip(
                                tv = tv,
                                fraction = splitFraction,
                                orientation = splitOrientation,
                                holdOriginal = peekOriginal
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Glowing Vertical or Horizontal Split Beam + Draggable Circular Handle
                    if (!peekOriginal) {
                        when (splitOrientation) {
                            SplitOrientation.VERTICAL -> {
                                val dividerXPx = (viewportWidthPx * splitFraction).roundToInt()
                                val glowOffsetPx = dividerXPx - with(density) { 3.dp.roundToPx() }
                                val beamOffsetPx = dividerXPx - with(density) { 1.dp.roundToPx() }
                                val handleOffsetPx = dividerXPx - with(density) { 24.dp.roundToPx() }

                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(glowOffsetPx, 0) }
                                        .width(6.dp)
                                        .fillMaxHeight()
                                        .background(CapCutAqua.copy(alpha = 0.24f))
                                )
                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(beamOffsetPx, 0) }
                                        .width(2.dp)
                                        .fillMaxHeight()
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(CapCutAqua, Color.White, CapCutMint)
                                            )
                                        )
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .offset { IntOffset(handleOffsetPx, 0) }
                                        .size(48.dp)
                                        .testTag("before_after_split_handle"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(CapCutBlack.copy(alpha = 0.9f))
                                            .border(2.dp, CapCutAqua, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CompareArrows,
                                            contentDescription = "Drag vertical split slider to compare original and enhanced video",
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }

                            SplitOrientation.HORIZONTAL -> {
                                val dividerYPx = (viewportHeightPx * splitFraction).roundToInt()
                                val glowOffsetPx = dividerYPx - with(density) { 3.dp.roundToPx() }
                                val beamOffsetPx = dividerYPx - with(density) { 1.dp.roundToPx() }
                                val handleOffsetPx = dividerYPx - with(density) { 24.dp.roundToPx() }

                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(0, glowOffsetPx) }
                                        .height(6.dp)
                                        .fillMaxWidth()
                                        .background(CapCutAqua.copy(alpha = 0.24f))
                                )
                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(0, beamOffsetPx) }
                                        .height(2.dp)
                                        .fillMaxWidth()
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(CapCutAqua, Color.White, CapCutMint)
                                            )
                                        )
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .offset { IntOffset(0, handleOffsetPx) }
                                        .size(48.dp)
                                        .testTag("before_after_split_handle"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(CapCutBlack.copy(alpha = 0.9f))
                                            .border(2.dp, CapCutAqua, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CompareArrows,
                                            contentDescription = "Drag horizontal split slider to compare original and enhanced video",
                                            tint = Color.White,
                                            modifier = Modifier
                                                .size(20.dp)
                                                .rotate(90f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Floating ORIGINAL & ENHANCED corner badges
                val beforeBadgeLabel = if (!originalResolutionText.isNullOrBlank()) {
                    "BEFORE • $originalResolutionText"
                } else {
                    "BEFORE • ORIGINAL"
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(CapCutBlack.copy(alpha = 0.82f))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(7.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = beforeBadgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.88f)
                    )
                }

                val afterBadgeLabel = when {
                    peekOriginal -> "PEEKING ORIGINAL"
                    !enhancedResolutionText.isNullOrBlank() -> "AFTER • $enhancedResolutionText"
                    else -> "AFTER • $enhancedBadge"
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(CapCutBlack.copy(alpha = 0.84f))
                        .border(1.dp, CapCutAqua.copy(alpha = 0.8f), RoundedCornerShape(7.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = afterBadgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = CapCutAqua,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Bottom-start quick Play/Pause pill (never overlaps center split handle)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(9.dp))
                        .background(CapCutBlack.copy(alpha = 0.84f))
                        .border(
                            1.dp,
                            if (isPlaying) CapCutAqua.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.32f),
                            RoundedCornerShape(9.dp)
                        )
                        .clickable(onClick = ::togglePlayback)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("split_play_overlay_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause split comparison" else "Play split comparison",
                            tint = if (isPlaying) CapCutAqua else Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (isPlaying) "Pause" else "Play",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // Bottom-end Hold for Original pill
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (peekOriginal) CapCutAqua
                            else CapCutBlack.copy(alpha = 0.84f)
                        )
                        .border(
                            1.dp,
                            if (peekOriginal) CapCutAqua else Color.White.copy(alpha = 0.32f),
                            RoundedCornerShape(9.dp)
                        )
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    peekOriginal = true
                                    tryAwaitRelease()
                                    peekOriginal = false
                                }
                            )
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("hold_peek_original_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = "Hold to view original video",
                            tint = if (peekOriginal) CapCutDarkInk else Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Hold Original",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (peekOriginal) CapCutDarkInk else Color.White,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Dedicated Real-Time Interactive Split-Screen Slider Deck
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.card)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (splitOrientation == SplitOrientation.VERTICAL) {
                            "BEFORE $beforePct%"
                        } else {
                            "TOP $beforePct%"
                        },
                        style = MonoMetricStyle,
                        color = colors.textSecondary,
                        fontWeight = FontWeight.SemiBold
                    )

                    Text(
                        text = "${splitOrientation.label} Split • Double-tap video to center",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )

                    Text(
                        text = if (splitOrientation == SplitOrientation.VERTICAL) {
                            "AFTER $afterPct%"
                        } else {
                            "BOTTOM $afterPct%"
                        },
                        style = MonoMetricStyle,
                        color = colors.accentCyan,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Dual-tone real-time split slider (Before vs After tracks with midpoint notch)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(CircleShape)
                    ) {
                        val w = size.width
                        val h = size.height
                        val splitX = (w * splitFraction).coerceIn(0f, w)
                        // Left / Before portion
                        drawRect(
                            color = colors.textSecondary.copy(alpha = 0.28f),
                            topLeft = Offset.Zero,
                            size = Size(splitX, h)
                        )
                        // Right / After enhanced portion
                        drawRect(
                            brush = Brush.horizontalGradient(
                                listOf(CapCutAqua.copy(alpha = 0.85f), CapCutMint.copy(alpha = 0.9f))
                            ),
                            topLeft = Offset(splitX, 0f),
                            size = Size((w - splitX).coerceAtLeast(0f), h)
                        )
                        // Center 50% marker tick
                        drawLine(
                            color = Color.White.copy(alpha = 0.65f),
                            start = Offset(w * 0.5f, 0f),
                            end = Offset(w * 0.5f, h),
                            strokeWidth = 1.5.dp.toPx()
                        )
                    }

                    Slider(
                        value = splitFraction,
                        onValueChange = { next -> setSplitImmediate(next) },
                        valueRange = SplitComparisonMath.MIN_SPLIT_FRACTION..SplitComparisonMath.MAX_SPLIT_FRACTION,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("before_after_split_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = CapCutAqua,
                            activeTrackColor = Color.Transparent,
                            inactiveTrackColor = Color.Transparent
                        )
                    )
                }

                // Quick snap chips + Vertical/Horizontal split orientation toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SplitSnapChip(
                        label = "Before",
                        selected = beforePct >= 95,
                        tag = "split_snap_before_button",
                        onClick = { snapSplitAnimated(1f) },
                        modifier = Modifier.weight(1f)
                    )
                    SplitSnapChip(
                        label = "50 / 50",
                        selected = kotlin.math.abs(splitFraction - 0.5f) < 0.03f,
                        tag = "split_reset_50_button",
                        onClick = { snapSplitAnimated(0.5f) },
                        modifier = Modifier.weight(1f)
                    )
                    SplitSnapChip(
                        label = "After",
                        selected = afterPct >= 95,
                        tag = "split_snap_after_button",
                        onClick = { snapSplitAnimated(0f) },
                        modifier = Modifier.weight(1f)
                    )

                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.elevated)
                            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                            .clickable { splitOrientation = splitOrientation.toggled() }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("split_orientation_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (splitOrientation == SplitOrientation.VERTICAL) {
                                Icons.Rounded.SwapHoriz
                            } else {
                                Icons.Rounded.SwapVert
                            },
                            contentDescription = "Switch split orientation between vertical and horizontal",
                            tint = colors.accentCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (splitOrientation == SplitOrientation.VERTICAL) "V-Split" else "H-Split",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.45f))

            PlaybackControlBar(
                isPlaying = isPlaying,
                isMuted = isMuted,
                currentPosMs = currentPosMs,
                durationMs = durationMs,
                onTogglePlay = ::togglePlayback,
                onToggleMute = {
                    isMuted = !isMuted
                    enhancedPlayer.volume = if (isMuted) 0f else 1f
                },
                onSeek = { targetMs ->
                    val mappedOriginalPos = SplitComparisonMath.mapEnhancedToOriginalPositionMs(
                        enhancedPosMs = targetMs,
                        originalPlaybackSpeed = safeOriginalSpeed
                    )
                    originalPlayer.seekTo(mappedOriginalPos)
                    enhancedPlayer.seekTo(targetMs)
                    currentPosMs = targetMs
                    onPositionChanged(targetMs)
                }
            )
        }
    }
}

@Composable
private fun SplitSnapChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) CapCutAqua.copy(alpha = 0.16f) else colors.elevated)
            .border(
                1.dp,
                if (selected) CapCutAqua else colors.border,
                RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) colors.accentCyan else colors.textSecondary,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun PlaybackControlBar(
    isPlaying: Boolean,
    isMuted: Boolean,
    currentPosMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onToggleMute: () -> Unit,
    onSeek: (Long) -> Unit
) {
    val colors = StudioTheme.colors
    val progress = if (durationMs > 0L) (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.card)
            .padding(top = 4.dp, bottom = 8.dp)
    ) {
        // Minimal CapCut Transport Row: Play/Pause | Timecode | Mute
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.testTag("video_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause video" else "Play video",
                        tint = colors.textPrimary
                    )
                }

                Text(
                    text = "${VideoMetadataExtractor.formatDuration(currentPosMs)} / ${VideoMetadataExtractor.formatDuration(durationMs)}",
                    style = MonoMetricStyle,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Medium
                )
            }

            IconButton(
                onClick = onToggleMute,
                modifier = Modifier.testTag("video_mute_button")
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = if (isMuted) "Unmute video" else "Mute video",
                    tint = if (isMuted) colors.textSecondary else colors.accentCyan
                )
            }
        }

        // CapCut Filmstrip Timeline Ruler + Scrubber Playhead
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .height(34.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(CapCutBlack)
            ) {
                val w = size.width
                val h = size.height
                // Subtle timeline clip strip fill
                drawRoundRect(
                    color = CapCutElevated,
                    topLeft = Offset(0f, 3.dp.toPx()),
                    size = Size(w, h - 6.dp.toPx()),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                )
                // Active scrubbed portion
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(CapCutAqua.copy(alpha = 0.28f), CapCutMint.copy(alpha = 0.22f))
                    ),
                    topLeft = Offset(0f, 3.dp.toPx()),
                    size = Size((w * progress).coerceAtLeast(0f), h - 6.dp.toPx()),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                )
                // Filmstrip tick ruler marks
                val tickCount = 24
                for (i in 1 until tickCount) {
                    val x = w * (i / tickCount.toFloat())
                    val tickHeight = if (i % 4 == 0) 8.dp.toPx() else 4.dp.toPx()
                    drawLine(
                        color = Color.White.copy(alpha = if (i % 4 == 0) 0.26f else 0.12f),
                        start = Offset(x, 4.dp.toPx()),
                        end = Offset(x, 4.dp.toPx() + tickHeight),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                // Crisp vertical white playhead needle
                val headX = (w * progress).coerceIn(2.dp.toPx(), w - 2.dp.toPx())
                drawLine(
                    color = Color.White,
                    start = Offset(headX, 0f),
                    end = Offset(headX, h),
                    strokeWidth = 2.dp.toPx()
                )
            }

            Slider(
                value = progress,
                onValueChange = { frac ->
                    if (durationMs > 0L) {
                        onSeek((frac * durationMs).toLong())
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = SliderDefaults.colors(
                    thumbColor = CapCutAqua,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent
                )
            )
        }
    }
}
