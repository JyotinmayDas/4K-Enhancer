package com.example.model

import java.util.Locale

/**
 * Dependency-free JSON serializer & parser for personalized [CustomCinemaLutPreset] lists.
 * Works identically on Android devices and pure-JVM unit tests.
 */
object CustomLutCodec {

    fun encodeList(presets: List<CustomCinemaLutPreset>): String {
        val sb = StringBuilder()
        sb.append('[')
        presets.forEachIndexed { index, preset ->
            if (index > 0) sb.append(',')
            encodePreset(sb, preset)
        }
        sb.append(']')
        return sb.toString()
    }

    fun decodeList(json: String): List<CustomCinemaLutPreset> {
        val trimmed = json.trim()
        if (trimmed.isEmpty() || trimmed == "[]") return emptyList()
        return runCatching {
            val reader = JsonReader(trimmed)
            reader.readPresetArray()
        }.getOrDefault(emptyList())
    }

    private fun encodePreset(sb: StringBuilder, preset: CustomCinemaLutPreset) {
        val p = preset.params
        sb.append('{')
        appendKeyString(sb, "id", preset.id); sb.append(',')
        appendKeyString(sb, "name", preset.name); sb.append(',')
        appendKeyString(sb, "tagline", preset.tagline); sb.append(',')
        appendKeyLong(sb, "createdAtMs", preset.createdAtMs); sb.append(',')
        appendKeyFloatArray(sb, "row0", p.row0); sb.append(',')
        appendKeyFloatArray(sb, "row1", p.row1); sb.append(',')
        appendKeyFloatArray(sb, "row2", p.row2); sb.append(',')
        appendKeyFloatArray(sb, "shadowTint", p.shadowTint); sb.append(',')
        appendKeyFloatArray(sb, "highlightTint", p.highlightTint); sb.append(',')
        appendKeyFloat(sb, "fadeLift", p.fadeLift); sb.append(',')
        appendKeyFloat(sb, "sCurveStrength", p.sCurveStrength); sb.append(',')
        appendKeyFloat(sb, "lutSaturation", p.lutSaturation); sb.append(',')
        appendKeyLongList(sb, "swatchColors", p.swatchColors); sb.append(',')
        appendKeyFloatArray(sb, "toneCurve", p.toneCurve); sb.append(',')
        appendKeyFloatArray(sb, "saturationCurve", p.saturationCurve)
        if (!preset.cubeFilePath.isNullOrBlank()) {
            sb.append(',')
            appendKeyString(sb, "cubeFilePath", preset.cubeFilePath)
            sb.append(',')
            appendKeyLong(sb, "cubeSize", preset.cubeSize.toLong())
        }
        sb.append('}')
    }

    private fun appendEscapedString(sb: StringBuilder, value: String) {
        sb.append('"')
        value.forEach { ch ->
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
    }

    private fun appendKeyString(sb: StringBuilder, key: String, value: String) {
        appendEscapedString(sb, key); sb.append(':'); appendEscapedString(sb, value)
    }

    private fun appendKeyLong(sb: StringBuilder, key: String, value: Long) {
        appendEscapedString(sb, key); sb.append(':').append(value)
    }

    private fun appendKeyFloat(sb: StringBuilder, key: String, value: Float) {
        appendEscapedString(sb, key)
        sb.append(':')
        sb.append(String.format(Locale.US, "%.5f", value))
    }

    private fun appendKeyFloatArray(sb: StringBuilder, key: String, values: FloatArray) {
        appendEscapedString(sb, key)
        sb.append(":[")
        values.forEachIndexed { idx, v ->
            if (idx > 0) sb.append(',')
            sb.append(String.format(Locale.US, "%.5f", v))
        }
        sb.append(']')
    }

    private fun appendKeyLongList(sb: StringBuilder, key: String, values: List<Long>) {
        appendEscapedString(sb, key)
        sb.append(":[")
        values.forEachIndexed { idx, v ->
            if (idx > 0) sb.append(',')
            sb.append(v)
        }
        sb.append(']')
    }

    private class JsonReader(private val s: String) {
        private var pos = 0

        fun readPresetArray(): List<CustomCinemaLutPreset> {
            skipWs()
            expect('[')
            val list = mutableListOf<CustomCinemaLutPreset>()
            skipWs()
            if (peek() == ']') {
                pos++
                return list
            }
            while (pos < s.length) {
                list.add(readPresetObject())
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        break
                    }
                    else -> break
                }
            }
            return list
        }

