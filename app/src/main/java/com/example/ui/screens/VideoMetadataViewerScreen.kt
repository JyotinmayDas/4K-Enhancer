package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.example.engine.VideoMetadataExtractor
import com.example.engine.VideoTechnicalMetadata
import com.example.engine.VideoTechnicalMetadataInspector
import com.example.model.ProcessingPowerProfile
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.util.Locale

data class MetadataViewerRequest(
    val originalUri: Uri?,
    val originalName: String,
    val originalSizeBytes: Long,
    val enhancedFile: File?,
    val enhancedBadge: String? = null
)

/**
 * Dedicated full-screen read-only technical metadata viewer displaying codec, profile/level,
 * bitrate, frame rate, pixel format, color space, audio, and container details for both
 * original and enhanced videos.
 */
@Composable
fun VideoMetadataViewerScreen(
    request: MetadataViewerRequest,
    powerProfile: ProcessingPowerProfile,
    onBack: () -> Unit,
    onCopyMessage: (String) -> Unit
) {
    val colors = StudioTheme.colors
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var isLoading by remember(request) { mutableStateOf(true) }
    var originalMeta by remember(request) { mutableStateOf<VideoTechnicalMetadata?>(null) }
    var enhancedMeta by remember(request) { mutableStateOf<VideoTechnicalMetadata?>(null) }
    var errorMessage by remember(request) { mutableStateOf<String?>(null) }

    val hasBothSources = request.originalUri != null && request.enhancedFile != null
    // 0 = Compare (side-by-side), 1 = Original, 2 = Enhanced
    var selectedViewTab by remember(request) {
        mutableIntStateOf(
            when {
                hasBothSources -> 0
                request.enhancedFile != null -> 2
                else -> 1
            }
        )
    }

    LaunchedEffect(request) {
        isLoading = true
        errorMessage = null
        coroutineScope {
            val origDeferred = request.originalUri?.let { uri ->
                async {
                    VideoTechnicalMetadataInspector.inspectUri(
                        context = context,
                        uri = uri,
                        fallbackName = request.originalName,
                        fallbackSizeBytes = request.originalSizeBytes,
                        powerProfile = powerProfile
                    )
                }
            }
            val enhDeferred = request.enhancedFile?.let { file ->
                async {
                    VideoTechnicalMetadataInspector.inspectFile(
                        file = file,
                        powerProfile = powerProfile
                    )
                }
            }

            val origResult = origDeferred?.await()
            val enhResult = enhDeferred?.await()

            originalMeta = origResult?.getOrNull()
            enhancedMeta = enhResult?.getOrNull()

            if (originalMeta == null && enhancedMeta == null) {
                errorMessage = origResult?.exceptionOrNull()?.message
                    ?: enhResult?.exceptionOrNull()?.message
                    ?: "Could not extract technical metadata from the selected video."
            }
            isLoading = false
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.void)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("metadata_viewer_screen")
    ) {
        val isExpanded = maxWidth >= 840.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = if (isExpanded) 1100.dp else 640.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header Top Bar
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
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("metadata_viewer_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to studio",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Technical Metadata",
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = "Read-only",
                                    tint = colors.accentCyan,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "Read-Only Stream Inspector",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.accentCyan
                                )
                            }
                        }
                    }

                    if (!isLoading && (originalMeta != null || enhancedMeta != null)) {
                        IconButton(
                            onClick = {
                                val report = VideoTechnicalMetadataInspector.buildPlainTextReport(
                                    original = originalMeta,
                                    enhanced = enhancedMeta
                                )
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Video Technical Metadata", report))
                                onCopyMessage("Technical metadata report copied to clipboard.")
                            },
                            modifier = Modifier.testTag("metadata_viewer_copy_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy technical metadata report",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // Segmented View Switcher when both Original & Enhanced are available
                if (originalMeta != null && enhancedMeta != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.card)
                            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val tabs = listOf(
                            0 to "Compare",
                            1 to "Original",
                            2 to (request.enhancedBadge ?: "Enhanced")
                        )
                        tabs.forEach { (tabId, label) ->
                            val selected = selectedViewTab == tabId
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(
                                        if (selected) Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint))
                                        else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                                    )
                                    .clickable { selectedViewTab = tabId }
                                    .padding(vertical = 10.dp)
                                    .testTag("metadata_tab_${label.lowercase().replace(" ", "_")}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) CapCutDarkInk else colors.textSecondary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                when {
                    isLoading -> {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.card,
                            border = BorderStroke(1.dp, colors.border)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.accentCyan
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "Reading video & audio track headers...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textSecondary
                                )
                            }
                        }
                    }

                    errorMessage != null && originalMeta == null && enhancedMeta == null -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.errorContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, colors.error.copy(alpha = 0.55f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = "Inspection error",
                                    tint = colors.error,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = errorMessage!!,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textPrimary
                                )
                            }
                        }
                    }

                    selectedViewTab == 0 && originalMeta != null && enhancedMeta != null -> {
                        CompareMetadataContent(
                            original = originalMeta!!,
                            enhanced = enhancedMeta!!,
                            enhancedBadge = request.enhancedBadge ?: "Enhanced",
                            isExpanded = isExpanded
                        )
                    }

                    selectedViewTab == 2 && enhancedMeta != null -> {
                        SingleMetadataContent(
                            meta = enhancedMeta!!,
                            badgeLabel = request.enhancedBadge ?: "ENHANCED",
                            accent = colors.accentCyanMid
                        )
                    }

                    originalMeta != null -> {
                        if (enhancedMeta == null) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.card,
                                border = BorderStroke(1.dp, colors.accentBlue.copy(alpha = 0.45f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = "Source info note",
                                        tint = colors.accentBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Inspecting source clip. Enhance to 2K or 4K to compare Original vs. Enhanced specs side-by-side.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }
                        SingleMetadataContent(
                            meta = originalMeta!!,
                            badgeLabel = "ORIGINAL SOURCE",
                            accent = colors.accentCyan
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun CompareMetadataContent(
    original: VideoTechnicalMetadata,
    enhanced: VideoTechnicalMetadata,
    enhancedBadge: String,
    isExpanded: Boolean
) {
    val colors = StudioTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Hero Technical Delta Summary Card
        val pixelMultiplier = if (original.pixelCount > 0L) {
            enhanced.pixelCount.toDouble() / original.pixelCount.toDouble()
        } else 1.0

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = colors.card,
            border = BorderStroke(
                1.dp,
                Brush.horizontalGradient(listOf(colors.accentCyan.copy(alpha = 0.55f), colors.accentCyanMid.copy(alpha = 0.65f)))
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
                        text = "Original vs. $enhancedBadge",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    if (pixelMultiplier > 1.05) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.success.copy(alpha = 0.16f))
                                .border(1.dp, colors.success.copy(alpha = 0.55f), CircleShape)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.1f× Pixels", pixelMultiplier),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.success,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DeltaHighlightTile(
                        label = "Resolution",
                        before = original.resolutionLabel,
                        after = enhanced.resolutionLabel,
                        accent = colors.accentCyan,
                        modifier = Modifier.weight(1f)
                    )
                    DeltaHighlightTile(
                        label = "Video Bitrate",
                        before = VideoTechnicalMetadataInspector.formatBitrate(original.videoBitrateBps),
                        after = VideoTechnicalMetadataInspector.formatBitrate(enhanced.videoBitrateBps),
                        accent = colors.accentCyanMid,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DeltaHighlightTile(
                        label = "Frame Rate",
                        before = VideoTechnicalMetadataInspector.formatFrameRate(original.frameRateFps),
                        after = VideoTechnicalMetadataInspector.formatFrameRate(enhanced.frameRateFps),
                        accent = colors.accentBlue,
                        modifier = Modifier.weight(1f)
                    )
                    DeltaHighlightTile(
                        label = "File Size",
                        before = VideoMetadataExtractor.formatFileSize(original.fileSizeBytes),
                        after = VideoMetadataExtractor.formatFileSize(enhanced.fileSizeBytes),
                        accent = colors.success,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (isExpanded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SingleMetadataContent(original, "ORIGINAL", colors.accentCyan)
                }
                Box(modifier = Modifier.weight(1f)) {
                    SingleMetadataContent(enhanced, enhancedBadge.uppercase(Locale.US), colors.accentCyanMid)
                }
            }
        } else {
            // Side-by-side compact comparison sections for phone screens
            CompareSectionCard(
                icon = Icons.Rounded.Movie,
                title = "Video Stream",
                accent = colors.accentCyanMid,
                enhancedHeader = enhancedBadge,
                rows = listOf(
                    CompareRow("Codec", original.videoCodecName, enhanced.videoCodecName),
                    CompareRow("Profile / Level", original.codecProfileLevel ?: "—", enhanced.codecProfileLevel ?: "—"),
                    CompareRow("Resolution", original.resolutionLabel, enhanced.resolutionLabel),
                    CompareRow("Aspect Ratio", original.aspectRatioLabel, enhanced.aspectRatioLabel),
                    CompareRow(
                        "Frame Rate",
                        VideoTechnicalMetadataInspector.formatFrameRate(original.frameRateFps),
                        VideoTechnicalMetadataInspector.formatFrameRate(enhanced.frameRateFps)
                    ),
                    CompareRow(
                        "Video Bitrate",
                        VideoTechnicalMetadataInspector.formatBitrate(original.videoBitrateBps),
                        VideoTechnicalMetadataInspector.formatBitrate(enhanced.videoBitrateBps)
                    ),
                    CompareRow("Pixel Format", original.pixelFormatLabel, enhanced.pixelFormatLabel),
                    CompareRow("Color Space", original.colorSpaceLabel, enhanced.colorSpaceLabel),
                    CompareRow("Rotation", "${original.rotationDegrees}°", "${enhanced.rotationDegrees}°")
                )
            )

            CompareSectionCard(
                icon = Icons.Rounded.Audiotrack,
                title = "Audio Stream",
                accent = colors.accentCyan,
                enhancedHeader = enhancedBadge,
                rows = listOf(
                    CompareRow(
                        "Codec",
                        original.audioCodecName ?: "No audio",
                        enhanced.audioCodecName ?: "Muted / None"
                    ),
                    CompareRow(
                        "Audio Bitrate",
                        if (original.hasAudio) VideoTechnicalMetadataInspector.formatBitrate(original.audioBitrateBps ?: 0L) else "—",
                        if (enhanced.hasAudio) VideoTechnicalMetadataInspector.formatBitrate(enhanced.audioBitrateBps ?: 0L) else "—"
                    ),
                    CompareRow(
                        "Sample Rate",
                        if (original.hasAudio) VideoTechnicalMetadataInspector.formatSampleRate(original.audioSampleRateHz) else "—",
                        if (enhanced.hasAudio) VideoTechnicalMetadataInspector.formatSampleRate(enhanced.audioSampleRateHz) else "—"
                    ),
                    CompareRow(
                        "Channels",
                        original.audioChannelLayout ?: "—",
                        enhanced.audioChannelLayout ?: "—"
                    )
                )
            )

            CompareSectionCard(
                icon = Icons.Rounded.Description,
                title = "Container & File",
                accent = colors.accentBlue,
                enhancedHeader = enhancedBadge,
                rows = listOf(
                    CompareRow("Container", original.containerFormat, enhanced.containerFormat),
                    CompareRow("MIME Type", original.containerMimeType, enhanced.containerMimeType),
                    CompareRow(
                        "File Size",
                        VideoMetadataExtractor.formatFileSize(original.fileSizeBytes),
                        VideoMetadataExtractor.formatFileSize(enhanced.fileSizeBytes)
                    ),
                    CompareRow(
                        "Duration",
                        VideoMetadataExtractor.formatDuration(original.durationMs),
                        VideoMetadataExtractor.formatDuration(enhanced.durationMs)
                    ),
                    CompareRow(
                        "Overall Bitrate",
                        VideoTechnicalMetadataInspector.formatBitrate(original.overallBitrateBps),
                        VideoTechnicalMetadataInspector.formatBitrate(enhanced.overallBitrateBps)
                    )
                )
            )
        }
    }
}

@Composable
private fun SingleMetadataContent(
    meta: VideoTechnicalMetadata,
    badgeLabel: String,
    accent: Color
) {
    val colors = StudioTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // File Banner Header
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.card,
            border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = meta.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${meta.videoCodecName} • ${meta.resolutionLabel} • ${VideoTechnicalMetadataInspector.formatFrameRate(meta.frameRateFps)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.55f), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        SingleSectionCard(
            icon = Icons.Rounded.Movie,
            title = "Video Stream",
            accent = accent,
            rows = buildList {
                add("Codec" to meta.videoCodecName)
                add("Track MIME" to meta.videoCodecMime)
                meta.codecProfileLevel?.let { add("Profile / Level" to it) }
                add("Resolution" to meta.resolutionLabel)
                if (meta.codedWidth != meta.displayWidth || meta.codedHeight != meta.displayHeight) {
                    add("Coded Dimensions" to "${meta.codedWidth} × ${meta.codedHeight}")
                }
                add("Aspect Ratio" to meta.aspectRatioLabel)
                add("Frame Rate" to VideoTechnicalMetadataInspector.formatFrameRate(meta.frameRateFps))
                add("Video Bitrate" to VideoTechnicalMetadataInspector.formatBitrate(meta.videoBitrateBps))
                add("Pixel Format" to meta.pixelFormatLabel)
                add("Color Space" to meta.colorSpaceLabel)
                add("Rotation" to "${meta.rotationDegrees}°")
                meta.frameCount?.let { add("Total Frames" to String.format(Locale.US, "%,d", it)) }
            }
        )

        SingleSectionCard(
            icon = Icons.Rounded.Audiotrack,
            title = "Audio Stream",
            accent = colors.accentCyan,
            rows = if (meta.hasAudio) {
                listOf(
                    "Codec" to (meta.audioCodecName ?: "Unknown"),
                    "Track MIME" to (meta.audioCodecMime ?: "Unknown"),
                    "Bitrate" to VideoTechnicalMetadataInspector.formatBitrate(meta.audioBitrateBps ?: 0L),
                    "Sample Rate" to VideoTechnicalMetadataInspector.formatSampleRate(meta.audioSampleRateHz),
                    "Channels" to (meta.audioChannelLayout ?: "Unknown")
                )
            } else {
                listOf("Audio Track" to "None (Silent / Muted)")
            }
        )

        SingleSectionCard(
            icon = Icons.Rounded.Description,
            title = "Container & File",
            accent = colors.accentBlue,
            rows = listOf(
                "Container" to meta.containerFormat,
                "Container MIME" to meta.containerMimeType,
                "File Size" to VideoMetadataExtractor.formatFileSize(meta.fileSizeBytes),
                "Duration" to VideoMetadataExtractor.formatDuration(meta.durationMs),
                "Overall Bitrate" to VideoTechnicalMetadataInspector.formatBitrate(meta.overallBitrateBps)
            )
        )

        if (meta.embeddedTags.isNotEmpty()) {
            SingleSectionCard(
                icon = Icons.Rounded.Tag,
                title = "Embedded Tags",
                accent = colors.success,
                rows = meta.embeddedTags.entries.map { it.key to it.value }
            )
        }
    }
}

