package com.example.engine

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import com.example.model.EnhancementConfig
import com.example.model.ExportQuality
import com.example.model.TargetResolution
import com.example.model.VideoMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

object VideoMetadataExtractor {

    private val SUPPORTED_EXTENSIONS = setOf("mp4", "m4v", "mov", "webm", "mkv")
    private val SUPPORTED_MIMES = setOf(
        "video/mp4",
        "video/quicktime",
        "video/webm",
        "video/x-m4v",
        "video/x-matroska"
    )

    private const val SOFT_WARNING_SIZE_BYTES = 500L * 1024L * 1024L // 500 MB
    private const val MAX_SUPPORTED_SIZE_BYTES = 2048L * 1024L * 1024L // 2 GB safety guard
    private const val SOFT_WARNING_DURATION_MS = 10L * 60L * 1000L // 10 min

    suspend fun extract(context: Context, uri: Uri): Result<VideoMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri).orEmpty().lowercase(Locale.US)
            var displayName = "video.mp4"
            var fileSizeBytes = 0L

            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            displayName = cursor.getString(nameIdx)
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            fileSizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }

            if (fileSizeBytes <= 0L) {
                resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) {
                        fileSizeBytes = afd.length
                    }
                }
            }

            if (fileSizeBytes > MAX_SUPPORTED_SIZE_BYTES) {
                throw IllegalArgumentException(
                    "This video is ${formatFileSize(fileSizeBytes)}, which exceeds the 2 GB on-device processing limit. Trim the clip or select a smaller video."
                )
            }

            val extension = displayName.substringAfterLast('.', "").lowercase(Locale.US)
            val formatLabel = resolveFormatLabel(mimeType, extension)
                ?: throw IllegalArgumentException(
                    "Unsupported file format ($displayName). Please choose an MP4, MOV, or WebM video file."
                )

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
                if (hasVideo == null || hasVideo.equals("no", ignoreCase = true)) {
                    throw IllegalArgumentException("The selected file does not contain a readable video track.")
                }

                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                    ?.toLongOrNull() ?: 0L
                val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                    ?.equals("yes", ignoreCase = true) == true

                if (width <= 0 || height <= 0) {
                    throw IllegalArgumentException("Could not read valid video dimensions from this file.")
                }
                if (durationMs <= 0L) {
                    throw IllegalArgumentException("This video appears empty or corrupted (0s duration).")
                }

                val warning = buildList {
                    if (fileSizeBytes >= SOFT_WARNING_SIZE_BYTES) {
                        add("Large source file (${formatFileSize(fileSizeBytes)}) — enhancement may take several minutes.")
                    }
                    if (durationMs >= SOFT_WARNING_DURATION_MS) {
                        add("Long video (${formatDuration(durationMs)}) — ensure sufficient free storage before 4K export.")
                    }
                }.takeIf { it.isNotEmpty() }?.joinToString(" ")

                VideoMetadata(
                    uri = uri,
                    displayName = displayName,
                    formatLabel = formatLabel,
                    mimeType = mimeType.ifEmpty { "video/mp4" },
                    rawWidth = width,
                    rawHeight = height,
                    rotationDegrees = ((rotation % 360) + 360) % 360,
                    durationMs = durationMs,
                    fileSizeBytes = fileSizeBytes,
                    bitrateBps = bitrateBps,
                    hasAudio = hasAudio,
                    warningMessage = warning
                )
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    fun inspectOutputFile(file: File): Triple<Int, Int, Long> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val displayW = if (rot == 90 || rot == 270) h else w
            val displayH = if (rot == 90 || rot == 270) w else h
            Triple(displayW, displayH, dur)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Verifies free cache storage against estimated output size + safety buffer.
     */
    fun checkAvailableStorage(
        context: Context,
        durationMs: Long,
        target: TargetResolution,
        quality: ExportQuality,
        config: EnhancementConfig? = null,
        hasAudio: Boolean = true
    ): String? {
        return runCatching {
            val stats = StatFs(context.filesDir.absolutePath)
            val availableBytes = stats.availableBytes
            val durationSec = (durationMs / 1000.0).coerceAtLeast(1.0)
            val estimatedOutputBytes = if (config != null) {
                config.estimateOutputSizeBytes(target, durationMs, hasAudio)
            } else {
                val totalBps = quality.bitrateFor(target) + 192_000L
                ((totalBps / 8.0) * durationSec).toLong()
            }
            val multiplier = if (config?.effectiveExportContainer() == com.example.model.ExportContainerFormat.MKV) 2.15 else 1.25
            val requiredBytes = (estimatedOutputBytes * multiplier).toLong() + (64L * 1024L * 1024L)
            if (availableBytes < requiredBytes) {
                "Not enough free device storage. Estimated output requires ~${formatFileSize(estimatedOutputBytes)}, but only ${formatFileSize(availableBytes)} is available."
            } else {
                null
            }
        }.getOrNull()
    }

    private fun resolveFormatLabel(mimeType: String, extension: String): String? {
        return when {
            mimeType == "video/mp4" || mimeType == "video/x-m4v" || extension == "mp4" || extension == "m4v" -> "MP4"
            mimeType == "video/quicktime" || extension == "mov" -> "MOV"
            mimeType == "video/webm" || extension == "webm" -> "WebM"
            mimeType == "video/x-matroska" || extension == "mkv" -> "MKV"
            mimeType in SUPPORTED_MIMES -> mimeType.substringAfter('/').uppercase(Locale.US)
            extension in SUPPORTED_EXTENSIONS -> extension.uppercase(Locale.US)
            mimeType.startsWith("video/") && extension.isEmpty() -> "MP4"
            else -> null
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "Unknown"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
