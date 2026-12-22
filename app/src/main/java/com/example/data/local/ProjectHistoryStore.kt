package com.example.data.local

import android.content.Context
import android.net.Uri
import com.example.model.CinemaLutPreset
import com.example.model.EnhancementConfig
import com.example.model.ExportFrameRate
import com.example.model.OfflineHardwareMode
import com.example.model.TargetResolution
import com.example.model.TrimRange
import com.example.model.VideoMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

enum class ProjectStatus(val label: String) {
    DRAFT("Draft"),
    EXPORTING("Rendering"),
    COMPLETED("Rendered")
}

/**
 * Persistent project record stored on internal mobile storage so users can resume
 * editing drafts, inspect stored temp/draft data, and track past exports.
 */
data class SavedProjectRecord(
    val id: String,
    val title: String,
    val sourceUriString: String,
    val originalFormat: String,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val hasAudio: Boolean,
    val targetResolutionName: String = TargetResolution.RES_4K.name,
    val hardwareModeName: String = OfflineHardwareMode.GPU.name,
    val targetFps: Int = ExportFrameRate.FPS_30.fps,
    val frameInterpolationModeName: String = com.example.model.FrameInterpolationMode.OPTICAL_FLOW.name,
    val cinemaLutName: String = CinemaLutPreset.NONE.name,
    val strength: Float = 0.75f,
    val denoiseAmount: Float = 0.30f,
    val temporalDenoiseAmount: Float = 0f,
    val temporalDenoisePreviewEnabled: Boolean = true,
    val sharpenAmount: Float = 0.55f,
    val contrastDelta: Float = 0.08f,
    val saturationDelta: Float = 0.10f,
    val brightnessDelta: Float = 0.02f,
    val warmthDelta: Float = 0f,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long? = null,
    val playbackSpeed: Float = 1.0f,
    val status: ProjectStatus = ProjectStatus.DRAFT,
    val outputFilePath: String? = null,
    val tempStoragePath: String? = null,
    val tempBytes: Long = 0L,
    val lastEditedEpochMs: Long = System.currentTimeMillis()
) {
    val targetResolution: TargetResolution
        get() = TargetResolution.entries.firstOrNull { it.name == targetResolutionName }
            ?: TargetResolution.RES_4K

    val hardwareMode: OfflineHardwareMode
        get() = OfflineHardwareMode.entries.firstOrNull { it.name == hardwareModeName }
            ?: OfflineHardwareMode.GPU

    val targetFrameRate: ExportFrameRate
        get() = ExportFrameRate.entries.firstOrNull { it.fps == targetFps }
            ?: ExportFrameRate.FPS_30

    val frameInterpolationMode: com.example.model.FrameInterpolationMode
        get() = com.example.model.FrameInterpolationMode.entries.firstOrNull {
            it.name == frameInterpolationModeName
        } ?: com.example.model.FrameInterpolationMode.OPTICAL_FLOW

    val cinemaLut: CinemaLutPreset
        get() = CinemaLutPreset.entries.firstOrNull { it.name == cinemaLutName }
            ?: CinemaLutPreset.NONE

    val resolutionText: String
        get() = "$width × $height"

    fun applyToConfig(base: EnhancementConfig): EnhancementConfig {
        return base.copy(
            strength = strength.coerceIn(0f, 1f),
            denoiseAmount = denoiseAmount.coerceIn(0f, 1f),
            temporalDenoiseAmount = temporalDenoiseAmount.coerceIn(0f, 1f),
            temporalDenoisePreviewEnabled = temporalDenoisePreviewEnabled,
            sharpenAmount = sharpenAmount.coerceIn(0f, 1f),
            contrastDelta = contrastDelta.coerceIn(-0.35f, 0.45f),
            saturationDelta = saturationDelta.coerceIn(-0.50f, 0.50f),
            brightnessDelta = brightnessDelta.coerceIn(-0.30f, 0.30f),
            warmthDelta = warmthDelta.coerceIn(-0.30f, 0.30f),
            cinemaLut = cinemaLut,
            hardwareMode = hardwareMode,
            targetFrameRate = targetFrameRate,
            frameInterpolationMode = frameInterpolationMode,
            trimRange = TrimRange(startMs = trimStartMs.coerceAtLeast(0L), endMs = trimEndMs),
            playbackSpeed = playbackSpeed.coerceIn(0.25f, 4.0f)
        )
    }

    fun toVideoMetadata(): VideoMetadata = VideoMetadata(
        uri = Uri.parse(sourceUriString),
        displayName = title,
        formatLabel = originalFormat,
        mimeType = when (originalFormat.lowercase()) {
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            else -> "video/mp4"
        },
        rawWidth = width.coerceAtLeast(2),
        rawHeight = height.coerceAtLeast(2),
        rotationDegrees = 0,
        durationMs = durationMs.coerceAtLeast(0L),
        fileSizeBytes = fileSizeBytes.coerceAtLeast(0L),
        bitrateBps = 0L,
        hasAudio = hasAudio
    )

    companion object {
        fun stableIdForUri(uriString: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(uriString.toByteArray(Charsets.UTF_8))
            return digest.take(8).joinToString("") { "%02x".format(it) }
        }

        fun fromSourceAndConfig(
            source: VideoMetadata,
            config: EnhancementConfig,
            target: TargetResolution = TargetResolution.RES_4K,
            status: ProjectStatus = ProjectStatus.DRAFT,
            outputFilePath: String? = null,
            tempStoragePath: String? = null,
            tempBytes: Long = 0L
        ): SavedProjectRecord {
            val uriStr = source.uri.toString()
            return SavedProjectRecord(
                id = stableIdForUri(uriStr),
                title = config.metadataEdit.title.trim().ifBlank { source.displayName },
                sourceUriString = uriStr,
                originalFormat = source.formatLabel,
                width = source.displayWidth,
                height = source.displayHeight,
                durationMs = source.durationMs,
                fileSizeBytes = source.fileSizeBytes,
                hasAudio = source.hasAudio,
                targetResolutionName = target.name,
                hardwareModeName = config.hardwareMode.name,
                targetFps = config.targetFrameRate.fps,
                frameInterpolationModeName = config.frameInterpolationMode.name,
                cinemaLutName = config.cinemaLut.name,
                strength = config.strength,
                denoiseAmount = config.denoiseAmount,
                temporalDenoiseAmount = config.temporalDenoiseAmount,
                temporalDenoisePreviewEnabled = config.temporalDenoisePreviewEnabled,
                sharpenAmount = config.sharpenAmount,
                contrastDelta = config.contrastDelta,
                saturationDelta = config.saturationDelta,
                brightnessDelta = config.brightnessDelta,
                warmthDelta = config.warmthDelta,
                trimStartMs = config.trimRange.startMs,
                trimEndMs = config.trimRange.endMs,
                playbackSpeed = config.playbackSpeed,
                status = status,
                outputFilePath = outputFilePath,
                tempStoragePath = tempStoragePath,
                tempBytes = tempBytes,
                lastEditedEpochMs = System.currentTimeMillis()
            )
        }
    }
}

