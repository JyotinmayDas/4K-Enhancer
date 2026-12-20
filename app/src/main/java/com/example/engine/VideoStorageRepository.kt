package com.example.engine

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.model.VideoMetadataEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

/**
 * Zero-permission, memory-safe (64KB buffered stream) video export & sharing helper.
 */
object VideoStorageRepository {

    private const val STREAM_BUFFER_SIZE = 64 * 1024

    /**
     * Saves an enhanced MP4 video directly to Android's public Movies/4K Ultra Enhance gallery
     * via MediaStore (requires zero storage permissions on Android 10+ / API 29+).
     */
    suspend fun saveToGallery(
        context: Context,
        sourceFile: File,
        suggestedFileName: String,
        metadataEdit: VideoMetadataEdit = VideoMetadataEdit(),
        mimeType: String = resolveVideoMimeType(suggestedFileName)
    ): Result<Pair<Uri, String>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!sourceFile.exists() || sourceFile.length() <= 0L) {
                throw IllegalStateException("Exported video file is no longer available.")
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                throw UnsupportedOperationException("LEGACY_PICKER_REQUIRED")
            }

            val resolver = context.contentResolver
            val relativePath = "${Environment.DIRECTORY_MOVIES}/4K Ultra Enhance"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, suggestedFileName)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(MediaStore.Video.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Video.Media.IS_PENDING, 1)
                if (metadataEdit.title.isNotBlank()) {
                    put(MediaStore.Video.Media.TITLE, metadataEdit.title.trim())
                }
                if (metadataEdit.artist.isNotBlank()) {
                    put(MediaStore.Video.Media.ARTIST, metadataEdit.artist.trim())
                }
                if (metadataEdit.album.isNotBlank()) {
                    put(MediaStore.Video.Media.ALBUM, metadataEdit.album.trim())
                }
                if (metadataEdit.comment.isNotBlank()) {
                    put(MediaStore.Video.Media.DESCRIPTION, metadataEdit.comment.trim())
                }
            }

            val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val itemUri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Android MediaStore could not create output entry.")

            try {
                resolver.openOutputStream(itemUri)?.use { output ->
                    FileInputStream(sourceFile).use { input ->
                        val buffer = ByteArray(STREAM_BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                } ?: throw IllegalStateException("Could not open output stream for gallery file.")

                val publishValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(itemUri, publishValues, null, null)
                itemUri to "Movies/4K Ultra Enhance/$suggestedFileName"
            } catch (t: Throwable) {
                runCatching { resolver.delete(itemUri, null, null) }
                throw t
            }
        }
    }

    /**
     * Streams enhanced video file to any user-chosen SAF document Uri (CreateDocument).
     */
    suspend fun copyToUri(
        context: Context,
        sourceFile: File,
        destinationUri: Uri
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!sourceFile.exists() || sourceFile.length() <= 0L) {
                throw IllegalStateException("Enhanced video file is no longer available.")
            }
            context.contentResolver.openOutputStream(destinationUri)?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    val buffer = ByteArray(STREAM_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: throw IllegalStateException("Unable to open destination file for writing.")
        }
    }

    /**
     * Returns a secure FileProvider URI for sharing the enhanced video file.
     */
    fun getShareUri(context: Context, file: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        return FileProvider.getUriForFile(context, authority, file)
    }

    /**
     * Resolves the appropriate video MIME type from a file path or filename.
     */
    fun resolveVideoMimeType(filePath: String): String {
        return when (filePath.substringAfterLast('.', "").lowercase(java.util.Locale.US)) {
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "mp4", "m4v" -> "video/mp4"
            else -> "video/mp4"
        }
    }

    /**
     * Builds a native Android Share Sheet Intent (ACTION_SEND) with ClipData and
     * FLAG_GRANT_READ_URI_PERMISSION so receiving apps can read the FileProvider URI
     * and Android 10+ Sharesheet renders a rich video preview.
     */
    fun buildShareVideoChooserIntent(
        shareUri: Uri,
        title: String,
        mimeType: String = "video/mp4",
        chooserTitle: String = "Share Enhanced Video"
    ): Intent {
        val cleanTitle = title.ifBlank { "Enhanced Video" }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, shareUri)
            putExtra(Intent.EXTRA_TITLE, cleanTitle)
            putExtra(Intent.EXTRA_SUBJECT, cleanTitle)
            clipData = ClipData.newRawUri(cleanTitle, shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