private data class CompareRow(
    val label: String,
    val originalValue: String,
    val enhancedValue: String
)

@Composable
private fun DeltaHighlightTile(
    label: String,
    before: String,
    after: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.panel)
            .border(1.dp, colors.border.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
        Text(
            text = after,
            style = MonoMetricStyle,
            color = accent,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = before,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = "Changed to",
                tint = accent.copy(alpha = 0.7f),
                modifier = Modifier.size(11.dp)
            )
        }
    }
}

@Composable
private fun CompareSectionCard(
    icon: ImageVector,
    title: String,
    accent: Color,
    enhancedHeader: String,
    rows: List<CompareRow>
) {
    val colors = StudioTheme.colors
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border.copy(alpha = 0.7f))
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
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Column headers
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.elevated)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Property",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    modifier = Modifier.weight(0.95f)
                )
                Text(
                    text = "Original",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = enhancedHeader,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }

            rows.forEachIndexed { idx, row ->
                val changed = row.originalValue != row.enhancedValue
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = row.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier.weight(0.95f)
                    )
                    Text(
                        text = row.originalValue,
                        style = MonoMetricStyle,
                        color = colors.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = row.enhancedValue,
                        style = MonoMetricStyle,
                        color = if (changed) colors.accentCyan else colors.textPrimary,
                        fontWeight = if (changed) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (idx < rows.lastIndex) {
                    HorizontalDivider(color = colors.border.copy(alpha = 0.4f))
                }
            }
        }
    }
}

@Composable
private fun SingleSectionCard(
    icon: ImageVector,
    title: String,
    accent: Color,
    rows: List<Pair<String, String>>
) {
    val colors = StudioTheme.colors
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border.copy(alpha = 0.7f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.55f))

            rows.forEachIndexed { idx, (label, value) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier.weight(0.44f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = value,
                        style = MonoMetricStyle,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(0.56f)
                    )
                }
                if (idx < rows.lastIndex) {
                    HorizontalDivider(color = colors.border.copy(alpha = 0.35f))
                }
            }
        }
    }
}