/**
 * Lightweight JSON store writing project history records and per-project temp metadata
 * directly to internal mobile storage (`filesDir/project_history/projects.json`).
 */
class ProjectHistoryStore(private val context: Context) {

    private val storeDir: File
        get() = File(context.filesDir, PROJECT_DIR_NAME).apply { mkdirs() }

    private val jsonFile: File
        get() = File(storeDir, PROJECTS_FILE_NAME)

    val projectsFolderPath: String
        get() = storeDir.absolutePath

    @Synchronized
    fun loadAll(): List<SavedProjectRecord> {
        val file = jsonFile
        if (!file.exists() || file.length() == 0L) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText(Charsets.UTF_8))
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    fromJson(obj)?.let(::add)
                }
            }.sortedByDescending { it.lastEditedEpochMs }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun upsert(record: SavedProjectRecord): List<SavedProjectRecord> {
        val existing = loadAll().filterNot { it.id == record.id }
        val updated = (listOf(record) + existing).take(MAX_SAVED_PROJECTS)
        persist(updated)
        return updated
    }

    @Synchronized
    fun delete(projectId: String): List<SavedProjectRecord> {
        val updated = loadAll().filterNot { it.id == projectId }
        val projectTempDir = File(storeDir, "draft_$projectId")
        if (projectTempDir.exists()) {
            runCatching { projectTempDir.deleteRecursively() }
        }
        persist(updated)
        return updated
    }

    @Synchronized
    fun clearAll(): List<SavedProjectRecord> {
        runCatching {
            storeDir.listFiles()?.forEach { child ->
                if (child.name.startsWith("draft_")) {
                    child.deleteRecursively()
                }
            }
            if (jsonFile.exists()) jsonFile.delete()
        }
        return emptyList()
    }

    suspend fun upsertAsync(record: SavedProjectRecord): List<SavedProjectRecord> =
        withContext(Dispatchers.IO) { upsert(record) }

    suspend fun deleteAsync(projectId: String): List<SavedProjectRecord> =
        withContext(Dispatchers.IO) { delete(projectId) }

    suspend fun clearAllAsync(): List<SavedProjectRecord> =
        withContext(Dispatchers.IO) { clearAll() }

    fun ensureTempDirForProject(projectId: String): File =
        File(storeDir, "draft_$projectId").apply { mkdirs() }

    fun isSourceUriReadable(uriString: String): Boolean = runCatching {
        val uri = Uri.parse(uriString)
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)

    private fun persist(records: List<SavedProjectRecord>) {
        runCatching {
            val array = JSONArray()
            records.forEach { array.put(toJson(it)) }
            val tempFile = File(storeDir, "$PROJECTS_FILE_NAME.tmp")
            tempFile.writeText(array.toString(), Charsets.UTF_8)
            if (!tempFile.renameTo(jsonFile)) {
                jsonFile.writeText(array.toString(), Charsets.UTF_8)
                tempFile.delete()
            }
        }
    }

    internal fun toJson(record: SavedProjectRecord): JSONObject = JSONObject().apply {
        put("id", record.id)
        put("title", record.title)
        put("sourceUriString", record.sourceUriString)
        put("originalFormat", record.originalFormat)
        put("width", record.width)
        put("height", record.height)
        put("durationMs", record.durationMs)
        put("fileSizeBytes", record.fileSizeBytes)
        put("hasAudio", record.hasAudio)
        put("targetResolutionName", record.targetResolutionName)
        put("hardwareModeName", record.hardwareModeName)
        put("targetFps", record.targetFps)
        put("frameInterpolationModeName", record.frameInterpolationModeName)
        put("cinemaLutName", record.cinemaLutName)
        put("strength", record.strength.toDouble())
        put("denoiseAmount", record.denoiseAmount.toDouble())
        put("temporalDenoiseAmount", record.temporalDenoiseAmount.toDouble())
        put("temporalDenoisePreviewEnabled", record.temporalDenoisePreviewEnabled)
        put("sharpenAmount", record.sharpenAmount.toDouble())
        put("contrastDelta", record.contrastDelta.toDouble())
        put("saturationDelta", record.saturationDelta.toDouble())
        put("brightnessDelta", record.brightnessDelta.toDouble())
        put("warmthDelta", record.warmthDelta.toDouble())
        put("trimStartMs", record.trimStartMs)
        if (record.trimEndMs != null) {
            put("trimEndMs", record.trimEndMs)
        }
        put("playbackSpeed", record.playbackSpeed.toDouble())
        put("status", record.status.name)
        if (record.outputFilePath != null) {
            put("outputFilePath", record.outputFilePath)
        }
        if (record.tempStoragePath != null) {
            put("tempStoragePath", record.tempStoragePath)
        }
        put("tempBytes", record.tempBytes)
        put("lastEditedEpochMs", record.lastEditedEpochMs)
    }

    internal fun fromJson(obj: JSONObject): SavedProjectRecord? {
        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
        val uri = obj.optString("sourceUriString").takeIf { it.isNotBlank() } ?: return null
        val statusName = obj.optString("status", ProjectStatus.DRAFT.name)
        val status = ProjectStatus.entries.firstOrNull { it.name == statusName } ?: ProjectStatus.DRAFT
        return SavedProjectRecord(
            id = id,
            title = obj.optString("title", "Untitled Project"),
            sourceUriString = uri,
            originalFormat = obj.optString("originalFormat", "MP4"),
            width = obj.optInt("width", 1920),
            height = obj.optInt("height", 1080),
            durationMs = obj.optLong("durationMs", 0L),
            fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
            hasAudio = obj.optBoolean("hasAudio", true),
            targetResolutionName = obj.optString("targetResolutionName", TargetResolution.RES_4K.name),
            hardwareModeName = obj.optString("hardwareModeName", OfflineHardwareMode.GPU.name),
            targetFps = obj.optInt("targetFps", ExportFrameRate.FPS_30.fps),
            frameInterpolationModeName = obj.optString(
                "frameInterpolationModeName",
                com.example.model.FrameInterpolationMode.OPTICAL_FLOW.name
            ),
            cinemaLutName = obj.optString("cinemaLutName", CinemaLutPreset.NONE.name),
            strength = obj.optDouble("strength", 0.75).toFloat(),
            denoiseAmount = obj.optDouble("denoiseAmount", 0.30).toFloat(),
            temporalDenoiseAmount = obj.optDouble("temporalDenoiseAmount", 0.0).toFloat(),
            temporalDenoisePreviewEnabled = obj.optBoolean("temporalDenoisePreviewEnabled", true),
            sharpenAmount = obj.optDouble("sharpenAmount", 0.55).toFloat(),
            contrastDelta = obj.optDouble("contrastDelta", 0.08).toFloat(),
            saturationDelta = obj.optDouble("saturationDelta", 0.10).toFloat(),
            brightnessDelta = obj.optDouble("brightnessDelta", 0.02).toFloat(),
            warmthDelta = obj.optDouble("warmthDelta", 0.0).toFloat(),
            trimStartMs = obj.optLong("trimStartMs", 0L),
            trimEndMs = if (obj.has("trimEndMs") && !obj.isNull("trimEndMs")) obj.optLong("trimEndMs") else null,
            playbackSpeed = obj.optDouble("playbackSpeed", 1.0).toFloat(),
            status = status,
            outputFilePath = obj.optString("outputFilePath").takeIf { it.isNotBlank() },
            tempStoragePath = obj.optString("tempStoragePath").takeIf { it.isNotBlank() },
            tempBytes = obj.optLong("tempBytes", 0L),
            lastEditedEpochMs = obj.optLong("lastEditedEpochMs", System.currentTimeMillis())
        )
    }

    companion object {
        const val PROJECT_DIR_NAME = "project_history"
        private const val PROJECTS_FILE_NAME = "projects.json"
        private const val MAX_SAVED_PROJECTS = 30
    }
}