        private fun readPresetObject(): CustomCinemaLutPreset {
            skipWs()
            expect('{')
            var id = ""
            var name = "Custom LUT"
            var tagline = "Custom 3D LUT"
            var createdAtMs = 0L
            var row0 = floatArrayOf(1f, 0f, 0f)
            var row1 = floatArrayOf(0f, 1f, 0f)
            var row2 = floatArrayOf(0f, 0f, 1f)
            var shadowTint = floatArrayOf(0f, 0f, 0f)
            var highlightTint = floatArrayOf(0f, 0f, 0f)
            var fadeLift = 0f
            var sCurve = 0f
            var lutSat = 1f
            var swatches = listOf(0xFF283747L, 0xFF00D2E6L, 0xFFB8F1EDL)
            var toneCurve = CinemaLutParams.IDENTITY_TONE_CURVE.copyOf()
            var satCurve = CinemaLutParams.IDENTITY_SAT_CURVE.copyOf()
            var cubeFilePath: String? = null
            var cubeSize = 0

            skipWs()
            if (peek() != '}') {
                while (pos < s.length) {
                    val key = readString()
                    skipWs()
                    expect(':')
                    when (key) {
                        "id" -> id = readString()
                        "name" -> name = readString()
                        "tagline" -> tagline = readString()
                        "createdAtMs" -> createdAtMs = readNumber().toLong()
                        "row0" -> row0 = readFloatArray(3, row0)
                        "row1" -> row1 = readFloatArray(3, row1)
                        "row2" -> row2 = readFloatArray(3, row2)
                        "shadowTint" -> shadowTint = readFloatArray(3, shadowTint)
                        "highlightTint" -> highlightTint = readFloatArray(3, highlightTint)
                        "fadeLift" -> fadeLift = readNumber().toFloat()
                        "sCurveStrength" -> sCurve = readNumber().toFloat()
                        "lutSaturation" -> lutSat = readNumber().toFloat()
                        "swatchColors" -> swatches = readLongList()
                        "toneCurve" -> toneCurve = readFloatArray(5, toneCurve)
                        "saturationCurve" -> satCurve = readFloatArray(5, satCurve)
                        "cubeFilePath" -> cubeFilePath = readString().ifBlank { null }
                        "cubeSize" -> cubeSize = readNumber().toInt()
                        else -> skipValue()
                    }
                    skipWs()
                    when (peek()) {
                        ',' -> pos++
                        '}' -> {
                            pos++
                            break
                        }
                        else -> break
                    }
                }
            } else {
                pos++
            }

            val params = CinemaLutParams(
                row0 = row0,
                row1 = row1,
                row2 = row2,
                shadowTint = shadowTint,
                highlightTint = highlightTint,
                fadeLift = fadeLift,
                sCurveStrength = sCurve,
                lutSaturation = lutSat,
                swatchColors = if (swatches.size >= 3) swatches else listOf(0xFF283747L, 0xFF00D2E6L, 0xFFB8F1EDL),
                toneCurve = toneCurve,
                saturationCurve = satCurve
            )
            return CustomCinemaLutPreset(
                id = id.ifBlank { "custom_${createdAtMs}" },
                name = name.ifBlank { "Custom LUT" },
                tagline = tagline.ifBlank { "Custom 3D LUT" },
                params = params,
                createdAtMs = createdAtMs,
                cubeFilePath = cubeFilePath,
                cubeSize = cubeSize
            )
        }

        private fun readFloatArray(expectedSize: Int, fallback: FloatArray): FloatArray {
            skipWs()
            expect('[')
            val vals = mutableListOf<Float>()
            skipWs()
            if (peek() != ']') {
                while (pos < s.length) {
                    vals.add(readNumber().toFloat())
                    skipWs()
                    when (peek()) {
                        ',' -> pos++
                        ']' -> {
                            pos++
                            break
                        }
                        else -> break
                    }
                }
            } else {
                pos++
            }
            return if (vals.size == expectedSize) vals.toFloatArray() else fallback
        }

        private fun readLongList(): List<Long> {
            skipWs()
            expect('[')
            val vals = mutableListOf<Long>()
            skipWs()
            if (peek() != ']') {
                while (pos < s.length) {
                    vals.add(readNumber().toLong())
                    skipWs()
                    when (peek()) {
                        ',' -> pos++
                        ']' -> {
                            pos++
                            break
                        }
                        else -> break
                    }
                }
            } else {
                pos++
            }
            return vals
        }

        private fun readString(): String {
            skipWs()
            expect('"')
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) break
                        val esc = s[pos++]
                        when (esc) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun readNumber(): Double {
            skipWs()
            val start = pos
            while (pos < s.length) {
                val c = s[pos]
                if (c in '0'..'9' || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++
                } else break
            }
            return s.substring(start, pos).toDoubleOrNull() ?: 0.0
        }

        private fun skipValue() {
            skipWs()
            when (peek()) {
                '"' -> readString()
                '{' -> {
                    pos++
                    var depth = 1
                    while (pos < s.length && depth > 0) {
                        when (s[pos++]) {
                            '"' -> {
                                pos--
                                readString()
                            }
                            '{' -> depth++
                            '}' -> depth--
                        }
                    }
                }
                '[' -> {
                    pos++
                    var depth = 1
                    while (pos < s.length && depth > 0) {
                        when (s[pos++]) {
                            '"' -> {
                                pos--
                                readString()
                            }
                            '[' -> depth++
                            ']' -> depth--
                        }
                    }
                }
                else -> {
                    while (pos < s.length && s[pos] != ',' && s[pos] != '}' && s[pos] != ']') {
                        pos++
                    }
                }
            }
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        private fun peek(): Char = if (pos < s.length) s[pos] else '\u0000'

        private fun expect(expected: Char) {
            skipWs()
            if (pos < s.length && s[pos] == expected) {
                pos++
            } else {
                throw IllegalArgumentException("Expected '$expected' at index $pos")
            }
        }
    }
}
