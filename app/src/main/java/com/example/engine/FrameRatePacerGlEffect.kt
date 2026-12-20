package com.example.engine

import android.content.Context
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.model.ExportFrameRate
import com.example.model.FramePacingMath
import java.util.concurrent.Executor

/**
 * OpenGL ES 2.0 Media3 GlEffect that resamples and paces an incoming video frame stream
 * onto exact 30 / 60 / 120 FPS presentation timestamps with smooth temporal frame blending
 * on upsampled cadences and clean frame skipping on downsampled cadences.
 */
@OptIn(UnstableApi::class)
class FrameRatePacerGlEffect(
    private val targetFrameRate: ExportFrameRate
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return FrameRatePacerShaderProgram(targetFps = targetFrameRate.fps)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@OptIn(UnstableApi::class)
private class FrameRatePacerShaderProgram(
    private val targetFps: Int
) : GlShaderProgram {

    private data class HeldFrame(
        val texture: GlTextureInfo,
        val ptsUs: Long
    )

    private val frameIntervalUs: Long = FramePacingMath.frameIntervalUs(targetFps)
    private var inputListener: GlShaderProgram.InputListener = object : GlShaderProgram.InputListener {}
    private var outputListener: GlShaderProgram.OutputListener = object : GlShaderProgram.OutputListener {}
    private var errorListener: GlShaderProgram.ErrorListener = GlShaderProgram.ErrorListener { }
    private var errorExecutor: Executor = Executor { it.run() }

    private val glProgram: GlProgram = try {
        GlProgram(VERTEX_SHADER, BLEND_FRAGMENT_SHADER).also { program ->
            program.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
        }
    } catch (e: GlUtil.GlException) {
        throw VideoFrameProcessingException(e)
    }

    private val freeOutputTextures = ArrayDeque<GlTextureInfo>()
    private val allOutputTextures = mutableListOf<GlTextureInfo>()
    private var configuredWidth = 0
    private var configuredHeight = 0

    private var prevFrame: HeldFrame? = null
    private var currFrame: HeldFrame? = null
    private var nextOutPtsUs: Long = Long.MIN_VALUE
    private var inputEnded = false
    private var outputEndedSignaled = false
    private val savedFbo = IntArray(1)
    private val savedViewport = IntArray(4)

    override fun setInputListener(inputListener: GlShaderProgram.InputListener) {
        this.inputListener = inputListener
        if (currFrame == null && !inputEnded) {
            inputListener.onReadyToAcceptInputFrame()
        }
    }

    override fun setOutputListener(outputListener: GlShaderProgram.OutputListener) {
        this.outputListener = outputListener
    }

    override fun setErrorListener(
        errorListenerExecutor: Executor,
        errorListener: GlShaderProgram.ErrorListener
    ) {
        this.errorExecutor = errorListenerExecutor
        this.errorListener = errorListener
    }

    override fun queueInputFrame(
        glObjectsProvider: GlObjectsProvider,
        inputTexture: GlTextureInfo,
        presentationTimeUs: Long
    ) {
        try {
            ensureOutputPool(
                glObjectsProvider = glObjectsProvider,
                width = inputTexture.width.coerceAtLeast(2),
                height = inputTexture.height.coerceAtLeast(2)
            )
        } catch (e: Exception) {
            dispatchError(VideoFrameProcessingException.from(e, presentationTimeUs))
            return
        }

        val prev = prevFrame
        if (prev == null) {
            prevFrame = HeldFrame(inputTexture, presentationTimeUs)
            nextOutPtsUs = presentationTimeUs
            emitFirstFrameIfPossible()
            if (!inputEnded) {
                inputListener.onReadyToAcceptInputFrame()
            }
            return
        }

        // Guard against duplicate or non-increasing timestamps
        if (presentationTimeUs <= prev.ptsUs) {
            inputListener.onInputFrameProcessed(inputTexture)
            if (!inputEnded) {
                inputListener.onReadyToAcceptInputFrame()
            }
            return
        }

        // Guard against huge PTS gaps (> 1.5s) to prevent emitting excessive duplicate frames
        if (nextOutPtsUs != Long.MIN_VALUE && presentationTimeUs - nextOutPtsUs > MAX_INTERP_GAP_US) {
            nextOutPtsUs = presentationTimeUs
        }

        currFrame = HeldFrame(inputTexture, presentationTimeUs)
        pumpSpanAndAdvance()
    }

    private fun emitFirstFrameIfPossible() {
        val prev = prevFrame ?: return
        val outTex = freeOutputTextures.removeFirstOrNull() ?: return
        try {
            drawBlendedQuad(
                prevTexId = prev.texture.texId,
                currTexId = prev.texture.texId,
                alpha = 0f,
                targetOut = outTex
            )
            val emitPts = nextOutPtsUs
            nextOutPtsUs += frameIntervalUs
            outputListener.onOutputFrameAvailable(outTex, emitPts)
        } catch (e: Exception) {
            freeOutputTextures.addLast(outTex)
            dispatchError(VideoFrameProcessingException.from(e, prev.ptsUs))
        }
    }

    private fun pumpSpanAndAdvance() {
        val prev = prevFrame
        val curr = currFrame
        if (prev == null || curr == null) {
            if (inputEnded && !outputEndedSignaled) {
                releaseHeldInputs()
                outputEndedSignaled = true
                outputListener.onCurrentOutputStreamEnded()
            }
            return
        }

        if (nextOutPtsUs == Long.MIN_VALUE) {
            nextOutPtsUs = prev.ptsUs
        }

        while (nextOutPtsUs <= curr.ptsUs) {
            val outTex = freeOutputTextures.removeFirstOrNull() ?: return
            val alpha = FramePacingMath.computeInterpolationAlpha(
                targetPtsUs = nextOutPtsUs,
                prevPtsUs = prev.ptsUs,
                currPtsUs = curr.ptsUs
            )
            try {
                drawBlendedQuad(
                    prevTexId = prev.texture.texId,
                    currTexId = curr.texture.texId,
                    alpha = alpha,
                    targetOut = outTex
                )
                val emitPts = nextOutPtsUs
                nextOutPtsUs += frameIntervalUs
                outputListener.onOutputFrameAvailable(outTex, emitPts)
            } catch (e: Exception) {
                freeOutputTextures.addLast(outTex)
                dispatchError(VideoFrameProcessingException.from(e, curr.ptsUs))
                return
            }
        }

        // Finished all target output timestamps inside [prev.ptsUs, curr.ptsUs]
        inputListener.onInputFrameProcessed(prev.texture)
        prevFrame = curr
        currFrame = null

        if (inputEnded && !outputEndedSignaled) {
            prevFrame?.let { inputListener.onInputFrameProcessed(it.texture) }
            prevFrame = null
            outputEndedSignaled = true
            outputListener.onCurrentOutputStreamEnded()
        } else if (!inputEnded) {
            inputListener.onReadyToAcceptInputFrame()
        }
    }

    override fun releaseOutputFrame(outputTexture: GlTextureInfo) {
        freeOutputTextures.addLast(outputTexture)
        if (currFrame != null) {
            pumpSpanAndAdvance()
        } else if (inputEnded && !outputEndedSignaled) {
            releaseHeldInputs()
            outputEndedSignaled = true
            outputListener.onCurrentOutputStreamEnded()
        }
    }

    override fun signalEndOfCurrentInputStream() {
        inputEnded = true
        if (currFrame == null && !outputEndedSignaled) {
            releaseHeldInputs()
            outputEndedSignaled = true
            outputListener.onCurrentOutputStreamEnded()
        } else if (currFrame != null) {
            pumpSpanAndAdvance()
        }
    }

    override fun flush() {
        releaseHeldInputs()
        freeOutputTextures.clear()
        freeOutputTextures.addAll(allOutputTextures)
        nextOutPtsUs = Long.MIN_VALUE
        inputEnded = false
        outputEndedSignaled = false
        inputListener.onFlush()
        inputListener.onReadyToAcceptInputFrame()
    }

    override fun release() {
        releaseHeldInputs()
        freeOutputTextures.clear()
        allOutputTextures.forEach { tex ->
            runCatching {
                if (tex.fboId > 0) GLES20.glDeleteFramebuffers(1, intArrayOf(tex.fboId), 0)
                if (tex.texId > 0) GLES20.glDeleteTextures(1, intArrayOf(tex.texId), 0)
            }
        }
        allOutputTextures.clear()
        runCatching { glProgram.delete() }
    }

    private fun releaseHeldInputs() {
        prevFrame?.let { runCatching { inputListener.onInputFrameProcessed(it.texture) } }
        currFrame?.let { runCatching { inputListener.onInputFrameProcessed(it.texture) } }
        prevFrame = null
        currFrame = null
    }

    private fun ensureOutputPool(
        glObjectsProvider: GlObjectsProvider,
        width: Int,
        height: Int
    ) {
        if (configuredWidth == width && configuredHeight == height && allOutputTextures.isNotEmpty()) {
            return
        }
        freeOutputTextures.clear()
        allOutputTextures.forEach { tex ->
            runCatching {
                if (tex.fboId > 0) GLES20.glDeleteFramebuffers(1, intArrayOf(tex.fboId), 0)
                if (tex.texId > 0) GLES20.glDeleteTextures(1, intArrayOf(tex.texId), 0)
            }
        }
        allOutputTextures.clear()
        configuredWidth = width
        configuredHeight = height

        repeat(OUTPUT_POOL_CAPACITY) {
            val texId = GlUtil.createTexture(width, height, /* useHighPrecisionColorComponents = */ false)
            val info = glObjectsProvider.createBuffersForTexture(texId, width, height)
            allOutputTextures.add(info)
            freeOutputTextures.addLast(info)
        }
    }

    private fun drawBlendedQuad(
        prevTexId: Int,
        currTexId: Int,
        alpha: Float,
        targetOut: GlTextureInfo
    ) {
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, savedFbo, 0)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, savedViewport, 0)
        try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targetOut.fboId)
            GLES20.glViewport(0, 0, targetOut.width, targetOut.height)
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uPrevTex", prevTexId, 0)
            glProgram.setSamplerTexIdUniform("uCurrTex", currTexId, 1)
            glProgram.setFloatUniform("uBlendAlpha", alpha.coerceIn(0f, 1f))
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, savedFbo[0])
            GLES20.glViewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3])
        }
    }

    private fun dispatchError(ex: VideoFrameProcessingException) {
        errorExecutor.execute { errorListener.onError(ex) }
    }

    companion object {
        private const val OUTPUT_POOL_CAPACITY = 2
        private const val MAX_INTERP_GAP_US = 1_500_000L

        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
            }
        """

        private const val BLEND_FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uPrevTex;
            uniform sampler2D uCurrTex;
            uniform float uBlendAlpha;
            varying vec2 vTexCoord;
            void main() {
                float a = clamp(uBlendAlpha, 0.0, 1.0);
                if (a <= 0.02) {
                    gl_FragColor = texture2D(uPrevTex, vTexCoord);
                    return;
                }
                if (a >= 0.98) {
                    gl_FragColor = texture2D(uCurrTex, vTexCoord);
                    return;
                }
                gl_FragColor = mix(texture2D(uPrevTex, vTexCoord), texture2D(uCurrTex, vTexCoord), a);
            }
        """
    }
}
