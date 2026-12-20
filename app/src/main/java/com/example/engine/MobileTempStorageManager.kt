package com.example.engine

import android.content.Context
import android.os.StatFs
import com.example.data.local.ProjectHistoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class MobileTempStorageStats(
    val tempCacheBytes: Long = 0L,
    val projectDraftBytes: Long = 0L,
    val renderedOutputsBytes: Long = 0L,
    val availableDeviceBytes: Long = 0L,
    val storageRootLabel: String = "Internal App Storage"
) {
    val totalAppBytes: Long
        get() = tempCacheBytes + projectDraftBytes + renderedOutputsBytes

    val tempFilesCountLabel: String
        get() = VideoMetadataExtractor.formatFileSize(tempCacheBytes)
}

/**
 * Tracks and safely cleans temporary working files (preview cache, remux/export staging,
 * intermediate PCM/MP4 temp files) stored on mobile internal storage without touching
 * completed rendered history or saved project records.
 */
object MobileTempStorageManager {

    private const val ENHANCED_EXPORTS_DIR = "enhanced_exports"
    private const val ENHANCED_HISTORY_DIR = "enhanced_history"

    suspend fun inspect(context: Context): MobileTempStorageStats = withContext(Dispatchers.IO) {
        val cacheBytes = directorySizeBytes(context.cacheDir)
        val stagingBytes = directorySizeBytes(File(context.filesDir, ENHANCED_EXPORTS_DIR))
        val projectBytes = directorySizeBytes(File(context.filesDir, ProjectHistoryStore.PROJECT_DIR_NAME))
        val historyBytes = directorySizeBytes(File(context.filesDir, ENHANCED_HISTORY_DIR))
        val freeBytes = runCatching {
            val stat = StatFs(context.filesDir.absolutePath)
            stat.availableBytes
        }.getOrDefault(0L)

        MobileTempStorageStats(
            tempCacheBytes = cacheBytes + stagingBytes,
            projectDraftBytes = projectBytes,
            renderedOutputsBytes = historyBytes,
            availableDeviceBytes = freeBytes,
            storageRootLabel = "App Storage • /${ProjectHistoryStore.PROJECT_DIR_NAME} & /cache"
        )
    }

    /**
     * Deletes disposable temp/cache files and intermediate staging artifacts while preserving
     * finished exports and saved project history JSON records.
     */
    suspend fun clearTempData(
        context: Context,
        skipActiveExportFiles: Boolean = false
    ): Long = withContext(Dispatchers.IO) {
        var reclaimedBytes = 0L

        reclaimedBytes += clearDirectoryContents(context.cacheDir)

        if (!skipActiveExportFiles) {
            val exportsDir = File(context.filesDir, ENHANCED_EXPORTS_DIR)
            if (exportsDir.exists()) {
                exportsDir.listFiles()?.forEach { file ->
                    if (isTempArtifact(file.name)) {
                        val size = directorySizeBytes(file)
                        if (runCatching { file.deleteRecursively() }.getOrDefault(false)) {
                            reclaimedBytes += size
                        }
                    }
                }
            }
        }

        val projectDir = File(context.filesDir, ProjectHistoryStore.PROJECT_DIR_NAME)
        if (projectDir.exists()) {
            projectDir.listFiles()?.forEach { file ->
                if (file.name.startsWith("draft_") || file.name.endsWith(".tmp")) {
                    val size = directorySizeBytes(file)
                    if (runCatching { file.deleteRecursively() }.getOrDefault(false)) {
                        reclaimedBytes += size
                    }
                }
            }
        }

        reclaimedBytes
    }

    internal fun isTempArtifact(fileName: String): Boolean {
        val lower = fileName.lowercase()
        return lower.contains("_stage1") ||
            lower.endsWith("_pcm.raw") ||
            lower.endsWith(".tmp") ||
            lower.endsWith(".part")
    }

    private fun directorySizeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length().coerceAtLeast(0L)
        var total = 0L
        file.walkTopDown().forEach { entry ->
            if (entry.isFile) {
                total += entry.length().coerceAtLeast(0L)
            }
        }
        return total
    }

    private fun clearDirectoryContents(dir: File): Long {
        if (!dir.exists()) return 0L
        var reclaimed = 0L
        dir.listFiles()?.forEach { child ->
            val size = directorySizeBytes(child)
            if (runCatching { child.deleteRecursively() }.getOrDefault(false)) {
                reclaimed += size
            }
        }
        return reclaimed
    }
}
