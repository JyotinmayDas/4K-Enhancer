package com.example.data.local

import android.content.Context
import com.example.model.CubeLut3D
import com.example.model.CubeLutRegistry
import com.example.model.CustomCinemaLutPreset
import com.example.model.CustomLutCodec
import java.io.File
import java.util.Locale

/**
 * Local device repository persisting user-created parametric LUT presets in SharedPreferences JSON
 * and imported `.cube` 3D LUT files under `filesDir/custom_luts/`.
 */
class CustomLutRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cubeDir: File = File(appContext.filesDir, CUBE_DIR_NAME).apply { mkdirs() }

    fun loadAll(): List<CustomCinemaLutPreset> {
        val raw = prefs.getString(KEY_CUSTOM_LUTS_JSON, null) ?: return emptyList()
        val decoded = CustomLutCodec.decodeList(raw)
        // Filter out orphaned .cube entries whose backing file no longer exists on disk
        return decoded.filter { preset ->
            val path = preset.cubeFilePath
            if (path.isNullOrBlank()) {
                true
            } else {
                File(path).exists()
            }
        }
    }

    fun saveAll(presets: List<CustomCinemaLutPreset>) {
        val encoded = CustomLutCodec.encodeList(presets)
        prefs.edit().putString(KEY_CUSTOM_LUTS_JSON, encoded).apply()
    }

    /**
     * Persists a parsed [CubeLut3D] as a clean normalized `.cube` file under `filesDir/custom_luts/`
     * so even 65³ files stay compact (capped at 33³) and fast to reload across restarts.
     */
    fun saveCubeFile(id: String, lut: CubeLut3D): String {
        if (!cubeDir.exists()) cubeDir.mkdirs()
        val safeId = id.replace(SAFE_ID_REGEX, "_")
        val outFile = File(cubeDir, "$safeId.cube")
        val tmpFile = File(cubeDir, "$safeId.cube.tmp")

        tmpFile.bufferedWriter(Charsets.UTF_8).use { writer ->
            val safeTitle = lut.title.replace("\"", "").replace("\n", " ").trim()
            if (safeTitle.isNotEmpty()) {
                writer.write("TITLE \"$safeTitle\"\n")
            }
            writer.write("LUT_3D_SIZE ${lut.size}\n")
            writer.write(
                String.format(
                    Locale.US,
                    "DOMAIN_MIN %.5f %.5f %.5f\n",
                    lut.domainMin[0],
                    lut.domainMin[1],
                    lut.domainMin[2]
                )
            )
            writer.write(
                String.format(
                    Locale.US,
                    "DOMAIN_MAX %.5f %.5f %.5f\n",
                    lut.domainMax[0],
                    lut.domainMax[1],
                    lut.domainMax[2]
                )
            )
            val table = lut.rgbTable
            var i = 0
            while (i < table.size) {
                writer.write(
                    String.format(
                        Locale.US,
                        "%.5f %.5f %.5f\n",
                        table[i],
                        table[i + 1],
                        table[i + 2]
                    )
                )
                i += 3
            }
        }
        if (outFile.exists()) outFile.delete()
        if (!tmpFile.renameTo(outFile)) {
            tmpFile.copyTo(outFile, overwrite = true)
            tmpFile.delete()
        }
        CubeLutRegistry.put(outFile.absolutePath, lut)
        return outFile.absolutePath
    }

    fun deleteCubeFile(filePath: String?) {
        if (filePath.isNullOrBlank()) return
        CubeLutRegistry.remove(filePath)
        runCatching {
            val file = File(filePath)
            if (file.exists()) file.delete()
        }
    }

    companion object {
        private const val PREFS_NAME = "ultra_enhance_custom_luts"
        private const val KEY_CUSTOM_LUTS_JSON = "custom_luts_json_v1"
        private const val CUBE_DIR_NAME = "custom_luts"
        private val SAFE_ID_REGEX = Regex("[^a-zA-Z0-9_-]")
    }
}
