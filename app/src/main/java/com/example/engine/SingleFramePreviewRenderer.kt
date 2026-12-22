package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import android.os.SystemClock
import com.example.model.CinemaLutEngine
import com.example.model.CinemaLutParams
import com.example.model.DeblurMode
import com.example.model.EnhancementConfig
import com.example.model.PerformanceMode
import com.example.model.TargetResolution
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.min
import kotlin.math.roundToInt

data class QuickPreviewFrameResult(
    val originalBitmap: Bitmap,
    val enhancedBitmap: Bitmap,
    val timestampMs: Long,
    val targetResolution: TargetResolution,
    val targetWidth: Int,
    val targetHeight: Int,
    val previewWidth: Int,
    val previewHeight: Int,
    val renderTimeMs: Long,
    val usedGpuShader: Boolean
)

/**
 * Renders a single static frame through the exact same OpenGL ES 2.0 enhancement shader
 * used during full 2K/4K video export (Lanczos, Denoise, Motion De-Blur, Unsharp, Color Grade,
 * Crop/Rotate/Flip, and Deshake zoom), returning pixel-aligned Before & After bitmaps in milliseconds.
 */
object SingleFramePreviewRenderer {

    private const val MAX_PREVIEW_LONG_SIDE_4K = 1920
    private const val MAX_PREVIEW_LONG_SIDE_2K = 1440

    /**
     * Computes memory-safe preview bitmap dimensions that preserve exact edited aspect ratio
     * while capping the long side for instant single-frame inspection without OOM risk.
     */
    fun computePreviewDimensions(
        targetWidth: Int,
        targetHeight: Int,
        targetResolution: TargetResolution
    ): Pair<Int, Int> {
        val safeW = targetWidth.coerceAtLeast(2)
        val safeH = targetHeight.coerceAtLeast(2)
        val maxLongSide = when (targetResolution) {
            TargetResolution.RES_4K -> MAX_PREVIEW_LONG_SIDE_4K
            TargetResolution.RES_2K -> MAX_PREVIEW_LONG_SIDE_2K
        }
        val currentLong = maxOf(safeW, safeH)
        if (currentLong <= maxLongSide) {
            return ((safeW + 1) / 2 * 2) to ((safeH + 1) / 2 * 2)
        }
        val scale = maxLongSide.toFloat() / currentLong.toFloat()
        val outW = ((safeW * scale).roundToInt() / 2 * 2).coerceAtLeast(2)
        val outH = ((safeH * scale).roundToInt() / 2 * 2).coerceAtLeast(2)
        return outW to outH
    }

