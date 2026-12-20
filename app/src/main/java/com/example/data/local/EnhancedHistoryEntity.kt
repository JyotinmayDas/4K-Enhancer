package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.model.TargetResolution

/**
 * Local Room entity persisting each recently enhanced video along with its
 * original source URI/path, processed local MP4 file path, and optional Gallery export path.
 */
@Entity(tableName = "enhanced_video_history")
data class EnhancedHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val originalUriString: String,
    val originalDisplayPath: String,
    val originalFormat: String,
    val originalWidth: Int,
    val originalHeight: Int,
    val originalFileSizeBytes: Long,
    val processedFilePath: String,
    val gallerySavedPath: String? = null,
    val targetResolutionName: String,
    val outputWidth: Int,
    val outputHeight: Int,
    val outputFileSizeBytes: Long,
    val durationMs: Long,
    val processingTimeMs: Long,
    val filterSummary: String,
    val exportQualityName: String,
    val createdAtEpochMs: Long = System.currentTimeMillis()
) {
    val targetResolution: TargetResolution
        get() = TargetResolution.entries.firstOrNull { it.name == targetResolutionName }
            ?: TargetResolution.RES_4K

    val originalResolutionText: String
        get() = "$originalWidth × $originalHeight"

    val outputResolutionText: String
        get() = "$outputWidth × $outputHeight"
}
