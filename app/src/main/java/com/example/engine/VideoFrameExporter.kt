package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class ExtractedFrameInfo(
    val width: Int,
    val height: Int,
    val timestampMs: Long,
    val savedLocation: String
)

/**
 * Extracts full-resolution individual frames from enhanced 2K/4K MP4 videos and saves them
 * as lossless PNG images to the Android Photo Gallery (Pictures/4K Ultra Enhance) with zero permissions.
 */
object VideoFrameExporter {

    private const val PREVIEW_MAX_WIDTH = 960
    private const val PREVIEW_MAX_HEIGHT = 540

    /**
     * Extracts a lightweight scaled frame bitmap for responsive scrubbing preview inside the UI.
     */
    suspend fun extractPreviewFrame(
        videoFile: File,
        timestampMs: Long
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        runCatching {
            if (!videoFile.exists() || videoFile.length() <= 0L) {
                throw IllegalStateException("Enhanced video file is unavailable.")
            }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(videoFile.absolutePath)
                val timeUs = timestampMs.coerceAtLeast(0L) * 1000L
                val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        PREVIEW_MAX_WIDTH,
                        PREVIEW_MAX_HEIGHT
                    ) ?: retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        PREVIEW_MAX_WIDTH,
                        PREVIEW_MAX_HEIGHT
                    )
                } else {
                    val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    raw?.let { downscaleForPreview(it) }
                }
                bitmap ?: throw IllegalStateException("Could not decode video frame at ${formatPreciseTimestamp(timestampMs)}.")
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    /**
     * Extracts the exact full-resolution (2K or 4K) frame at [timestampMs] and saves it as a
     * lossless PNG to Android's public Photo Gallery via MediaStore (API 29+, zero permissions).
     */
    suspend fun saveFullResPngToGallery(
        context: Context,
        videoFile: File,
        timestampMs: Long,
        suggestedFileName: String
    ): Result<ExtractedFrameInfo> = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                throw UnsupportedOperationException("LEGACY_PNG_PICKER_REQUIRED")
            }
            val bitmap = decodeFullResFrame(videoFile, timestampMs)
            try {
                val width = bitmap.width
                val height = bitmap.height
                val resolver = context.contentResolver
                val relativePath = "${Environment.DIRECTORY_PICTURES}/4K Ultra Enhance"
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, suggestedFileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }

                val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val itemUri = resolver.insert(collection, values)
                    ?: throw IllegalStateException("Android Photo Gallery could not create PNG entry.")

                try {
                    resolver.openOutputStream(itemUri)?.use { output ->
                        val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                        if (!ok) {
                            throw IllegalStateException("PNG encoder failed to compress video frame.")
                        }
                        output.flush()
                    } ?: throw IllegalStateException("Could not open output stream for PNG image.")

                    val publishValues = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                    }
                    resolver.update(itemUri, publishValues, null, null)

                    ExtractedFrameInfo(
                        width = width,
                        height = height,
                        timestampMs = timestampMs,
                        savedLocation = "Pictures/4K Ultra Enhance/$suggestedFileName"
                    )
                } catch (t: Throwable) {
                    runCatching { resolver.delete(itemUri, null, null) }
                    throw t
                }
            } finally {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }
    }

    /**
     * Extracts the exact full-resolution (2K or 4K) frame and writes a lossless PNG to any SAF Uri.
     */
    suspend fun saveFullResPngToUri(
        context: Context,
        videoFile: File,
        timestampMs: Long,
        destinationUri: Uri
    ): Result<ExtractedFrameInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = decodeFullResFrame(videoFile, timestampMs)
            try {
                val width = bitmap.width
                val height = bitmap.height
                context.contentResolver.openOutputStream(destinationUri)?.use { output ->
                    val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                    if (!ok) {
                        throw IllegalStateException("PNG encoder failed to compress video frame.")
                    }
                    output.flush()
                } ?: throw IllegalStateException("Unable to open destination file for PNG export.")

                ExtractedFrameInfo(
                    width = width,
                    height = height,
                    timestampMs = timestampMs,
                    savedLocation = "Saved PNG to chosen folder"
                )
            } finally {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }
    }

    private fun decodeFullResFrame(videoFile: File, timestampMs: Long): Bitmap {
        if (!videoFile.exists() || videoFile.length() <= 0L) {
            throw IllegalStateException("Enhanced video file is unavailable.")
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            val timeUs = timestampMs.coerceAtLeast(0L) * 1000L
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: throw IllegalStateException("Could not extract full-resolution frame at ${formatPreciseTimestamp(timestampMs)}.")
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun downscaleForPreview(raw: Bitmap): Bitmap {
        val scale = minOf(
            PREVIEW_MAX_WIDTH.toFloat() / raw.width.coerceAtLeast(1),
            PREVIEW_MAX_HEIGHT.toFloat() / raw.height.coerceAtLeast(1),
            1f
        )
        val targetW = (raw.width * scale).toInt().coerceAtLeast(16)
        val targetH = (raw.height * scale).toInt().coerceAtLeast(16)
        if (targetW < raw.width || targetH < raw.height) {
            val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
            if (scaled != raw) raw.recycle()
            return scaled
        }
        return raw
    }

    fun formatPreciseTimestamp(timestampMs: Long): String {
        val clamped = timestampMs.coerceAtLeast(0L)
        val minutes = (clamped / 60_000L)
        val seconds = (clamped % 60_000L) / 1000L
        val millis = clamped % 1000L
        return String.format(Locale.US, "%02d:%02d.%03d", minutes, seconds, millis)
    }
}