    /**
     * Extracts the frame at [timestampMs] from [videoUri] and renders both a geometrically aligned
     * Original (Before) bitmap and an Enhanced (After) bitmap using [config] and [targetResolution].
     */
    suspend fun renderPreviewFrame(
        context: Context,
        videoUri: Uri,
        timestampMs: Long,
        durationMs: Long,
        config: EnhancementConfig,
        targetResolution: TargetResolution
    ): Result<QuickPreviewFrameResult> = ProcessingThrottleController.runBackgroundTask(
        profile = config.resolvePowerProfile()
    ) {
        runCatching {
            val startElapsed = SystemClock.elapsedRealtime()
            val safeTimestampMs = timestampMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
            val needTemporalPrev = config.effectiveTemporalDenoise > 0.005f && config.temporalDenoisePreviewEnabled
            val (sourceFrame, prevMotionFrame) = extractFramePair(
                context = context,
                videoUri = videoUri,
                timestampMs = safeTimestampMs,
                needMotionPair = config.deblurMode != DeblurMode.OFF,
                needFullPrevFrame = needTemporalPrev
            )

            try {
                val motionInfo = computeLocalMotionInfo(
                    sourceFrame = sourceFrame,
                    prevFrame = prevMotionFrame,
                    config = config
                )

                val (editedW, editedH) = config.computeEditedSourceDimensions(sourceFrame.width, sourceFrame.height)
                val (targetW, targetH) = targetResolution.computeOutputDimensions(editedW, editedH)
                val (previewW, previewH) = computePreviewDimensions(targetW, targetH, targetResolution)

                val gpuPair = runCatching {
                    renderPairViaEgl(
                        sourceBitmap = sourceFrame,
                        prevTemporalBitmap = if (needTemporalPrev) prevMotionFrame else null,
                        outputWidth = previewW,
                        outputHeight = previewH,
                        config = config,
                        motionInfo = motionInfo
                    )
                }.getOrNull()

                val (beforeBmp, afterBmp, usedGpu) = if (gpuPair != null) {
                    Triple(gpuPair.first, gpuPair.second, true)
                } else {
                    val cpuPair = renderPairViaCpuFallback(
                        sourceBitmap = sourceFrame,
                        prevTemporalBitmap = if (needTemporalPrev) prevMotionFrame else null,
                        outputWidth = previewW,
                        outputHeight = previewH,
                        config = config
                    )
                    Triple(cpuPair.first, cpuPair.second, false)
                }
                prevMotionFrame?.let { if (!it.isRecycled) it.recycle() }

                val elapsedMs = (SystemClock.elapsedRealtime() - startElapsed).coerceAtLeast(1L)
                QuickPreviewFrameResult(
                    originalBitmap = beforeBmp,
                    enhancedBitmap = afterBmp,
                    timestampMs = safeTimestampMs,
                    targetResolution = targetResolution,
                    targetWidth = targetW,
                    targetHeight = targetH,
                    previewWidth = previewW,
                    previewHeight = previewH,
                    renderTimeMs = elapsedMs,
                    usedGpuShader = usedGpu
                )
            } finally {
                if (!sourceFrame.isRecycled) {
                    sourceFrame.recycle()
                }
            }
        }
    }

    private fun extractFramePair(
        context: Context,
        videoUri: Uri,
        timestampMs: Long,
        needMotionPair: Boolean,
        needFullPrevFrame: Boolean = false
    ): Pair<Bitmap, Bitmap?> {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, videoUri)
            val timeUs = timestampMs.coerceAtLeast(0L) * 1000L
            val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: throw IllegalStateException("Could not decode video frame at this timestamp.")

            val primary = if (raw.config != Bitmap.Config.ARGB_8888) {
                raw.copy(Bitmap.Config.ARGB_8888, false).also { raw.recycle() }
            } else {
                raw
            }

