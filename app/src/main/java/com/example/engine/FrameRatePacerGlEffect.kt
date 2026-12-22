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
import com.example.model.FrameInterpolationMode
import com.example.model.FramePacingMath
import java.util.concurrent.Executor

/**
 * OpenGL ES 2.0 Media3 GlEffect that resamples and paces an incoming video frame stream
 * onto exact 30 / 60 / 120 FPS presentation timestamps.
 *
 * When [interpolationMode] is [FrameInterpolationMode.OPTICAL_FLOW] or
 * [FrameInterpolationMode.OPTICAL_FLOW_HQ], computes a real-time, on-device,
 * coarse-to-fine bidirectional dense optical flow field directly on the GPU (cached per
 * frame pair) with spatial smoothing and occlusion/scene-cut fallback to synthesize crisp
 * motion-compensated intermediate frames without CPU readbacks.
 */
@OptIn(UnstableApi::class)
class FrameRatePacerGlEffect(
    private val targetFrameRate: ExportFrameRate,
    private val interpolationMode: FrameInterpolationMode = FrameInterpolationMode.OPTICAL_FLOW
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return FrameRatePacerShaderProgram(
            targetFps = targetFrameRate.fps,
            interpolationMode = interpolationMode
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@OptIn(UnstableApi::class)
private class FrameRatePacerShaderProgram(
    private val targetFps: Int,
    private val interpolationMode: FrameInterpolationMode
) : GlShaderProgram {

    private data class HeldFrame(
        val texture: GlTextureInfo,
        val ptsUs: Long
    )

    private data class FlowFbo(
        val fboId: Int,
        val texId: Int,
        val width: Int,
        val height: Int
    )

    private val frameIntervalUs: Long = FramePacingMath.frameIntervalUs(targetFps)
    private val useOpticalFlow: Boolean = interpolationMode != FrameInterpolationMode.BLEND
    private val isHqFlow: Boolean = interpolationMode == FrameInterpolationMode.OPTICAL_FLOW_HQ
    private val flowWidth: Int = if (isHqFlow) 96 else 64
    private val flowHeight: Int = if (isHqFlow) 54 else 36
    private val coarseFlowWidth: Int = flowWidth / 2
    private val coarseFlowHeight: Int = flowHeight / 2

    private var inputListener: GlShaderProgram.InputListener = object : GlShaderProgram.InputListener {}
    private var outputListener: GlShaderProgram.OutputListener = object : GlShaderProgram.OutputListener {}
    private var errorListener: GlShaderProgram.ErrorListener = GlShaderProgram.ErrorListener { }
    private var errorExecutor: Executor = Executor { it.run() }

    private val blendProgram: GlProgram = createQuadProgram(BLEND_FRAGMENT_SHADER)
    private val coarseFlowProgram: GlProgram? = if (useOpticalFlow) {
        runCatching { createQuadProgram(COARSE_FLOW_FRAGMENT_SHADER) }.getOrNull()
    } else null
    private val refineFlowProgram: GlProgram? = if (useOpticalFlow) {
        runCatching { createQuadProgram(REFINE_FLOW_FRAGMENT_SHADER) }.getOrNull()
    } else null
    private val smoothFlowProgram: GlProgram? = if (useOpticalFlow) {
        runCatching { createQuadProgram(SMOOTH_FLOW_FRAGMENT_SHADER) }.getOrNull()
    } else null
    private val warpProgram: GlProgram? = if (useOpticalFlow) {
        runCatching { createQuadProgram(FLOW_WARP_FRAGMENT_SHADER) }.getOrNull()
    } else null

    private val opticalFlowReady: Boolean
        get() = useOpticalFlow &&
            coarseFlowProgram != null &&
            refineFlowProgram != null &&
            smoothFlowProgram != null &&
            warpProgram != null

    private var coarseFlowFbo: FlowFbo? = null
    private var rawFlowFbo: FlowFbo? = null
    private var smoothFlowFbo: FlowFbo? = null
    private var flowReadyForCurrentPair = false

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
            if (opticalFlowReady) {
                ensureFlowFbos()
            }
        } catch (e: Exception) {
            dispatchError(VideoFrameProcessingException.from(e, presentationTimeUs))
            return
        }

        val prev = prevFrame
        if (prev == null) {
            prevFrame = HeldFrame(inputTexture, presentationTimeUs)
            nextOutPtsUs = presentationTimeUs
            flowReadyForCurrentPair = false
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
        flowReadyForCurrentPair = false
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
                val needsIntermediate = alpha > 0.02f && alpha < 0.98f
                if (needsIntermediate && opticalFlowReady) {
                    if (!flowReadyForCurrentPair) {
                        computeGpuOpticalFlow(prev.texture.texId, curr.texture.texId)
                        flowReadyForCurrentPair = true
                    }
                    val flowTex = smoothFlowFbo
                    if (flowTex != null && warpProgram != null) {
                        drawFlowWarpedQuad(
                            prevTexId = prev.texture.texId,
                            currTexId = curr.texture.texId,
                            flowTexId = flowTex.texId,
                            alpha = alpha,
                            targetOut = outTex
                        )
                    } else {
                        drawBlendedQuad(prev.texture.texId, curr.texture.texId, alpha, outTex)
                    }
                } else {
                    drawBlendedQuad(
                        prevTexId = prev.texture.texId,
                        currTexId = curr.texture.texId,
                        alpha = alpha,
                        targetOut = outTex
                    )
                }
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
        flowReadyForCurrentPair = false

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
        flowReadyForCurrentPair = false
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
        deleteFlowFbo(coarseFlowFbo); coarseFlowFbo = null
        deleteFlowFbo(rawFlowFbo); rawFlowFbo = null
        deleteFlowFbo(smoothFlowFbo); smoothFlowFbo = null
        runCatching { blendProgram.delete() }
        runCatching { coarseFlowProgram?.delete() }
        runCatching { refineFlowProgram?.delete() }
        runCatching { smoothFlowProgram?.delete() }
        runCatching { warpProgram?.delete() }
    }

    private fun releaseHeldInputs() {
        prevFrame?.let { runCatching { inputListener.onInputFrameProcessed(it.texture) } }
        currFrame?.let { runCatching { inputListener.onInputFrameProcessed(it.texture) } }
        prevFrame = null
        currFrame = null
        flowReadyForCurrentPair = false
    }

    private fun createQuadProgram(fragmentShader: String): GlProgram {
        return try {
            GlProgram(VERTEX_SHADER, fragmentShader).also { program ->
                program.setBufferAttribute(
                    "aFramePosition",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                )
            }
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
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

    private fun ensureFlowFbos() {
        if (coarseFlowFbo == null) {
            coarseFlowFbo = createFlowFbo(coarseFlowWidth, coarseFlowHeight)
        }
        if (rawFlowFbo == null) {
            rawFlowFbo = createFlowFbo(flowWidth, flowHeight)
        }
        if (smoothFlowFbo == null) {
            smoothFlowFbo = createFlowFbo(flowWidth, flowHeight)
        }
    }

    private fun createFlowFbo(width: Int, height: Int): FlowFbo {
        val texIds = IntArray(1)
        GLES20.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_RGBA,
            width,
            height,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            null
        )

        val fboIds = IntArray(1)
        GLES20.glGenFramebuffers(1, fboIds, 0)
        val fboId = fboIds[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER,
            GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D,
            texId,
            0
        )
        return FlowFbo(fboId = fboId, texId = texId, width = width, height = height)
    }

    private fun deleteFlowFbo(fbo: FlowFbo?) {
        if (fbo == null) return
        runCatching {
            if (fbo.fboId > 0) GLES20.glDeleteFramebuffers(1, intArrayOf(fbo.fboId), 0)
            if (fbo.texId > 0) GLES20.glDeleteTextures(1, intArrayOf(fbo.texId), 0)
        }
    }

    private fun computeGpuOpticalFlow(prevTexId: Int, currTexId: Int) {
        val coarseProg = coarseFlowProgram ?: return
        val refineProg = refineFlowProgram ?: return
        val smoothProg = smoothFlowProgram ?: return
        val coarseOut = coarseFlowFbo ?: return
        val rawOut = rawFlowFbo ?: return
        val smoothOut = smoothFlowFbo ?: return

        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, savedFbo, 0)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, savedViewport, 0)
        try {
            // Pass 1: Coarse bidirectional block-matching optical flow
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, coarseOut.fboId)
            GLES20.glViewport(0, 0, coarseOut.width, coarseOut.height)
            coarseProg.use()
            coarseProg.setSamplerTexIdUniform("uPrevTex", prevTexId, 0)
            coarseProg.setSamplerTexIdUniform("uCurrTex", currTexId, 1)
            coarseProg.setFloatsUniform(
                "uTexelStep",
                floatArrayOf(1f / coarseOut.width.toFloat(), 1f / coarseOut.height.toFloat())
            )
            coarseProg.setFloatUniform("uMaxFlowUv", MAX_FLOW_UV)
            coarseProg.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            // Pass 2: Fine pyramid refinement initialized from coarse field
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, rawOut.fboId)
            GLES20.glViewport(0, 0, rawOut.width, rawOut.height)
            refineProg.use()
            refineProg.setSamplerTexIdUniform("uPrevTex", prevTexId, 0)
            refineProg.setSamplerTexIdUniform("uCurrTex", currTexId, 1)
            refineProg.setSamplerTexIdUniform("uCoarseFlowTex", coarseOut.texId, 2)
            refineProg.setFloatsUniform(
                "uTexelStep",
                floatArrayOf(1f / rawOut.width.toFloat(), 1f / rawOut.height.toFloat())
            )
            refineProg.setFloatUniform("uMaxFlowUv", MAX_FLOW_UV)
            refineProg.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            // Pass 3: 3x3 Gaussian spatial smoothing for coherent motion boundaries
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, smoothOut.fboId)
            GLES20.glViewport(0, 0, smoothOut.width, smoothOut.height)
            smoothProg.use()
            smoothProg.setSamplerTexIdUniform("uFlowTex", rawOut.texId, 0)
            smoothProg.setFloatsUniform(
                "uTexelStep",
                floatArrayOf(1f / smoothOut.width.toFloat(), 1f / smoothOut.height.toFloat())
            )
            smoothProg.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            GlUtil.checkGlError()
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, savedFbo[0])
            GLES20.glViewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3])
        }
    }

    private fun drawFlowWarpedQuad(
        prevTexId: Int,
        currTexId: Int,
        flowTexId: Int,
        alpha: Float,
        targetOut: GlTextureInfo
    ) {
        val prog = warpProgram ?: return
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, savedFbo, 0)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, savedViewport, 0)
        try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targetOut.fboId)
            GLES20.glViewport(0, 0, targetOut.width, targetOut.height)
            prog.use()
            prog.setSamplerTexIdUniform("uPrevTex", prevTexId, 0)
            prog.setSamplerTexIdUniform("uCurrTex", currTexId, 1)
            prog.setSamplerTexIdUniform("uFlowTex", flowTexId, 2)
            prog.setFloatUniform("uBlendAlpha", alpha.coerceIn(0f, 1f))
            prog.setFloatUniform("uMaxFlowUv", MAX_FLOW_UV)
            prog.setFloatUniform("uConsistencyGain", if (isHqFlow) 1.0f else 0.72f)
            prog.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, savedFbo[0])
            GLES20.glViewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3])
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
            blendProgram.use()
            blendProgram.setSamplerTexIdUniform("uPrevTex", prevTexId, 0)
            blendProgram.setSamplerTexIdUniform("uCurrTex", currTexId, 1)
            blendProgram.setFloatUniform("uBlendAlpha", alpha.coerceIn(0f, 1f))
            blendProgram.bindAttributesAndUniforms()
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
        private const val MAX_FLOW_UV = 0.12f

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

        private const val COARSE_FLOW_FRAGMENT_SHADER = """
            precision highp float;
            uniform sampler2D uPrevTex;
            uniform sampler2D uCurrTex;
            uniform vec2 uTexelStep;
            uniform float uMaxFlowUv;
            varying vec2 vTexCoord;

            float sampleLuma(sampler2D tex, vec2 uv) {
                vec3 c = texture2D(tex, clamp(uv, 0.0, 1.0)).rgb;
                return dot(c, vec3(0.299, 0.587, 0.114));
            }

            float patchSad(sampler2D srcTex, sampler2D dstTex, vec2 uv, vec2 shift, vec2 stepUv) {
                float s0 = abs(sampleLuma(srcTex, uv) - sampleLuma(dstTex, uv + shift));
                float s1 = abs(sampleLuma(srcTex, uv + vec2(stepUv.x, 0.0)) - sampleLuma(dstTex, uv + shift + vec2(stepUv.x, 0.0)));
                float s2 = abs(sampleLuma(srcTex, uv - vec2(stepUv.x, 0.0)) - sampleLuma(dstTex, uv + shift - vec2(stepUv.x, 0.0)));
                float s3 = abs(sampleLuma(srcTex, uv + vec2(0.0, stepUv.y)) - sampleLuma(dstTex, uv + shift + vec2(0.0, stepUv.y)));
                float s4 = abs(sampleLuma(srcTex, uv - vec2(0.0, stepUv.y)) - sampleLuma(dstTex, uv + shift - vec2(0.0, stepUv.y)));
                return (s0 * 2.0 + s1 + s2 + s3 + s4) * 0.16667;
            }

            void main() {
                float bestFwd = 10.0;
                float bestBwd = 10.0;
                vec2 bestFwdShift = vec2(0.0);
                vec2 bestBwdShift = vec2(0.0);
                vec2 searchStep = uTexelStep * 1.5;

                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        vec2 shift = vec2(float(dx), float(dy)) * searchStep;
                        float reg = length(shift) * 0.18;
                        float sadF = patchSad(uPrevTex, uCurrTex, vTexCoord, shift, uTexelStep) + reg;
                        if (sadF < bestFwd) {
                            bestFwd = sadF;
                            bestFwdShift = shift;
                        }
                        float sadB = patchSad(uCurrTex, uPrevTex, vTexCoord, shift, uTexelStep) + reg;
                        if (sadB < bestBwd) {
                            bestBwd = sadB;
                            bestBwdShift = shift;
                        }
                    }
                }

                vec2 encFwd = clamp(bestFwdShift / (uMaxFlowUv * 2.0) + 0.5, 0.0, 1.0);
                vec2 encBwd = clamp(bestBwdShift / (uMaxFlowUv * 2.0) + 0.5, 0.0, 1.0);
                gl_FragColor = vec4(encFwd, encBwd);
            }
        """

        private const val REFINE_FLOW_FRAGMENT_SHADER = """
            precision highp float;
            uniform sampler2D uPrevTex;
            uniform sampler2D uCurrTex;
            uniform sampler2D uCoarseFlowTex;
            uniform vec2 uTexelStep;
            uniform float uMaxFlowUv;
            varying vec2 vTexCoord;

            float sampleLuma(sampler2D tex, vec2 uv) {
                vec3 c = texture2D(tex, clamp(uv, 0.0, 1.0)).rgb;
                return dot(c, vec3(0.299, 0.587, 0.114));
            }

            float patchSad(sampler2D srcTex, sampler2D dstTex, vec2 uv, vec2 shift, vec2 stepUv) {
                float s0 = abs(sampleLuma(srcTex, uv) - sampleLuma(dstTex, uv + shift));
                float s1 = abs(sampleLuma(srcTex, uv + vec2(stepUv.x, 0.0)) - sampleLuma(dstTex, uv + shift + vec2(stepUv.x, 0.0)));
                float s2 = abs(sampleLuma(srcTex, uv - vec2(stepUv.x, 0.0)) - sampleLuma(dstTex, uv + shift - vec2(stepUv.x, 0.0)));
                float s3 = abs(sampleLuma(srcTex, uv + vec2(0.0, stepUv.y)) - sampleLuma(dstTex, uv + shift + vec2(0.0, stepUv.y)));
                float s4 = abs(sampleLuma(srcTex, uv - vec2(0.0, stepUv.y)) - sampleLuma(dstTex, uv + shift - vec2(0.0, stepUv.y)));
                return (s0 * 2.0 + s1 + s2 + s3 + s4) * 0.16667;
            }

            void main() {
                vec4 coarse = texture2D(uCoarseFlowTex, vTexCoord);
                vec2 baseFwd = (coarse.rg - 0.5) * (uMaxFlowUv * 2.0);
                vec2 baseBwd = (coarse.ba - 0.5) * (uMaxFlowUv * 2.0);

                float bestFwd = 10.0;
                float bestBwd = 10.0;
                vec2 bestFwdShift = baseFwd;
                vec2 bestBwdShift = baseBwd;

                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        vec2 delta = vec2(float(dx), float(dy)) * uTexelStep;
                        vec2 candF = clamp(baseFwd + delta, vec2(-uMaxFlowUv), vec2(uMaxFlowUv));
                        float sadF = patchSad(uPrevTex, uCurrTex, vTexCoord, candF, uTexelStep) + length(candF) * 0.12;
                        if (sadF < bestFwd) {
                            bestFwd = sadF;
                            bestFwdShift = candF;
                        }
                        vec2 candB = clamp(baseBwd + delta, vec2(-uMaxFlowUv), vec2(uMaxFlowUv));
                        float sadB = patchSad(uCurrTex, uPrevTex, vTexCoord, candB, uTexelStep) + length(candB) * 0.12;
                        if (sadB < bestBwd) {
                            bestBwd = sadB;
                            bestBwdShift = candB;
                        }
                    }
                }

                // Suppress wild mismatched vectors on scene cuts
                if (bestFwd > 0.24 && bestBwd > 0.24) {
                    bestFwdShift = vec2(0.0);
                    bestBwdShift = vec2(0.0);
                }

                vec2 encFwd = clamp(bestFwdShift / (uMaxFlowUv * 2.0) + 0.5, 0.0, 1.0);
                vec2 encBwd = clamp(bestBwdShift / (uMaxFlowUv * 2.0) + 0.5, 0.0, 1.0);
                gl_FragColor = vec4(encFwd, encBwd);
            }
        """

        private const val SMOOTH_FLOW_FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uFlowTex;
            uniform vec2 uTexelStep;
            varying vec2 vTexCoord;

            void main() {
                vec4 sum = texture2D(uFlowTex, vTexCoord) * 4.0;
                sum += texture2D(uFlowTex, clamp(vTexCoord + vec2(uTexelStep.x, 0.0), 0.0, 1.0));
                sum += texture2D(uFlowTex, clamp(vTexCoord - vec2(uTexelStep.x, 0.0), 0.0, 1.0));
                sum += texture2D(uFlowTex, clamp(vTexCoord + vec2(0.0, uTexelStep.y), 0.0, 1.0));
                sum += texture2D(uFlowTex, clamp(vTexCoord - vec2(0.0, uTexelStep.y), 0.0, 1.0));
                sum += texture2D(uFlowTex, clamp(vTexCoord + vec2(uTexelStep.x, uTexelStep.y), 0.0, 1.0)) * 0.5;
                sum += texture2D(uFlowTex, clamp(vTexCoord + vec2(-uTexelStep.x, uTexelStep.y), 0.0, 1.0)) * 0.5;
                sum += texture2D(uFlowTex, clamp(vTexCoord + vec2(uTexelStep.x, -uTexelStep.y), 0.0, 1.0)) * 0.5;
                sum += texture2D(uFlowTex, clamp(vTexCoord + vec2(-uTexelStep.x, -uTexelStep.y), 0.0, 1.0)) * 0.5;
                gl_FragColor = sum * 0.1;
            }
        """

        private const val FLOW_WARP_FRAGMENT_SHADER = """
            precision highp float;
            uniform sampler2D uPrevTex;
            uniform sampler2D uCurrTex;
            uniform sampler2D uFlowTex;
            uniform float uBlendAlpha;
            uniform float uMaxFlowUv;
            uniform float uConsistencyGain;
            varying vec2 vTexCoord;

            void main() {
                float a = clamp(uBlendAlpha, 0.0, 1.0);
                vec4 encoded = texture2D(uFlowTex, vTexCoord);
                vec2 fwd = (encoded.rg - 0.5) * (uMaxFlowUv * 2.0);
                vec2 bwd = (encoded.ba - 0.5) * (uMaxFlowUv * 2.0);

                // Forward-backward consistency dampens warping at occluded/disoccluded edges
                float incons = length(fwd + bwd) / max(uMaxFlowUv * 0.45, 0.001);
                float conf = clamp(1.0 - incons * uConsistencyGain, 0.15, 1.0);

                vec2 uvPrev = clamp(vTexCoord - fwd * (a * conf), 0.0, 1.0);
                vec2 uvCurr = clamp(vTexCoord - bwd * ((1.0 - a) * conf), 0.0, 1.0);

                vec4 cPrev = texture2D(uPrevTex, uvPrev);
                vec4 cCurr = texture2D(uCurrTex, uvCurr);

                // Occlusion & scene-cut guard: pull smoothly toward nearest frame on large photometric mismatch
                float photoErr = length(cPrev.rgb - cCurr.rgb);
                float pull = clamp((photoErr - 0.28) / 0.35, 0.0, 1.0);
                float nearest = a < 0.5 ? 0.0 : 1.0;
                float effAlpha = mix(a, nearest, pull);

                gl_FragColor = mix(cPrev, cCurr, effAlpha);
            }
        """
    }
}
