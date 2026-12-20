package com.example.data.local

import android.content.Context
import android.net.Uri
import com.example.model.EnhancedVideoResult
import com.example.model.VideoMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Repository abstracting local Room persistence and on-device processed file management
 * for recently enhanced videos.
 */
class EnhancedHistoryRepository(
    private val context: Context,
    private val dao: EnhancedHistoryDao
) {
    val recentHistory: Flow<List<EnhancedHistoryEntity>> = dao.observeRecentHistory(MAX_HISTORY_ITEMS)

    suspend fun recordEnhancement(
        source: VideoMetadata,
        result: EnhancedVideoResult
    ): Long = withContext(Dispatchers.IO) {
        val filterSummary = result.appliedConfig.activeFilterSummary()
            .joinToString(" • ")
            .ifBlank { "Upscale Only" }

        val entry = EnhancedHistoryEntity(
            title = source.displayName,
            originalUriString = source.uri.toString(),
            originalDisplayPath = resolveDisplayPath(source.uri, source.displayName),
            originalFormat = source.formatLabel,
            originalWidth = source.displayWidth,
            originalHeight = source.displayHeight,
            originalFileSizeBytes = source.fileSizeBytes,
            processedFilePath = result.outputFile.absolutePath,
            gallerySavedPath = result.savedLocationLabel,
            targetResolutionName = result.targetResolution.name,
            outputWidth = result.outputWidth,
            outputHeight = result.outputHeight,
            outputFileSizeBytes = result.outputSizeBytes,
            durationMs = result.durationMs,
            processingTimeMs = result.processingTimeMs,
            filterSummary = filterSummary,
            exportQualityName = result.appliedConfig.exportQuality.label
        )

        val insertedId = dao.insert(entry)
        pruneExcessHistory()
        insertedId
    }

    suspend fun markSavedToGallery(historyId: Long, savedLocation: String) = withContext(Dispatchers.IO) {
        dao.updateGallerySavedPath(historyId, savedLocation)
    }

    suspend fun deleteEntry(entry: EnhancedHistoryEntity) = withContext(Dispatchers.IO) {
        dao.deleteById(entry.id)
        deleteProcessedFileIfAppManaged(entry.processedFilePath)
    }

    suspend fun clearAllHistory() = withContext(Dispatchers.IO) {
        val entries = dao.getAllOnce()
        dao.deleteAll()
        entries.forEach { deleteProcessedFileIfAppManaged(it.processedFilePath) }
    }

    fun isProcessedFileAvailable(entry: EnhancedHistoryEntity): Boolean {
        val file = File(entry.processedFilePath)
        return file.exists() && file.length() > 0L
    }

    fun isOriginalUriReadable(entry: EnhancedHistoryEntity): Boolean {
        return runCatching {
            val uri = Uri.parse(entry.originalUriString)
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    private suspend fun pruneExcessHistory() {
        val allEntries = dao.getAllOnce()
        if (allEntries.size > MAX_HISTORY_ITEMS) {
            allEntries.drop(MAX_HISTORY_ITEMS).forEach { oldEntry ->
                dao.deleteById(oldEntry.id)
                deleteProcessedFileIfAppManaged(oldEntry.processedFilePath)
            }
        }
    }

    private fun deleteProcessedFileIfAppManaged(path: String) {
        runCatching {
            val file = File(path)
            val historyDir = File(context.filesDir, HISTORY_FILES_DIR)
            if (file.exists() && file.canonicalPath.startsWith(historyDir.canonicalPath)) {
                file.delete()
            }
        }
    }

    private fun resolveDisplayPath(uri: Uri, fallbackName: String): String {
        val pathSegment = uri.path
        return when (uri.scheme) {
            "file" -> pathSegment ?: fallbackName
            "content" -> {
                val decoded = Uri.decode(uri.toString())
                if (decoded.length <= 72) decoded else "${uri.authority ?: "storage"}/…/$fallbackName"
            }
            else -> uri.toString().ifBlank { fallbackName }
        }
    }

    companion object {
        const val HISTORY_FILES_DIR = "enhanced_history"
        private const val MAX_HISTORY_ITEMS = 25
    }
}
