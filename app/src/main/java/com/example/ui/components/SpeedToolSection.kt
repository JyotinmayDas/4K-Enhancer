package com.example.ui.components

import android.view.TextureView
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.model.EnhancementConfig
import com.example.model.TrimRange
import com.example.model.VideoMetadata
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutBlack
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Interactive Time-Stretching / Playback Speed editor featuring:
 * - Real-time ExoPlayer preview playing at the exact chosen speed and pitch setting
 * - Quick slow-motion & fast-forward presets (0.25x to 4x) + smooth continuous slider
 * - Live Original -> Stretched output duration readout
 * - Pitch-preserving audio tempo ('atempo') toggle
 */
@Composable
fun SpeedToolSection(
    source: VideoMetadata,
    config: EnhancementConfig,
    onPlaybackSpeedChange: (Float) -> Unit,
    onPreserveAudioPitchToggle: (Boolean) -> Unit,
    onResetSpeed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = StudioTheme.colors
    val totalDurationMs = source.durationMs.coerceAtLeast(1L)
    val effStartMs = config.trimRange.effectiveStartMs(totalDurationMs)
    val effEndMs = config.trimRange.effectiveEndMs(totalDurationMs)
    val clippedInputMs = (effEndMs - effStartMs).coerceAtLeast(1L)
    val stretchedOutputMs = config.computeOutputDurationMs(totalDurationMs)

    val speed = config.effectivePlaybackSpeed
    val speedLabel = EnhancementConfig.formatSpeedLabel(speed)
    val categoryLabel = EnhancementConfig.speedCategoryLabel(speed)
    val speedAccent = when {
        speed < 1.0f - EnhancementConfig.SPEED_EPSILON -> colors.accentCyan
        speed > 1.0f + EnhancementConfig.SPEED_EPSILON -> colors.accentCyanMid
        else -> colors.textSecondary
    }
    val viewportSpeedAccent = when {
        speed < 1.0f - EnhancementConfig.SPEED_EPSILON -> CapCutAqua
        speed > 1.0f + EnhancementConfig.SPEED_EPSILON -> CapCutMint
        else -> Color.White
    }
    val audioActive = source.hasAudio && config.preserveAudio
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
    val latestStartMs by rememberUpdatedState(effStartMs)
    val latestEndMs by rememberUpdatedState(effEndMs)

    // Update live preview playback speed & pitch immediately as user adjusts controls
    LaunchedEffect(player, speed, config.preserveAudioPitch, audioActive) {
        val targetPitch = if (config.preserveAudioPitch) 1.0f else speed
        player.playbackParameters = PlaybackParameters(speed, targetPitch)
        player.volume = if (audioActive) 1f else 0f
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
        }
    }

    // Loop preview smoothly within the trimmed range
    LaunchedEffect(player) {
        while (true) {
            if (player.isPlaying) {
                val pos = player.currentPosition.coerceIn(0L, totalDurationMs)
                if (pos >= latestEndMs - 40L || pos < latestStartMs - 150L) {
                    player.seekTo(latestStartMs)
                }
            }
            delay(60L)
        }
    }

    val togglePlayPreview: () -> Unit = {
        if (player.isPlaying) {
            player.pause()
        } else {
            val pos = player.currentPosition
            if (pos < effStartMs || pos >= effEndMs - 80L) {
                player.seekTo(effStartMs)
            }
            player.play()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Speed Video Preview Viewport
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
                        .clickable(onClick = togglePlayPreview)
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

                // Live speed badge (top-left)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CapCutBlack.copy(alpha = 0.85f))
                        .border(
                            width = 1.dp,
                            color = if (config.hasSpeedEdits) viewportSpeedAccent.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "$speedLabel • $categoryLabel",
                        style = MonoMetricStyle,
                        color = if (config.hasSpeedEdits) viewportSpeedAccent else Color.White
                    )
                }

                // Output duration badge (top-right)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CapCutBlack.copy(alpha = 0.85f))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Out ${TrimRange.formatPreciseTimecode(stretchedOutputMs)}",
                        style = MonoMetricStyle,
                        color = if (config.hasSpeedEdits) CapCutAqua else Color.White.copy(alpha = 0.78f)
                    )
                }

                // Play / Pause live speed preview button (bottom-left)
                IconButton(
                    onClick = togglePlayPreview,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(CapCutAqua, CapCutMint)))
                        .testTag("speed_preview_play_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause speed preview" else "Play speed preview",
                        tint = CapCutDarkInk,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // 2. Real-Time Duration Delta Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border.copy(alpha = 0.85f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Input Clip",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    Text(
                        text = TrimRange.formatPreciseTimecode(clippedInputMs),
                        style = MonoMetricStyle,
                        color = colors.textPrimary
                    )
                }

                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Stretched to",
                    tint = if (config.hasSpeedEdits) speedAccent else colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Output ($speedLabel)",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (config.hasSpeedEdits) speedAccent else colors.textSecondary
                    )
                    Text(
                        text = TrimRange.formatPreciseTimecode(stretchedOutputMs),
                        style = MonoMetricStyle,
                        color = if (config.hasSpeedEdits) speedAccent else colors.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // 3. Speed Presets + Continuous Fine-Tune Slider
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border.copy(alpha = 0.85f))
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = "Playback speed",
                            tint = colors.accentCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Playback Speed",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary
                        )
                    }
                    Text(
                        text = speedLabel,
                        style = MonoMetricStyle,
                        color = if (config.hasSpeedEdits) speedAccent else colors.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }

                // 2x4 Speed Preset Grid (Slow-Mo row + Fast-Forward row)
                val row1 = listOf(0.25f, 0.5f, 0.75f, 1.0f)
                val row2 = listOf(1.25f, 1.5f, 2.0f, 4.0f)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(row1, row2).forEach { presets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            presets.forEach { preset ->
                                val selected = abs(speed - preset) < 0.03f
                                val presetAccent = when {
                                    preset < 1.0f -> colors.accentCyan
                                    preset > 1.0f -> colors.accentCyanMid
                                    else -> colors.accentBlue
                                }
                                val label = EnhancementConfig.formatSpeedLabel(preset)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (selected) presetAccent.copy(alpha = 0.16f)
                                            else colors.panel
                                        )
                                        .border(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) presetAccent else colors.border.copy(alpha = 0.85f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clickable { onPlaybackSpeedChange(preset) }
                                        .padding(vertical = 10.dp)
                                        .testTag("speed_preset_${label.replace('.', '_')}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MonoMetricStyle,
                                        color = if (selected) presetAccent else colors.textSecondary,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }

                // Continuous Fine-Tune Speed Slider (0.25x to 4.0x)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Slider(
                        value = speed,
                        onValueChange = onPlaybackSpeedChange,
                        valueRange = EnhancementConfig.MIN_PLAYBACK_SPEED..EnhancementConfig.MAX_PLAYBACK_SPEED,
                        modifier = Modifier.testTag("edit_speed_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = if (config.hasSpeedEdits) speedAccent else colors.accentCyan,
                            activeTrackColor = if (config.hasSpeedEdits) speedAccent else colors.accentCyan,
                            inactiveTrackColor = colors.trackInactive
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "0.25x Slow",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary.copy(alpha = 0.8f)
                        )
                        Text(
                            text = "1x Normal",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary.copy(alpha = 0.8f)
                        )
                        Text(
                            text = "4x Fast",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary.copy(alpha = 0.8f)
                        )
                    }
                }

                HorizontalDivider(color = colors.border.copy(alpha = 0.65f))

                // Pitch-Preserving Audio Tempo Toggle ('atempo')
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
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "Preserve audio pitch",
                            tint = if (audioActive && config.preserveAudioPitch) colors.accentCyanMid else colors.textSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                        Column {
                            Text(
                                text = "Preserve Audio Pitch",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (audioActive) colors.textPrimary else colors.textSecondary
                            )
                            Text(
                                text = when {
                                    !source.hasAudio -> "Source clip has no audio track"
                                    !config.preserveAudio -> "Audio muted in output"
                                    config.preserveAudioPitch -> "Natural voice pitch locked while stretching tempo"
                                    else -> "Classic tape-style pitch shift with speed"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                    Switch(
                        checked = config.preserveAudioPitch,
                        enabled = audioActive,
                        onCheckedChange = onPreserveAudioPitchToggle,
                        modifier = Modifier.testTag("edit_speed_preserve_pitch_toggle"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.accentCyanMid,
                            uncheckedThumbColor = colors.textSecondary,
                            uncheckedTrackColor = colors.panel,
                            uncheckedBorderColor = colors.border
                        )
                    )
                }

                // Reset Speed Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onResetSpeed,
                        enabled = config.hasSpeedEdits || !config.preserveAudioPitch,
                        modifier = Modifier.testTag("edit_reset_speed_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Reset playback speed",
                            tint = if (config.hasSpeedEdits) colors.textPrimary else colors.textSecondary.copy(alpha = 0.5f),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Reset Speed",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (config.hasSpeedEdits) colors.textPrimary else colors.textSecondary.copy(alpha = 0.5f)
                        )
                    }
                }
            }
        }
    }
}
