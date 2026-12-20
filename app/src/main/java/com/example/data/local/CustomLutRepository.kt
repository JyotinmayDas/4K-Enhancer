package com.example.data.local

import android.content.Context
import com.example.model.CustomCinemaLutPreset
import com.example.model.CustomLutCodec

/**
 * Local device repository persisting user-created 3D LUT presets in SharedPreferences JSON.
 */
class CustomLutRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadAll(): List<CustomCinemaLutPreset> {
        val raw = prefs.getString(KEY_CUSTOM_LUTS_JSON, null) ?: return emptyList()
        return CustomLutCodec.decodeList(raw)
    }

    fun saveAll(presets: List<CustomCinemaLutPreset>) {
        val encoded = CustomLutCodec.encodeList(presets)
        prefs.edit().putString(KEY_CUSTOM_LUTS_JSON, encoded).apply()
    }

    companion object {
        private const val PREFS_NAME = "ultra_enhance_custom_luts"
        private const val KEY_CUSTOM_LUTS_JSON = "custom_luts_json_v1"
    }
}
