package com.example.model

import android.graphics.Bitmap
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Pure-JVM 3D Look-Up Table parsed from an Adobe/DaVinci `.cube` file.
 * Red varies fastest, then Green, then Blue (standard `.cube` lattice order).
 */
class CubeLut3D(
    val title: String,
    val size: Int,
    val rgbTable: FloatArray,
    val domainMin: FloatArray = floatArrayOf(0f, 0f, 0f),
    val domainMax: FloatArray = floatArrayOf(1f, 1f, 1f)
) {
    init {
        require(size in 2..MAX_SUPPORTED_SIZE) { "Unsupported 3D LUT size: $size" }
        val expected = size * size * size * 3
        require(rgbTable.size == expected) {
            "Expected $expected float entries for ${size}x${size}x${size} LUT, got ${rgbTable.size}"
        }
    }

    /**
     * Performs trilinear interpolation in normalized [0..1] RGB space with domain mapping.
     */
    fun sampleRgb(r: Float, g: Float, b: Float, outRgb: FloatArray) {
        val spanR = (domainMax[0] - domainMin[0]).let { if (it > 1e-4f) it else 1f }
        val spanG = (domainMax[1] - domainMin[1]).let { if (it > 1e-4f) it else 1f }
        val spanB = (domainMax[2] - domainMin[2]).let { if (it > 1e-4f) it else 1f }

        val nr = ((r - domainMin[0]) / spanR).coerceIn(0f, 1f)
        val ng = ((g - domainMin[1]) / spanG).coerceIn(0f, 1f)
        val nb = ((b - domainMin[2]) / spanB).coerceIn(0f, 1f)

        val maxIdx = size - 1
        val fr = nr * maxIdx
        val fg = ng * maxIdx
        val fb = nb * maxIdx

        val r0 = floor(fr).toInt().coerceIn(0, maxIdx)
        val g0 = floor(fg).toInt().coerceIn(0, maxIdx)
        val b0 = floor(fb).toInt().coerceIn(0, maxIdx)
        val r1 = (r0 + 1).coerceAtMost(maxIdx)
        val g1 = (g0 + 1).coerceAtMost(maxIdx)
        val b1 = (b0 + 1).coerceAtMost(maxIdx)

        val dr = fr - r0
        val dg = fg - g0
        val db = fb - b0

        val strideG = size
        val strideB = size * size

        val i000 = (b0 * strideB + g0 * strideG + r0) * 3
        val i100 = (b0 * strideB + g0 * strideG + r1) * 3
        val i010 = (b0 * strideB + g1 * strideG + r0) * 3
        val i110 = (b0 * strideB + g1 * strideG + r1) * 3
        val i001 = (b1 * strideB + g0 * strideG + r0) * 3
        val i101 = (b1 * strideB + g0 * strideG + r1) * 3
        val i011 = (b1 * strideB + g1 * strideG + r0) * 3
        val i111 = (b1 * strideB + g1 * strideG + r1) * 3

        val invDr = 1f - dr
        val invDg = 1f - dg
        val invDb = 1f - db

        for (c in 0..2) {
            val c00 = rgbTable[i000 + c] * invDr + rgbTable[i100 + c] * dr
            val c10 = rgbTable[i010 + c] * invDr + rgbTable[i110 + c] * dr
            val c01 = rgbTable[i001 + c] * invDr + rgbTable[i101 + c] * dr
            val c11 = rgbTable[i011 + c] * invDr + rgbTable[i111 + c] * dr
            val c0 = c00 * invDg + c10 * dg
            val c1 = c01 * invDg + c11 * dg
            outRgb[c] = (c0 * invDb + c1 * db).coerceIn(0f, 1f)
        }
    }

    /**
     * Blends the original RGB triplet with the trilinearly sampled 3D LUT result.
     */
    fun applyToRgb(r: Float, g: Float, b: Float, intensity: Float, outRgb: FloatArray) {
        val alpha = intensity.coerceIn(0f, 1f)
        if (alpha <= 0.005f) {
            outRgb[0] = r.coerceIn(0f, 1f)
            outRgb[1] = g.coerceIn(0f, 1f)
            outRgb[2] = b.coerceIn(0f, 1f)
            return
        }
        val cr = r.coerceIn(0f, 1f)
        val cg = g.coerceIn(0f, 1f)
        val cb = b.coerceIn(0f, 1f)
        sampleRgb(cr, cg, cb, outRgb)
        val inv = 1f - alpha
        outRgb[0] = (cr * inv + outRgb[0] * alpha).coerceIn(0f, 1f)
        outRgb[1] = (cg * inv + outRgb[1] * alpha).coerceIn(0f, 1f)
        outRgb[2] = (cb * inv + outRgb[2] * alpha).coerceIn(0f, 1f)
    }

    /**
     * Applies this 3D LUT to an ARGB [Bitmap], returning a new [Bitmap].
     */
    fun applyToBitmap(source: Bitmap, intensity: Float): Bitmap {
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val alpha = intensity.coerceIn(0f, 1f)
        if (alpha > 0.005f) {
            val rgb = FloatArray(3)
            for (i in pixels.indices) {
                val c = pixels[i]
                val a = (c ushr 24) and 0xFF
                val r = ((c shr 16) and 0xFF) / 255f
                val g = ((c shr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                applyToRgb(r, g, b, alpha, rgb)
                val ir = (rgb[0] * 255f).roundToInt().coerceIn(0, 255)
                val ig = (rgb[1] * 255f).roundToInt().coerceIn(0, 255)
                val ib = (rgb[2] * 255f).roundToInt().coerceIn(0, 255)
                pixels[i] = (a shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Packs the 3D LUT into a 2D RGBA atlas of dimensions `(size * size) x size`
     * for OpenGL ES 2.0 `sampler2D` hardware upload. Blue slices run horizontally,
     * Red runs within each slice horizontally, and Green runs vertically.
     */
    fun toAtlasRgbaBuffer(): ByteBuffer {
        val atlasW = size * size
        val atlasH = size
        val buffer = ByteBuffer.allocateDirect(atlasW * atlasH * 4).order(ByteOrder.nativeOrder())
        for (g in 0 until size) {
            for (b in 0 until size) {
                val sliceBase = (b * size * size + g * size) * 3
                for (r in 0 until size) {
                    val idx = sliceBase + r * 3
                    val ir = (rgbTable[idx].coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
                    val ig = (rgbTable[idx + 1].coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
                    val ib = (rgbTable[idx + 2].coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
                    buffer.put(ir.toByte())
                    buffer.put(ig.toByte())
                    buffer.put(ib.toByte())
                    buffer.put(255.toByte())
                }
            }
        }
        buffer.flip()
        return buffer
    }

    /**
     * Extracts 3 authentic ARGB swatch colors from shadow, midtone, and highlight probe samples.
     */
    fun extractSwatchColors(): List<Long> {
        val probes = listOf(
            floatArrayOf(0.18f, 0.22f, 0.28f),
            floatArrayOf(0.32f, 0.56f, 0.62f),
            floatArrayOf(0.86f, 0.68f, 0.52f)
        )
        val out = FloatArray(3)
        return probes.map { probe ->
            sampleRgb(probe[0], probe[1], probe[2], out)
            val ir = (out[0] * 255f).roundToInt().coerceIn(0, 255).toLong()
            val ig = (out[1] * 255f).roundToInt().coerceIn(0, 255).toLong()
            val ib = (out[2] * 255f).roundToInt().coerceIn(0, 255).toLong()
            0xFF000000L or (ir shl 16) or (ig shl 8) or ib
        }
    }

    companion object {
        const val MAX_SUPPORTED_SIZE = 65
        const val MAX_GPU_ATLAS_SIZE = 33
        const val MAX_CUBE_FILE_BYTES = 12 * 1024 * 1024 // 12 MB safety cap
    }
}

/**
 * Dependency-free parser for standard Adobe/DaVinci `.cube` 3D (and 1D) LUT files.
 */
object CubeLutParser {

    fun parseCube(rawText: String, fallbackTitle: String = "Imported LUT"): CubeLut3D {
        if (rawText.isBlank()) {
            throw IllegalArgumentException("The selected .cube file is empty.")
        }

        var title = fallbackTitle
        var size3d = 0
        var size1d = 0
        val domainMin = floatArrayOf(0f, 0f, 0f)
        val domainMax = floatArrayOf(1f, 1f, 1f)
        val data = ArrayList<Float>(33 * 33 * 33 * 3)

        rawText.lineSequence().forEach { rawLine ->
            val commentStripped = rawLine.substringBefore('#').trim()
            if (commentStripped.isEmpty()) return@forEach

            val tokens = commentStripped.split(WHITESPACE_REGEX)
            val head = tokens[0].uppercase()
            when (head) {
                "TITLE" -> {
                    val parsedTitle = commentStripped
                        .substringAfter(' ', "")
                        .trim()
                        .removeSurrounding("\"")
                        .trim()
                    if (parsedTitle.isNotEmpty()) {
                        title = parsedTitle
                    }
                }
                "LUT_3D_SIZE" -> {
                    size3d = tokens.getOrNull(1)?.toIntOrNull()
                        ?: throw IllegalArgumentException("Invalid LUT_3D_SIZE value.")
                    if (size3d !in 2..CubeLut3D.MAX_SUPPORTED_SIZE) {
                        throw IllegalArgumentException(
                            "LUT_3D_SIZE $size3d is not supported (expected 2–${CubeLut3D.MAX_SUPPORTED_SIZE})."
                        )
                    }
                }
                "LUT_1D_SIZE" -> {
                    size1d = tokens.getOrNull(1)?.toIntOrNull()
                        ?: throw IllegalArgumentException("Invalid LUT_1D_SIZE value.")
                    if (size1d !in 2..4096) {
                        throw IllegalArgumentException("LUT_1D_SIZE $size1d is not supported.")
                    }
                }
                "DOMAIN_MIN" -> {
                    if (tokens.size >= 4) {
                        val r = tokens[1].toFloatOrNull()
                        val g = tokens[2].toFloatOrNull()
                        val b = tokens[3].toFloatOrNull()
                        if (r != null && g != null && b != null) {
                            domainMin[0] = r
                            domainMin[1] = g
                            domainMin[2] = b
                        }
                    }
                }
                "DOMAIN_MAX" -> {
                    if (tokens.size >= 4) {
                        val r = tokens[1].toFloatOrNull()
                        val g = tokens[2].toFloatOrNull()
                        val b = tokens[3].toFloatOrNull()
                        if (r != null && g != null && b != null) {
                            domainMax[0] = r
                            domainMax[1] = g
                            domainMax[2] = b
                        }
                    }
                }
                "LUT_1D_INPUT_RANGE", "LUT_3D_INPUT_RANGE" -> {
                    if (tokens.size >= 3) {
                        val lo = tokens[1].toFloatOrNull()
                        val hi = tokens[2].toFloatOrNull()
                        if (lo != null && hi != null && hi > lo) {
                            domainMin[0] = lo; domainMin[1] = lo; domainMin[2] = lo
                            domainMax[0] = hi; domainMax[1] = hi; domainMax[2] = hi
                        }
                    }
                }
                else -> {
                    if (tokens.size >= 3) {
                        val r = tokens[0].toFloatOrNull()
                        val g = tokens[1].toFloatOrNull()
                        val b = tokens[2].toFloatOrNull()
                        if (r != null && g != null && b != null) {
                            data.add(r)
                            data.add(g)
                            data.add(b)
                        }
                    }
                }
            }
        }

        if (size3d > 0) {
            val expectedFloats = size3d * size3d * size3d * 3
            if (data.size < expectedFloats) {
                throw IllegalArgumentException(
                    "Incomplete 3D LUT: expected ${size3d * size3d * size3d} RGB entries, found ${data.size / 3}."
                )
            }
            val arr = FloatArray(expectedFloats) { i -> data[i].coerceIn(0f, 1f) }
            val fullLut = CubeLut3D(
                title = title,
                size = size3d,
                rgbTable = arr,
                domainMin = domainMin,
                domainMax = domainMax
            )
            // Keep GPU 2D-atlas width safely within guaranteed OpenGL ES 2.0 2048x2048 limit (33^2 = 1089)
            return if (size3d > CubeLut3D.MAX_GPU_ATLAS_SIZE) {
                downsample(fullLut, CubeLut3D.MAX_GPU_ATLAS_SIZE)
            } else {
                fullLut
            }
        }

        if (size1d > 0) {
            val expectedFloats = size1d * 3
            if (data.size < expectedFloats) {
                throw IllegalArgumentException(
                    "Incomplete 1D LUT: expected $size1d RGB entries, found ${data.size / 3}."
                )
            }
            return convert1dTo3d(
                title = title,
                size1d = size1d,
                table1d = data,
                domainMin = domainMin,
                domainMax = domainMax,
                targetSize3d = 17
            )
        }

        throw IllegalArgumentException("Missing LUT_3D_SIZE or LUT_1D_SIZE header in .cube file.")
    }

    /**
     * Smoothly resamples a larger 3D LUT (e.g., 65x65x65) down to [targetSize] (e.g., 33x33x33)
     * so its 2D OpenGL ES 2.0 atlas fits cleanly within guaranteed device texture limits.
     */
    fun downsample(source: CubeLut3D, targetSize: Int): CubeLut3D {
        if (source.size == targetSize) return source
        val clampedTarget = targetSize.coerceIn(2, CubeLut3D.MAX_GPU_ATLAS_SIZE)
        val outTable = FloatArray(clampedTarget * clampedTarget * clampedTarget * 3)
        val sample = FloatArray(3)
        val denom = (clampedTarget - 1).toFloat()
        var ptr = 0
        for (b in 0 until clampedTarget) {
            val fb = source.domainMin[2] + (b / denom) * (source.domainMax[2] - source.domainMin[2])
            for (g in 0 until clampedTarget) {
                val fg = source.domainMin[1] + (g / denom) * (source.domainMax[1] - source.domainMin[1])
                for (r in 0 until clampedTarget) {
                    val fr = source.domainMin[0] + (r / denom) * (source.domainMax[0] - source.domainMin[0])
                    source.sampleRgb(fr, fg, fb, sample)
                    outTable[ptr++] = sample[0]
                    outTable[ptr++] = sample[1]
                    outTable[ptr++] = sample[2]
                }
            }
        }
        return CubeLut3D(
            title = source.title,
            size = clampedTarget,
            rgbTable = outTable,
            domainMin = source.domainMin.copyOf(),
            domainMax = source.domainMax.copyOf()
        )
    }

    private fun convert1dTo3d(
        title: String,
        size1d: Int,
        table1d: List<Float>,
        domainMin: FloatArray,
        domainMax: FloatArray,
        targetSize3d: Int
    ): CubeLut3D {
        fun sample1d(channel: Int, x: Float): Float {
            val pos = x.coerceIn(0f, 1f) * (size1d - 1)
            val i0 = floor(pos).toInt().coerceIn(0, size1d - 1)
            val i1 = (i0 + 1).coerceAtMost(size1d - 1)
            val t = pos - i0
            val v0 = table1d[i0 * 3 + channel]
            val v1 = table1d[i1 * 3 + channel]
            return (v0 + (v1 - v0) * t).coerceIn(0f, 1f)
        }

        val out = FloatArray(targetSize3d * targetSize3d * targetSize3d * 3)
        val denom = (targetSize3d - 1).toFloat()
        var ptr = 0
        for (b in 0 until targetSize3d) {
            val ob = sample1d(2, b / denom)
            for (g in 0 until targetSize3d) {
                val og = sample1d(1, g / denom)
                for (r in 0 until targetSize3d) {
                    val or = sample1d(0, r / denom)
                    out[ptr++] = or
                    out[ptr++] = og
                    out[ptr++] = ob
                }
            }
        }
        return CubeLut3D(
            title = title,
            size = targetSize3d,
            rgbTable = out,
            domainMin = domainMin,
            domainMax = domainMax
        )
    }

    private val WHITESPACE_REGEX = Regex("\\s+")
}

/**
 * Lightweight thread-safe cache resolving [CustomCinemaLutPreset.cubeFilePath] into parsed
 * [CubeLut3D] objects shared across GL shaders, previews, scopes, and CPU/RAM export.
 */
object CubeLutRegistry {
    private val cache = ConcurrentHashMap<String, CubeLut3D>()

    fun put(filePath: String, lut: CubeLut3D) {
        cache[filePath] = lut
    }

    fun remove(filePath: String?) {
        if (!filePath.isNullOrBlank()) {
            cache.remove(filePath)
        }
    }

    fun getOrLoad(filePath: String?, fallbackTitle: String = "Imported LUT"): CubeLut3D? {
        if (filePath.isNullOrBlank()) return null
        cache[filePath]?.let { return it }
        return runCatching {
            val file = File(filePath)
            if (!file.exists() || !file.isFile || file.length() > CubeLut3D.MAX_CUBE_FILE_BYTES) {
                return null
            }
            val parsed = CubeLutParser.parseCube(file.readText(Charsets.UTF_8), fallbackTitle)
            cache[filePath] = parsed
            parsed
        }.getOrNull()
    }
}
