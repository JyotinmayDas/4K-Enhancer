package com.example.engine

import android.content.Context
import android.os.StatFs
import com.example.data.local.ProjectHistoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class StorageCategoryId {
    PREVIEW_CACHE,
    TEMP_EXPORTS,
    PROJECT_DRAFTS,
    CUSTOM_LUTS,
    RENDERED_EXPORTS
}

data class StorageCategoryBreakdown(
    val id: StorageCategoryId,
    val title: String,
    val subtitle: String,
    val bytes: Long,
    val fileCount: Int,
    val isCleanable: Boolean
) {
    fun shareOf(totalBytes: Long): Float {
        if (totalBytes <= 0L || bytes <= 0L) return 0f
        return (bytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
    }
}

data class MobileTempStorageStats(
    val tempCacheBytes: Long = 0L,
    val previewCacheBytes: Long = 0L,
    val previewCacheFileCount: Int = 0,
    val tempExportBytes: Long = 0L,
    val tempExportFileCount: Int = 0,
    val projectDraftBytes: Long = 0L,
    val projectDraftFileCount: Int = 0,
    val customLutBytes: Long = 0L,
    val customLutFileCount: Int = 0,
    val renderedOutputsBytes: Long = 0L,
    val renderedOutputsFileCount: Int = 0,
    val availableDeviceBytes: Long = 0L,
    val totalDeviceBytes: Long = 0L,
    val storageRootLabel: String = "Internal App Storage"
) {
    val reclaimableBytes: Long
        get() = previewCacheBytes + tempExportBytes

    val reclaimableFileCount: Int
        get() = previewCacheFileCount + tempExportFileCount

    val totalAppBytes: Long
        get() = previewCacheBytes + tempExportBytes + projectDraftBytes + customLutBytes + renderedOutputsBytes

    val deviceUsedRatio: Float
        get() {
            if (totalDeviceBytes <= 0L) return 0f
            return ((totalDeviceBytes - availableDeviceBytes).coerceAtLeast(0L).toDouble() /
                totalDeviceBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        }

    val tempFilesCountLabel: String
        get() = VideoMetadataExtractor.formatFileSize(reclaimableBytes)

    val categories: List<StorageCategoryBreakdown>
        get() = buildList {
            add(
                StorageCategoryBreakdown(
                    id = StorageCategoryId.PREVIEW_CACHE,
                    title = "Preview & App Cache",
                    subtitle = "Frame previews, thumbnails & temp buffers",
                    bytes = previewCacheBytes,
                    fileCount = previewCacheFileCount,
                    isCleanable = true
                )
            )
            add(
                StorageCategoryBreakdown(
                    id = StorageCategoryId.TEMP_EXPORTS,
                    title = "Temporary Export Files",
                    subtitle = "Intermediate staging MP4/PCM & .tmp files",
                    bytes = tempExportBytes,
                    fileCount = tempExportFileCount,
                    isCleanable = true
                )
            )
            add(
                StorageCategoryBreakdown(
                    id = StorageCategoryId.PROJECT_DRAFTS,
                    title = "Project Drafts",
                    subtitle = "Saved edits & resume metadata",
                    bytes = projectDraftBytes,
                    fileCount = projectDraftFileCount,
                    isCleanable = false
                )
            )
            if (customLutBytes > 0L || customLutFileCount > 0) {
                add(
                    StorageCategoryBreakdown(
                        id = StorageCategoryId.CUSTOM_LUTS,
                        title = "Imported .cube LUTs",
                        subtitle = "Saved 3D color grading tables",
                        bytes = customLutBytes,
                        fileCount = customLutFileCount,
                        isCleanable = false
                    )
                )
            }
            add(
                StorageCategoryBreakdown(
                    id = StorageCategoryId.RENDERED_EXPORTS,
                    title = "Rendered Exports",
                    subtitle = "Completed 2K/4K videos in history",
                    bytes = renderedOutputsBytes,
                    fileCount = renderedOutputsFileCount,
                    isCleanable = false
                )
            )
        }
}

/**
 * Tracks and safely cleans temporary working files (preview cache, remux/export staging,
 * intermediate PCM/MP4 temp files) stored on mobile internal storage without touching
 * completed rendered history, imported LUTs, or saved project records.
 */
object MobileTempStorageManager {

    private const val ENHANCED_EXPORTS_DIR = "enhanced_exports"
    private const val ENHANCED_HISTORY_DIR = "enhanced_history"
    private const val CUSTOM_LUTS_DIR = "custom_luts"

    private data class DirMetrics(val bytes: Long, val fileCount: Int)

    suspend fun inspect(context: Context): MobileTempStorageStats = withContext(Dispatchers.IO) {
        val (freeBytes, totalBytes) = runCatching {
            val stat = StatFs(context.filesDir.absolutePath)
            stat.availableBytes to stat.totalBytes
        }.getOrDefault(0L to 0L)

        inspectDirectories(
            cacheDir = context.cacheDir,
            exportsDir = File(context.filesDir, ENHANCED_EXPORTS_DIR),
            projectDir = File(context.filesDir, ProjectHistoryStore.PROJECT_DIR_NAME),
            historyDir = File(context.filesDir, ENHANCED_HISTORY_DIR),
            customLutsDir = File(context.filesDir, CUSTOM_LUTS_DIR),
            availableDeviceBytes = freeBytes,
            totalDeviceBytes = totalBytes
        )
    }

    internal fun inspectDirectories(
        cacheDir: File,
        exportsDir: File,
        projectDir: File,
        historyDir: File,
        customLutsDir: File,
        availableDeviceBytes: Long = 0L,
        totalDeviceBytes: Long = 0L
    ): MobileTempStorageStats {
        val cacheMetrics = measureDirectory(cacheDir)

        var tempExportBytes = 0L
        var tempExportFiles = 0
        var renderedBytes = 0L
        var renderedFiles = 0

        if (exportsDir.exists()) {
            exportsDir.walkTopDown().forEach { entry ->
                if (entry.isFile) {
                    val len = entry.length().coerceAtLeast(0L)
                    if (isTempArtifact(entry.name)) {
                        tempExportBytes += len
                        tempExportFiles++
                    } else {
                        renderedBytes += len
                        renderedFiles++
                    }
                }
            }
        }

        var draftBytes = 0L
        var draftFiles = 0
        if (projectDir.exists()) {
            projectDir.walkTopDown().forEach { entry ->
                if (entry.isFile) {
                    val len = entry.length().coerceAtLeast(0L)
                    if (isProjectTempArtifact(entry.name)) {
                        tempExportBytes += len
                        tempExportFiles++
                    } else {
                        draftBytes += len
                        draftFiles++
                    }
                }
            }
        }

        val historyMetrics = measureDirectory(historyDir)
        renderedBytes += historyMetrics.bytes
        renderedFiles += historyMetrics.fileCount

        val lutMetrics = measureDirectory(customLutsDir)

        return MobileTempStorageStats(
            tempCacheBytes = cacheMetrics.bytes + tempExportBytes,
            previewCacheBytes = cacheMetrics.bytes,
            previewCacheFileCount = cacheMetrics.fileCount,
            tempExportBytes = tempExportBytes,
            tempExportFileCount = tempExportFiles,
            projectDraftBytes = draftBytes,
            projectDraftFileCount = draftFiles,
            customLutBytes = lutMetrics.bytes,
            customLutFileCount = lutMetrics.fileCount,
            renderedOutputsBytes = renderedBytes,
            renderedOutputsFileCount = renderedFiles,
            availableDeviceBytes = availableDeviceBytes,
            totalDeviceBytes = totalDeviceBytes,
            storageRootLabel = "Internal App Storage"
        )
    }

    /**
     * Deletes disposable temp/cache files and intermediate staging artifacts while preserving
     * finished exports, imported .cube LUTs, and saved project history JSON records.
     */
    suspend fun clearTempData(
        context: Context,
        skipActiveExportFiles: Boolean = false
    ): Long = withContext(Dispatchers.IO) {
        clearTempDirectories(
            cacheDir = context.cacheDir,
            exportsDir = File(context.filesDir, ENHANCED_EXPORTS_DIR),
            projectDir = File(context.filesDir, ProjectHistoryStore.PROJECT_DIR_NAME),
            skipActiveExportFiles = skipActiveExportFiles
        )
    }

    internal fun clearTempDirectories(
        cacheDir: File,
        exportsDir: File,
        projectDir: File,
        skipActiveExportFiles: Boolean = false
    ): Long {
        var reclaimedBytes = 0L

        reclaimedBytes += clearDirectoryContents(cacheDir)

        if (!skipActiveExportFiles && exportsDir.exists()) {
            exportsDir.listFiles()?.forEach { file ->
                if (isTempArtifact(file.name)) {
                    val size = measureDirectory(file).bytes
                    if (runCatching { file.deleteRecursively() }.getOrDefault(false)) {
                        reclaimedBytes += size
                    }
                }
            }
        }

        if (projectDir.exists()) {
            projectDir.listFiles()?.forEach { file ->
                if (isProjectTempArtifact(file.name)) {
                    val size = measureDirectory(file).bytes
                    if (runCatching { file.deleteRecursively() }.getOrDefault(false)) {
                        reclaimedBytes += size
                    }
                }
            }
        }

        return reclaimedBytes
    }

    internal fun isTempArtifact(fileName: String): Boolean {
        val lower = fileName.lowercase()
        return lower.contains("_stage1") ||
            lower.contains("_audio_tmp") ||
            lower.endsWith("_pcm.raw") ||
            lower.endsWith(".tmp") ||
            lower.endsWith(".part")
    }

    internal fun isProjectTempArtifact(fileName: String): Boolean {
        val lower = fileName.lowercase()
        return lower.startsWith("draft_") || lower.endsWith(".tmp") || lower.endsWith(".part")
    }

    private fun measureDirectory(file: File): DirMetrics {
        if (!file.exists()) return DirMetrics(0L, 0)
        if (file.isFile) return DirMetrics(file.length().coerceAtLeast(0L), 1)
        var totalBytes = 0L
        var fileCount = 0
        file.walkTopDown().forEach { entry ->
            if (entry.isFile) {
                totalBytes += entry.length().coerceAtLeast(0L)
                fileCount++
            }
        }
        return DirMetrics(totalBytes, fileCount)
    }

    private fun clearDirectoryContents(dir: File): Long {
        if (!dir.exists()) return 0L
        var reclaimed = 0L
        dir.listFiles()?.forEach { child ->
            val size = measureDirectory(child).bytes
            if (runCatching { child.deleteRecursively() }.getOrDefault(false)) {
                reclaimed += size
            }
        }
        return reclaimed
    }
}