            val prevFrame = if ((needMotionPair || needFullPrevFrame) && timestampMs >= 40L) {
                val prevUs = (timestampMs - 33L).coerceAtLeast(0L) * 1000L
                val small = if (needFullPrevFrame) {
                    retriever.getFrameAtTime(prevUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: retriever.getFrameAtTime(prevUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        prevUs,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        DeshakeMotionEstimator.DEFAULT_GRID_WIDTH,
                        DeshakeMotionEstimator.DEFAULT_GRID_HEIGHT
                    )
                } else {
                    retriever.getFrameAtTime(prevUs, MediaMetadataRetriever.OPTION_CLOSEST)
                }
                if (small != null && small.config != Bitmap.Config.ARGB_8888) {
                    small.copy(Bitmap.Config.ARGB_8888, false).also { small.recycle() }
                } else {
                    small
                }
            } else {
                null
            }
            return primary to prevFrame
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun computeLocalMotionInfo(
        sourceFrame: Bitmap,
        prevFrame: Bitmap?,
        config: EnhancementConfig
    ): DeshakeTransform {
        val baseZoom = config.stabilizationMode.cropZoomScale
        if (config.deblurMode == DeblurMode.OFF || prevFrame == null) {
            return DeshakeTransform(
                offsetU = 0f,
                offsetV = 0f,
                zoomScale = baseZoom,
                motionDirU = 1f,
                motionDirV = 0f,
                motionMagnitude = if (config.deblurMode != DeblurMode.OFF) 0.35f else 0f
            )
        }
        val gridW = DeshakeMotionEstimator.DEFAULT_GRID_WIDTH
        val gridH = DeshakeMotionEstimator.DEFAULT_GRID_HEIGHT
        val estimator = DeshakeMotionEstimator(
            mode = config.stabilizationMode,
            trackMotionForDeblur = true,
            gridWidth = gridW,
            gridHeight = gridH
        )
        val lumaPrev = bitmapToLumaGrid(prevFrame, gridW, gridH)
        val lumaCurr = bitmapToLumaGrid(sourceFrame, gridW, gridH)
        estimator.processLumaFrame(lumaPrev)
        val measured = estimator.processLumaFrame(lumaCurr)
        return measured.copy(offsetU = 0f, offsetV = 0f, zoomScale = baseZoom)
    }

    private fun bitmapToLumaGrid(bitmap: Bitmap, w: Int, h: Int): ByteArray {
        val scaled = if (bitmap.width == w && bitmap.height == h) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, w, h, true)
        }
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        if (scaled !== bitmap && !scaled.isRecycled) {
            scaled.recycle()
        }
        val luma = ByteArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = (((77 * r + 150 * g + 29 * b) shr 8) and 0xFF).toByte()
        }
        return luma
    }

    /**
     * Offscreen EGL 1.4 Pbuffer + OpenGL ES 2.0 renderer running the EXACT UltraEnhanceGlEffect
     * fragment shader twice: once neutral (Before) and once enhanced (After).
     */
    private fun renderPairViaEgl(
        sourceBitmap: Bitmap,
        prevTemporalBitmap: Bitmap?,
        outputWidth: Int,
        outputHeight: Int,
        config: EnhancementConfig,
        motionInfo: DeshakeTransform
    ): Pair<Bitmap, Bitmap> {
        var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        var programId = 0
        var srcTexId = 0
        var prevTexId = 0
        var flippedUpload: Bitmap? = null
        var flippedPrevUpload: Bitmap? = null

        try {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw IllegalStateException("No EGL display")
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                throw IllegalStateException("EGL init failed")
            }

            val configAttribs = intArrayOf(
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
                throw IllegalStateException("No matching EGL config")
            }
            val eglConfig = configs[0]!!

            val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) throw IllegalStateException("EGL context creation failed")

            val surfaceAttribs = intArrayOf(
                EGL14.EGL_WIDTH, outputWidth,
                EGL14.EGL_HEIGHT, outputHeight,
                EGL14.EGL_NONE
            )
            eglSurface = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig, surfaceAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) throw IllegalStateException("EGL pbuffer creation failed")

            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                throw IllegalStateException("eglMakeCurrent failed")
            }

            programId = compileProgram(
                UltraEnhanceGlEffect.ENHANCE_VERTEX_SHADER,
                UltraEnhanceGlEffect.ENHANCE_FRAGMENT_SHADER
            )

            // Flip source vertically on upload so OpenGL uv.y = 1.0 corresponds to image TOP,
            // matching Media3's SurfaceTexture orientation expected by ENHANCE_FRAGMENT_SHADER.
            val flipMatrix = Matrix().apply { preScale(1f, -1f) }
            flippedUpload = Bitmap.createBitmap(sourceBitmap, 0, 0, sourceBitmap.width, sourceBitmap.height, flipMatrix, false)

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            srcTexId = texIds[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, srcTexId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, flippedUpload, 0)
            flippedUpload.recycle()
            flippedUpload = null

            val hasPrevTemporal = prevTemporalBitmap != null && !prevTemporalBitmap.isRecycled
            if (hasPrevTemporal) {
                flippedPrevUpload = Bitmap.createBitmap(
                    prevTemporalBitmap!!,
                    0,
                    0,
                    prevTemporalBitmap.width,
                    prevTemporalBitmap.height,
                    flipMatrix,
                    false
                )
                val prevTexIds = IntArray(1)
                GLES20.glGenTextures(1, prevTexIds, 0)
                prevTexId = prevTexIds[0]
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, prevTexId)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, flippedPrevUpload, 0)
                flippedPrevUpload.recycle()
                flippedPrevUpload = null
            }

            val quadCoords = floatArrayOf(
                -1f, -1f, 0f, 1f,
                1f, -1f, 0f, 1f,
                -1f, 1f, 0f, 1f,
                1f, 1f, 0f, 1f
            )
            val vertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(quadCoords.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply {
                    put(quadCoords)
                    position(0)
                }

            val pixelBuffer = ByteBuffer.allocateDirect(outputWidth * outputHeight * 4)
                .order(ByteOrder.nativeOrder())

            GLES20.glViewport(0, 0, outputWidth, outputHeight)

            val cubeLut = if (config.isLutActive) config.activeCubeLut else null
            val lut3dTexId = if (cubeLut != null) UltraEnhanceGlEffect.uploadCubeLutAtlasTexture(cubeLut) else 0
            try {
                // Pass 1: Geometrically aligned neutral Original (Before)
                drawGlPass(
                    programId = programId,
                    texId = srcTexId,
                    prevTexId = if (prevTexId != 0) prevTexId else srcTexId,
                    lut3dTexId = lut3dTexId,
                    cubeLut = cubeLut,
                    hasPrevTemporal = false,
                    vertexBuffer = vertexBuffer,
                    sourceWidth = sourceBitmap.width,
                    sourceHeight = sourceBitmap.height,
                    config = config,
                    motionInfo = motionInfo,
                    neutralBeforePass = true
                )
                val beforeBitmap = readPixelsToBitmap(pixelBuffer, outputWidth, outputHeight)

                // Pass 2: Full UltraEnhanceGlEffect shader (After)
                drawGlPass(
                    programId = programId,
                    texId = srcTexId,
                    prevTexId = if (prevTexId != 0) prevTexId else srcTexId,
                    lut3dTexId = lut3dTexId,
                    cubeLut = cubeLut,
                    hasPrevTemporal = hasPrevTemporal,
                    vertexBuffer = vertexBuffer,
                    sourceWidth = sourceBitmap.width,
                    sourceHeight = sourceBitmap.height,
                    config = config,
                    motionInfo = motionInfo,
                    neutralBeforePass = false
                )
                val afterBitmap = readPixelsToBitmap(pixelBuffer, outputWidth, outputHeight)

                return beforeBitmap to afterBitmap
            } finally {
                if (lut3dTexId != 0) runCatching { GLES20.glDeleteTextures(1, intArrayOf(lut3dTexId), 0) }
            }
        } finally {
            flippedUpload?.let { if (!it.isRecycled) it.recycle() }
            flippedPrevUpload?.let { if (!it.isRecycled) it.recycle() }
            if (srcTexId != 0) runCatching { GLES20.glDeleteTextures(1, intArrayOf(srcTexId), 0) }
            if (prevTexId != 0) runCatching { GLES20.glDeleteTextures(1, intArrayOf(prevTexId), 0) }
            if (programId != 0) runCatching { GLES20.glDeleteProgram(programId) }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                runCatching {
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                }
                if (eglSurface != EGL14.EGL_NO_SURFACE) {
                    runCatching { EGL14.eglDestroySurface(eglDisplay, eglSurface) }
                }
                if (eglContext != EGL14.EGL_NO_CONTEXT) {
                    runCatching { EGL14.eglDestroyContext(eglDisplay, eglContext) }
                }
                runCatching { EGL14.eglTerminate(eglDisplay) }
            }
        }
    }

    private fun drawGlPass(
        programId: Int,
        texId: Int,
        prevTexId: Int,
        lut3dTexId: Int,
        cubeLut: com.example.model.CubeLut3D?,
        hasPrevTemporal: Boolean,
        vertexBuffer: FloatBuffer,
        sourceWidth: Int,
        sourceHeight: Int,
        config: EnhancementConfig,
        motionInfo: DeshakeTransform,
        neutralBeforePass: Boolean
    ) {
        GLES20.glUseProgram(programId)
        val posLoc = GLES20.glGetAttribLocation(programId, "aFramePosition")
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 4, GLES20.GL_FLOAT, false, 0, vertexBuffer)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(programId, "uTexSampler"), 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, prevTexId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(programId, "uTemporalPrevTex"), 1)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (lut3dTexId != 0) lut3dTexId else texId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(programId, "uLut3dTex"), 2)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

        val crop = config.cropRect
        val rotSteps = ((((config.rotationDegrees % 360) + 360) % 360) / 90).toFloat()
        val useEcoKernel = config.resolvePowerProfile().useLightweightGpuKernel

        GLES20.glUniform2f(GLES20.glGetUniformLocation(programId, "uSourceSize"), sourceWidth.toFloat(), sourceHeight.toFloat())
        GLES20.glUniform4f(GLES20.glGetUniformLocation(programId, "uCropRect"), crop.left, crop.top, crop.widthFraction, crop.heightFraction)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uRotationSteps"), rotSteps)
        GLES20.glUniform2f(
            GLES20.glGetUniformLocation(programId, "uFlip"),
            if (config.flipHorizontal) 1f else 0f,
            if (config.flipVertical) 1f else 0f
        )
        GLES20.glUniform2f(GLES20.glGetUniformLocation(programId, "uDeshakeOffset"), 0f, 0f)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uDeshakeScale"), motionInfo.zoomScale)

        if (neutralBeforePass) {
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uTemporalDenoise"), 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uHasTemporalPrev"), 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uDeblurAmount"), 0f)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(programId, "uMotionDir"), 1f, 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uMotionMagnitude"), 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLanczosEnabled"), 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uEcoKernel"), 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uSharpen"), 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uDenoise"), 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uContrast"), 1f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uSaturation"), 1f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uBrightness"), 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uWarmth"), 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLut3dEnabled"), 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLut3dSize"), 2f)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLut3dDomainMin"), 0f, 0f, 0f)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLut3dDomainMax"), 1f, 1f, 1f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLutEnabled"), 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLutIntensity"), 0f)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLutRow0"), 1f, 0f, 0f)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLutRow1"), 0f, 1f, 0f)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLutRow2"), 0f, 0f, 1f)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLutShadowTint"), 0f, 0f, 0f)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLutHighlightTint"), 0f, 0f, 0f)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLutLiftCurveSat"), 0f, 0f, 1f)
            GLES20.glUniform4f(GLES20.glGetUniformLocation(programId, "uLutToneLow"), 0f, 0.25f, 0.50f, 0.75f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLutToneTop"), 1f)
            GLES20.glUniform4f(GLES20.glGetUniformLocation(programId, "uLutSatLow"), 1f, 1f, 1f, 1f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLutSatTop"), 1f)
        } else {
            val temporalActive = hasPrevTemporal && config.temporalDenoisePreviewEnabled && config.effectiveTemporalDenoise > 0.005f
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uTemporalDenoise"), if (temporalActive) config.effectiveTemporalDenoise else 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uHasTemporalPrev"), if (temporalActive) 1f else 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uDeblurAmount"), config.effectiveDeblur)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(programId, "uMotionDir"), motionInfo.motionDirU, motionInfo.motionDirV)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uMotionMagnitude"), motionInfo.motionMagnitude)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLanczosEnabled"), if (config.lanczosEnabled) 1f else 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uEcoKernel"), if (useEcoKernel) 1f else 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uSharpen"), config.effectiveSharpen)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uDenoise"), config.effectiveDenoise)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uContrast"), config.effectiveContrast)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uSaturation"), config.effectiveSaturation)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uBrightness"), config.effectiveBrightness)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uWarmth"), config.effectiveWarmth)
            val lutActive = config.isLutActive
            val useCubeLut = lutActive && cubeLut != null && lut3dTexId != 0
            val p = config.activeLutParams
            val tone = if (p.toneCurve.size >= 5) p.toneCurve else CinemaLutParams.IDENTITY_TONE_CURVE
            val satC = if (p.saturationCurve.size >= 5) p.saturationCurve else CinemaLutParams.IDENTITY_SAT_CURVE
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLut3dEnabled"), if (useCubeLut) 1f else 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLut3dSize"), if (useCubeLut) cubeLut!!.size.toFloat() else 2f)
            val dMin = if (useCubeLut) cubeLut!!.domainMin else floatArrayOf(0f, 0f, 0f)
            val dMax = if (useCubeLut) cubeLut!!.domainMax else floatArrayOf(1f, 1f, 1f)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLut3dDomainMin"), dMin[0], dMin[1], dMin[2])
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLut3dDomainMax"), dMax[0], dMax[1], dMax[2])
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLutEnabled"), if (lutActive && !useCubeLut) 1f else 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLutIntensity"), if (lutActive) config.effectiveLutIntensity else 0f)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLutRow0"), p.row0[0], p.row0[1], p.row0[2])
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLutRow1"), p.row1[0], p.row1[1], p.row1[2])
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLutRow2"), p.row2[0], p.row2[1], p.row2[2])
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLutShadowTint"), p.shadowTint[0], p.shadowTint[1], p.shadowTint[2])
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLutHighlightTint"), p.highlightTint[0], p.highlightTint[1], p.highlightTint[2])
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programId, "uLutLiftCurveSat"), p.fadeLift, p.sCurveStrength, p.lutSaturation)
            GLES20.glUniform4f(GLES20.glGetUniformLocation(programId, "uLutToneLow"), tone[0], tone[1], tone[2], tone[3])
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLutToneTop"), tone[4])
            GLES20.glUniform4f(GLES20.glGetUniformLocation(programId, "uLutSatLow"), satC[0], satC[1], satC[2], satC[3])
            GLES20.glUniform1f(GLES20.glGetUniformLocation(programId, "uLutSatTop"), satC[4])
        }

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glFinish()
        GLES20.glDisableVertexAttribArray(posLoc)
    }

    private fun readPixelsToBitmap(buffer: ByteBuffer, width: Int, height: Int): Bitmap {
        buffer.clear()
        GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer)
        buffer.rewind()

        val rgba = ByteArray(width * height * 4)
        buffer.get(rgba)

        // Convert bottom-up OpenGL RGBA bytes into upright top-down Android ARGB_8888 IntArray
        val argb = IntArray(width * height)
        for (y in 0 until height) {
            val srcRowOffset = (height - 1 - y) * width * 4
            val dstRowOffset = y * width
            for (x in 0 until width) {
                val idx = srcRowOffset + x * 4
                val r = rgba[idx].toInt() and 0xFF
                val g = rgba[idx + 1].toInt() and 0xFF
                val b = rgba[idx + 2].toInt() and 0xFF
                val a = rgba[idx + 3].toInt() and 0xFF
                argb[dstRowOffset + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun compileProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (linked[0] == 0) {
            val info = GLES20.glGetProgramInfoLog(prog)
            GLES20.glDeleteProgram(prog)
            throw IllegalStateException("Shader link failed: $info")
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id, src)
        GLES20.glCompileShader(id)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val info = GLES20.glGetShaderInfoLog(id)
            GLES20.glDeleteShader(id)
            throw IllegalStateException("Shader compile failed: $info")
        }
        return id
    }

    /**
     * Pure CPU fallback in case EGL offscreen Pbuffer creation is unsupported on a device.
     */
    private fun renderPairViaCpuFallback(
        sourceBitmap: Bitmap,
        prevTemporalBitmap: Bitmap?,
        outputWidth: Int,
        outputHeight: Int,
        config: EnhancementConfig
    ): Pair<Bitmap, Bitmap> {
        val crop = config.cropRect
        val matrix = Matrix().apply {
            val rot = ((config.rotationDegrees % 360) + 360) % 360
            if (rot != 0) postRotate(rot.toFloat())
            val sx = if (config.flipHorizontal) -1f else 1f
            val sy = if (config.flipVertical) -1f else 1f
            if (sx != 1f || sy != 1f) postScale(sx, sy)
        }

        fun transformAndScale(bmp: Bitmap): Bitmap {
            val cropX = (crop.left * bmp.width).roundToInt().coerceIn(0, bmp.width - 1)
            val cropY = (crop.top * bmp.height).roundToInt().coerceIn(0, bmp.height - 1)
            val cropW = (crop.widthFraction * bmp.width).roundToInt().coerceIn(1, bmp.width - cropX)
            val cropH = (crop.heightFraction * bmp.height).roundToInt().coerceIn(1, bmp.height - cropY)
            val cropped = Bitmap.createBitmap(bmp, cropX, cropY, cropW, cropH)
            val transformed = Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, matrix, true)
            if (cropped !== transformed && !cropped.isRecycled) cropped.recycle()
            val scaled = Bitmap.createScaledBitmap(transformed, outputWidth, outputHeight, true)
            if (transformed !== scaled && !transformed.isRecycled) transformed.recycle()
            return scaled
        }

        val beforeBmp = transformAndScale(sourceBitmap)
        val srcPixels = IntArray(outputWidth * outputHeight)
        beforeBmp.getPixels(srcPixels, 0, outputWidth, 0, 0, outputWidth, outputHeight)

        val prevPixels = if (prevTemporalBitmap != null && !prevTemporalBitmap.isRecycled &&
            config.temporalDenoisePreviewEnabled && config.effectiveTemporalDenoise > 0.005f
        ) {
            val prevBmp = transformAndScale(prevTemporalBitmap)
            val arr = IntArray(outputWidth * outputHeight)
            prevBmp.getPixels(arr, 0, outputWidth, 0, 0, outputWidth, outputHeight)
            if (!prevBmp.isRecycled) prevBmp.recycle()
            arr
        } else null

        val enhancedPixels = applyCpuFilterPass(srcPixels, outputWidth, outputHeight, config, prevPixels)
        val afterBmp = Bitmap.createBitmap(enhancedPixels, outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        return beforeBmp to afterBmp
    }

    /**
     * Deterministic CPU implementation of AI Temporal Denoise + Unsharp + Color Grade matching our shader parameters.
     */
    internal fun applyCpuFilterPass(
        pixels: IntArray,
        width: Int,
        height: Int,
        config: EnhancementConfig,
        prevPixels: IntArray? = null
    ): IntArray {
        val out = IntArray(pixels.size)
        val sharpen = (config.effectiveSharpen + config.effectiveDeblur * 0.45f).coerceIn(0f, 1.5f) * 1.35f
        val temporalDenoise = if (prevPixels != null && prevPixels.size == pixels.size && config.temporalDenoisePreviewEnabled) {
            config.effectiveTemporalDenoise
        } else 0f
        val brightness = config.effectiveBrightness
        val contrast = config.effectiveContrast
        val saturation = config.effectiveSaturation
        val warmth = config.effectiveWarmth
        val lutActive = config.isLutActive
        val lutParams = config.activeLutParams
        val cubeLut = if (lutActive) config.activeCubeLut else null
        val lutIntensity = config.effectiveLutIntensity
        val lutRgb = FloatArray(3)

        for (y in 0 until height) {
            val yUp = (y - 1).coerceAtLeast(0)
            val yDown = min(y + 1, height - 1)
            for (x in 0 until width) {
                val xLeft = (x - 1).coerceAtLeast(0)
                val xRight = min(x + 1, width - 1)
                val idx = y * width + x
                val c = pixels[idx]
                var r = ((c shr 16) and 0xFF) / 255f
                var g = ((c shr 8) and 0xFF) / 255f
                var b = (c and 0xFF) / 255f

                if (temporalDenoise > 0.005f && prevPixels != null) {
                    val pc = prevPixels[idx]
                    val pr = ((pc shr 16) and 0xFF) / 255f
                    val pg = ((pc shr 8) and 0xFF) / 255f
                    val pb = (pc and 0xFF) / 255f
                    val cLuma = r * 0.2126f + g * 0.7152f + b * 0.0722f
                    val pLuma = pr * 0.2126f + pg * 0.7152f + pb * 0.0722f
                    val dcr = (r - cLuma) - (pr - pLuma)
                    val dcg = (g - cLuma) - (pg - pLuma)
                    val dcb = (b - cLuma) - (pb - pLuma)
                    val wTemp = EnhancementConfig.computeTemporalBlendWeight(
                        currLuma = cLuma,
                        prevLuma = pLuma,
                        chromaDeltaSq = dcr * dcr + dcg * dcg + dcb * dcb,
                        amount = temporalDenoise
                    )
                    if (wTemp > 0.005f) {
                        val keep = 1f - wTemp
                        r = r * keep + pr * wTemp
                        g = g * keep + pg * wTemp
                        b = b * keep + pb * wTemp
                    }
                }

                if (sharpen > 0.01f) {
                    val cL = pixels[y * width + xLeft]
                    val cR = pixels[y * width + xRight]
                    val cU = pixels[yUp * width + x]
                    val cD = pixels[yDown * width + x]
                    val blurR = (r * 4f + (((cL shr 16) and 0xFF) + ((cR shr 16) and 0xFF) + ((cU shr 16) and 0xFF) + ((cD shr 16) and 0xFF)) / 255f) / 8f
                    val blurG = (g * 4f + (((cL shr 8) and 0xFF) + ((cR shr 8) and 0xFF) + ((cU shr 8) and 0xFF) + ((cD shr 8) and 0xFF)) / 255f) / 8f
                    val blurB = (b * 4f + ((cL and 0xFF) + (cR and 0xFF) + (cU and 0xFF) + (cD and 0xFF)) / 255f) / 8f
                    r = (r + (r - blurR).coerceIn(-0.22f, 0.22f) * sharpen).coerceIn(0f, 1f)
                    g = (g + (g - blurG).coerceIn(-0.22f, 0.22f) * sharpen).coerceIn(0f, 1f)
                    b = (b + (b - blurB).coerceIn(-0.22f, 0.22f) * sharpen).coerceIn(0f, 1f)
                }

                r = (r + brightness - 0.5f) * contrast + 0.5f
                g = (g + brightness - 0.5f) * contrast + 0.5f
                b = (b + brightness - 0.5f) * contrast + 0.5f
                val luma = r * 0.2126f + g * 0.7152f + b * 0.0722f
                r = (luma + (r - luma) * saturation + warmth * 0.16f).coerceIn(0f, 1f)
                g = (luma + (g - luma) * saturation + warmth * 0.03f).coerceIn(0f, 1f)
                b = (luma + (b - luma) * saturation - warmth * 0.16f).coerceIn(0f, 1f)

                if (lutActive) {
                    if (cubeLut != null) {
                        cubeLut.applyToRgb(r, g, b, lutIntensity, lutRgb)
                    } else {
                        CinemaLutEngine.applyLutToRgb(r, g, b, lutParams, lutIntensity, lutRgb)
                    }
                    r = lutRgb[0]
                    g = lutRgb[1]
                    b = lutRgb[2]
                }

                val ir = (r * 255f).roundToInt().coerceIn(0, 255)
                val ig = (g * 255f).roundToInt().coerceIn(0, 255)
                val ib = (b * 255f).roundToInt().coerceIn(0, 255)
                out[idx] = (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }
        return out
    }
}
