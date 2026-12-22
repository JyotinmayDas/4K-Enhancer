package com.example.engine

import android.content.Context
import android.opengl.GLES20
import android.os.Process
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.model.CinemaLutParams
import com.example.model.DeblurMode
import com.example.model.EnhancementConfig
import com.example.model.PerformanceMode
import com.example.model.StabilizationMode
import com.example.model.TargetResolution
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Custom OpenGL ES 2.0 Media3 video effect that performs real GPU-accelerated:
 * 1. Aspect-ratio-preserving upscaling to 2K (2560x1440 max) or 4K (3840x2160 max)
 * 2. FFmpeg 'deshake'-style block-matching video stabilization with border-safe sub-pixel compensation
 * 3. Lanczos resampling kernel (with low-power fast kernel in Battery Saver mode)
 * 4. Edge-preserving spatial denoise (hqdn3d-inspired bilateral filter)
 * 5. Unsharp mask sharpening with halo suppression
 * 6. Brightness, Contrast, Rec.709 Saturation & Warmth grading
 * 7. Real CPU thread-priority tuning & thermal-aware GPU frame pacing to prevent overheating
 */
@OptIn(UnstableApi::class)
class UltraEnhanceGlEffect(
    private val targetResolution: TargetResolution,
    private val config: EnhancementConfig,
    private val thermalMonitor: ThermalMonitor
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return UltraEnhanceShaderProgram(
            useHdr = useHdr,
            targetResolution = targetResolution,
            config = config,
            thermalMonitor = thermalMonitor
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false

    companion object {
        internal fun uploadCubeLutAtlasTexture(lut: com.example.model.CubeLut3D): Int {
            return runCatching {
                val atlasW = lut.size * lut.size
                val atlasH = lut.size
                val buffer = lut.toAtlasRgbaBuffer()
                val texIds = IntArray(1)
                GLES20.glGenTextures(1, texIds, 0)
                val texId = texIds[0]
                if (texId == 0) return 0
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
                GLES20.glTexImage2D(
                    GLES20.GL_TEXTURE_2D,
                    0,
                    GLES20.GL_RGBA,
                    atlasW,
                    atlasH,
                    0,
                    GLES20.GL_RGBA,
                    GLES20.GL_UNSIGNED_BYTE,
                    buffer
                )
                texId
            }.getOrDefault(0)
        }

        internal const val ENHANCE_VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
            }
        """

        internal const val ENHANCE_FRAGMENT_SHADER = """
            precision highp float;
            uniform sampler2D uTexSampler;
            uniform sampler2D uTemporalPrevTex;
            uniform float uTemporalDenoise;
            uniform float uHasTemporalPrev;
            uniform vec2 uSourceSize;
            uniform vec4 uCropRect;
            uniform float uRotationSteps;
            uniform vec2 uFlip;
            uniform vec2 uDeshakeOffset;
            uniform float uDeshakeScale;
            uniform float uDeblurAmount;
            uniform vec2 uMotionDir;
            uniform float uMotionMagnitude;
            uniform float uLanczosEnabled;
            uniform float uEcoKernel;
            uniform float uSharpen;
            uniform float uDenoise;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uBrightness;
            uniform float uWarmth;
            uniform float uLutEnabled;
            uniform float uLutIntensity;
            uniform vec3 uLutRow0;
            uniform vec3 uLutRow1;
            uniform vec3 uLutRow2;
            uniform vec3 uLutShadowTint;
            uniform vec3 uLutHighlightTint;
            uniform vec3 uLutLiftCurveSat;
            uniform vec4 uLutToneLow;
            uniform float uLutToneTop;
            uniform vec4 uLutSatLow;
            uniform float uLutSatTop;
            uniform sampler2D uLut3dTex;
            uniform float uLut3dEnabled;
            uniform float uLut3dSize;
            uniform vec3 uLut3dDomainMin;
            uniform vec3 uLut3dDomainMax;
            varying vec2 vTexSamplingCoord;

            const float PI = 3.14159265359;

            float sinc(float x) {
                float ax = abs(x);
                if (ax < 0.0001) {
                    return 1.0;
                }
                float pix = PI * x;
                return sin(pix) / pix;
            }

            float lanczos2(float x) {
                float ax = abs(x);
                if (ax >= 2.0) {
                    return 0.0;
                }
                return sinc(x) * sinc(x * 0.5);
            }

            // Optimized separable-weight 4x4 Lanczos2 (8 sinc evaluations instead of 32)
            vec3 sampleLanczosFull(vec2 uv) {
                vec2 invSize = 1.0 / uSourceSize;
                vec2 srcPos = uv * uSourceSize - 0.5;
                vec2 base = floor(srcPos);
                vec2 frac = srcPos - base;

                float wx0 = lanczos2(-1.0 - frac.x);
                float wx1 = lanczos2( 0.0 - frac.x);
                float wx2 = lanczos2( 1.0 - frac.x);
                float wx3 = lanczos2( 2.0 - frac.x);
                float wxSum = wx0 + wx1 + wx2 + wx3;
                if (abs(wxSum) > 0.0001) {
                    float invWx = 1.0 / wxSum;
                    wx0 *= invWx; wx1 *= invWx; wx2 *= invWx; wx3 *= invWx;
                }

                float wy0 = lanczos2(-1.0 - frac.y);
                float wy1 = lanczos2( 0.0 - frac.y);
                float wy2 = lanczos2( 1.0 - frac.y);
                float wy3 = lanczos2( 2.0 - frac.y);
                float wySum = wy0 + wy1 + wy2 + wy3;
                if (abs(wySum) > 0.0001) {
                    float invWy = 1.0 / wySum;
                    wy0 *= invWy; wy1 *= invWy; wy2 *= invWy; wy3 *= invWy;
                }

                float x0 = clamp((base.x - 0.5) * invSize.x, 0.0, 1.0);
                float x1 = clamp((base.x + 0.5) * invSize.x, 0.0, 1.0);
                float x2 = clamp((base.x + 1.5) * invSize.x, 0.0, 1.0);
                float x3 = clamp((base.x + 2.5) * invSize.x, 0.0, 1.0);

                float y0 = clamp((base.y - 0.5) * invSize.y, 0.0, 1.0);
                float y1 = clamp((base.y + 0.5) * invSize.y, 0.0, 1.0);
                float y2 = clamp((base.y + 1.5) * invSize.y, 0.0, 1.0);
                float y3 = clamp((base.y + 2.5) * invSize.y, 0.0, 1.0);

                vec3 r0 = texture2D(uTexSampler, vec2(x0, y0)).rgb * wx0
                        + texture2D(uTexSampler, vec2(x1, y0)).rgb * wx1
                        + texture2D(uTexSampler, vec2(x2, y0)).rgb * wx2
                        + texture2D(uTexSampler, vec2(x3, y0)).rgb * wx3;
                vec3 r1 = texture2D(uTexSampler, vec2(x0, y1)).rgb * wx0
                        + texture2D(uTexSampler, vec2(x1, y1)).rgb * wx1
                        + texture2D(uTexSampler, vec2(x2, y1)).rgb * wx2
                        + texture2D(uTexSampler, vec2(x3, y1)).rgb * wx3;
                vec3 r2 = texture2D(uTexSampler, vec2(x0, y2)).rgb * wx0
                        + texture2D(uTexSampler, vec2(x1, y2)).rgb * wx1
                        + texture2D(uTexSampler, vec2(x2, y2)).rgb * wx2
                        + texture2D(uTexSampler, vec2(x3, y2)).rgb * wx3;
                vec3 r3 = texture2D(uTexSampler, vec2(x0, y3)).rgb * wx0
                        + texture2D(uTexSampler, vec2(x1, y3)).rgb * wx1
                        + texture2D(uTexSampler, vec2(x2, y3)).rgb * wx2
                        + texture2D(uTexSampler, vec2(x3, y3)).rgb * wx3;

                return clamp(r0 * wy0 + r1 * wy1 + r2 * wy2 + r3 * wy3, 0.0, 1.0);
            }

            // Lightweight 5-tap sharpened cross-resampler used in Battery Saver mode (~70% fewer texture fetches)
            vec3 sampleLanczosEco(vec2 uv, vec3 c, vec3 l, vec3 r, vec3 u, vec3 d) {
                vec3 edgeEnhancement = c * 1.32 - (l + r + u + d) * 0.08;
                return clamp(edgeEnhancement, 0.0, 1.0);
            }

            // Motion-adaptive, shadow-boosted temporal denoise for grainy low-light video
            vec3 applyTemporalDenoise(vec3 curr, vec2 uv) {
                vec3 prev = texture2D(uTemporalPrevTex, uv).rgb;
                float currLuma = dot(curr, vec3(0.2126, 0.7152, 0.0722));
                float prevLuma = dot(prev, vec3(0.2126, 0.7152, 0.0722));
                float invL = 1.0 - currLuma;
                // Low-light shadows carry heavier shot noise, so relax rejection slightly in dark regions
                float shadowBoost = 1.0 + invL * invL * 1.15;
                float dL = currLuma - prevLuma;
                vec3 dChroma = (curr - vec3(currLuma)) - (prev - vec3(prevLuma));
                float sigmaL = (0.0018 + uTemporalDenoise * 0.0115) * shadowBoost;
                float sigmaC = (0.0035 + uTemporalDenoise * 0.0180) * shadowBoost;
                float dist = (dL * dL) / sigmaL + dot(dChroma, dChroma) / sigmaC;
                float motionGate = exp(-dist);
                float maxBlend = clamp(0.18 + uTemporalDenoise * 0.64, 0.0, 0.82);
                return mix(curr, prev, motionGate * maxBlend);
            }

            float lutKnotAt(int idx, vec4 lowKnots, float topKnot) {
                if (idx <= 0) return lowKnots.x;
                if (idx == 1) return lowKnots.y;
                if (idx == 2) return lowKnots.z;
                if (idx == 3) return lowKnots.w;
                return topKnot;
            }

            float eval5PointCurve(float x, vec4 lowKnots, float topKnot, float minY, float maxY) {
                float cx = clamp(x, 0.0, 1.0);
                float scaled = cx * 4.0;
                int idx = int(clamp(floor(scaled), 0.0, 3.0));
                float u = clamp(scaled - float(idx), 0.0, 1.0);
                float prev = lutKnotAt(idx - 1, lowKnots, topKnot);
                float a = lutKnotAt(idx, lowKnots, topKnot);
                float b = lutKnotAt(idx + 1, lowKnots, topKnot);
                float next = lutKnotAt(idx + 2, lowKnots, topKnot);
                float m0 = (idx == 0) ? (b - a) : 0.5 * (b - prev);
                float m1 = (idx == 3) ? (b - a) : 0.5 * (next - a);
                float u2 = u * u;
                float u3 = u2 * u;
                float h00 = 2.0 * u3 - 3.0 * u2 + 1.0;
                float h10 = u3 - 2.0 * u2 + u;
                float h01 = -2.0 * u3 + 3.0 * u2;
                float h11 = u3 - u2;
                return clamp(h00 * a + h10 * m0 + h01 * b + h11 * m1, minY, maxY);
            }

            // Cinema LUT color matrix + split-tone + saturation curve + tone curve + filmic S-curve + matte lift
            vec3 applyCinemaLut(vec3 c) {
                float baseLuma = dot(c, vec3(0.2126, 0.7152, 0.0722));
                vec3 graded = clamp(
                    vec3(
                        dot(uLutRow0, c),
                        dot(uLutRow1, c),
                        dot(uLutRow2, c)
                    ),
                    0.0,
                    1.0
                );
                float invLuma = 1.0 - baseLuma;
                float shW = invLuma * invLuma;
                float hiW = baseLuma * baseLuma;
                graded = clamp(graded + uLutShadowTint * shW + uLutHighlightTint * hiW, 0.0, 1.0);

                float gLuma = dot(graded, vec3(0.2126, 0.7152, 0.0722));
                float satCurveMult = eval5PointCurve(gLuma, uLutSatLow, uLutSatTop, 0.0, 2.0);
                float effSat = clamp(uLutLiftCurveSat.z * satCurveMult, 0.0, 2.2);
                graded = clamp(mix(vec3(gLuma), graded, effSat), 0.0, 1.0);

                graded.r = eval5PointCurve(graded.r, uLutToneLow, uLutToneTop, 0.0, 1.0);
                graded.g = eval5PointCurve(graded.g, uLutToneLow, uLutToneTop, 0.0, 1.0);
                graded.b = eval5PointCurve(graded.b, uLutToneLow, uLutToneTop, 0.0, 1.0);

                float curveAmt = uLutLiftCurveSat.y;
                if (curveAmt > 0.001) {
                    vec3 sCurve = graded * graded * (vec3(3.0) - 2.0 * graded);
                    graded = mix(graded, sCurve, curveAmt);
                }

                float fadeLift = uLutLiftCurveSat.x;
                if (fadeLift > 0.0001) {
                    graded = clamp(graded * (1.0 - fadeLift) + vec3(fadeLift), 0.0, 1.0);
                }

                return mix(c, graded, clamp(uLutIntensity, 0.0, 1.0));
            }

            // Hardware-filtered 2D-atlas 3D .cube LUT lookup with manual blue-slice interpolation
            vec3 applyCubeLut3D(vec3 c) {
                vec3 domSpan = max(uLut3dDomainMax - uLut3dDomainMin, vec3(0.0001));
                vec3 normC = clamp((c - uLut3dDomainMin) / domSpan, 0.0, 1.0);
                float size = max(uLut3dSize, 2.0);
                float maxIdx = size - 1.0;
                float bluePos = normC.b * maxIdx;
                float bSlice0 = floor(bluePos);
                float bSlice1 = min(bSlice0 + 1.0, maxIdx);
                float bFrac = bluePos - bSlice0;

                float atlasW = size * size;
                float xInner = normC.r * maxIdx + 0.5;
                float vCoord = (normC.g * maxIdx + 0.5) / size;
                float u0 = (bSlice0 * size + xInner) / atlasW;
                float u1 = (bSlice1 * size + xInner) / atlasW;

                vec3 sample0 = texture2D(uLut3dTex, vec2(u0, vCoord)).rgb;
                vec3 sample1 = texture2D(uLut3dTex, vec2(u1, vCoord)).rgb;
                vec3 graded = mix(sample0, sample1, bFrac);
                return mix(c, graded, clamp(uLutIntensity, 0.0, 1.0));
            }

            void main() {
                // Convert OpenGL bottom-up UV to intuitive top-down coordinates
                vec2 td = vec2(clamp(vTexSamplingCoord.x, 0.0, 1.0), 1.0 - clamp(vTexSamplingCoord.y, 0.0, 1.0));

                // Apply Flip H / Flip V
                if (uFlip.x > 0.5) td.x = 1.0 - td.x;
                if (uFlip.y > 0.5) td.y = 1.0 - td.y;

                // Apply clockwise 90-degree rotation steps
                if (uRotationSteps > 0.5 && uRotationSteps < 1.5) {
                    td = vec2(td.y, 1.0 - td.x);
                } else if (uRotationSteps >= 1.5 && uRotationSteps < 2.5) {
                    td = vec2(1.0 - td.x, 1.0 - td.y);
                } else if (uRotationSteps >= 2.5) {
                    td = vec2(1.0 - td.y, td.x);
                }

                // Map into normalized top-down Crop subrect, convert back to OpenGL UV,
                // then apply FFmpeg deshake-style sub-pixel stabilization & border-safe zoom
                vec2 croppedTd = uCropRect.xy + td * uCropRect.zw;
                vec2 baseUv = vec2(croppedTd.x, 1.0 - croppedTd.y);
                vec2 uv = clamp((baseUv - vec2(0.5)) * uDeshakeScale + vec2(0.5) + uDeshakeOffset, 0.0, 1.0);
                vec2 stepUv = 1.0 / uSourceSize;
                vec3 centerSample = texture2D(uTexSampler, uv).rgb;

                // Only fetch 4-connected neighbors when eco-Lanczos, spatial denoise, or sharpen needs them
                bool needCross = (uLanczosEnabled > 0.5 && uEcoKernel > 0.5) || (uDenoise > 0.005) || (uSharpen > 0.005);
                vec3 nLeft = centerSample;
                vec3 nRight = centerSample;
                vec3 nUp = centerSample;
                vec3 nDown = centerSample;
                if (needCross) {
                    nLeft  = texture2D(uTexSampler, clamp(uv + vec2(-stepUv.x, 0.0), 0.0, 1.0)).rgb;
                    nRight = texture2D(uTexSampler, clamp(uv + vec2( stepUv.x, 0.0), 0.0, 1.0)).rgb;
                    nUp    = texture2D(uTexSampler, clamp(uv + vec2(0.0, -stepUv.y), 0.0, 1.0)).rgb;
                    nDown  = texture2D(uTexSampler, clamp(uv + vec2(0.0,  stepUv.y), 0.0, 1.0)).rgb;
                }

                // 1. Lanczos upscaling (optimized separable 16-tap or lightweight eco kernel)
                vec3 color;
                if (uLanczosEnabled > 0.5) {
                    color = (uEcoKernel > 0.5)
                        ? sampleLanczosEco(uv, centerSample, nLeft, nRight, nUp, nDown)
                        : sampleLanczosFull(uv);
                } else {
                    color = centerSample;
                }

                // 1b. AI-style motion-adaptive temporal denoise BEFORE sharpening so grain is never amplified
                if (uHasTemporalPrev > 0.5 && uTemporalDenoise > 0.005) {
                    color = applyTemporalDenoise(color, uv);
                }

                // 2. Edge-preserving spatial denoise (bilateral weighting)
                if (uDenoise > 0.005) {
                    float sigma = 0.004 + uDenoise * 0.025;
                    vec3 dL = nLeft - color;
                    vec3 dR = nRight - color;
                    vec3 dU = nUp - color;
                    vec3 dD = nDown - color;

                    float wL = exp(-dot(dL, dL) / sigma);
                    float wR = exp(-dot(dR, dR) / sigma);
                    float wU = exp(-dot(dU, dU) / sigma);
                    float wD = exp(-dot(dD, dD) / sigma);

                    float wSum = 1.0 + wL + wR + wU + wD;
                    vec3 denoised = (color + nLeft * wL + nRight * wR + nUp * wU + nDown * wD) / wSum;
                    color = mix(color, denoised, clamp(uDenoise * 0.72, 0.0, 0.85));
                }

                // 2b. Directional Motion De-Blur & Multi-Radius Unsharp Refinement
                // Targets handheld smear along the estimated frame motion axis with noise coring & halo clamping
                if (uDeblurAmount > 0.005) {
                    vec2 dir = uMotionDir;
                    float dirLen = length(dir);
                    if (dirLen < 0.01) {
                        dir = vec2(1.0, 0.0);
                    } else {
                        dir /= dirLen;
                    }
                    vec2 ortho = vec2(-dir.y, dir.x);
                    vec2 dirStep = dir * stepUv;
                    vec2 orthoStep = ortho * stepUv;

                    // Adaptive deconvolution radius scales with actual frame-to-frame motion speed
                    float r1 = 1.25 + uMotionMagnitude * 1.45;
                    vec3 mPos1 = texture2D(uTexSampler, clamp(uv + dirStep * r1, 0.0, 1.0)).rgb;
                    vec3 mNeg1 = texture2D(uTexSampler, clamp(uv - dirStep * r1, 0.0, 1.0)).rgb;

                    vec3 motionPsf;
                    vec3 orthoAvg = (
                        texture2D(uTexSampler, clamp(uv + orthoStep * 1.35, 0.0, 1.0)).rgb +
                        texture2D(uTexSampler, clamp(uv - orthoStep * 1.35, 0.0, 1.0)).rgb
                    ) * 0.5;

                    if (uEcoKernel > 0.5) {
                        // Fast 3-tap directional PSF kernel for Battery Saver mode
                        motionPsf = color * 0.44 + (mPos1 + mNeg1) * 0.28;
                    } else {
                        // Full 5-tap directional PSF + wide orthogonal refinement for high-precision de-blur
                        float r2 = 2.50 + uMotionMagnitude * 2.40;
                        vec3 mPos2 = texture2D(uTexSampler, clamp(uv + dirStep * r2, 0.0, 1.0)).rgb;
                        vec3 mNeg2 = texture2D(uTexSampler, clamp(uv - dirStep * r2, 0.0, 1.0)).rgb;
                        motionPsf = color * 0.30 + (mPos1 + mNeg1) * 0.23 + (mPos2 + mNeg2) * 0.12;
                    }

                    // Blend directional motion PSF (weighted higher when camera is moving) with radial defocus blur
                    float dirBias = mix(0.55, 0.85, uMotionMagnitude);
                    vec3 radialPsf = color * 0.40 + (mPos1 + mNeg1) * 0.15 + orthoAvg * 0.30;
                    vec3 combinedPsf = mix(radialPsf, motionPsf, dirBias);

                    vec3 residual = color - combinedPsf;
                    float lumaRes = dot(residual, vec3(0.2126, 0.7152, 0.0722));
                    // Adaptive noise coring prevents grain amplification in flat sky/skin areas
                    float edgeGate = smoothstep(0.008, 0.038, abs(lumaRes));

                    // Luma-dominant deconvolution gain with dynamic motion boost & anti-ringing clamp
                    float gain = uDeblurAmount * (1.25 + uMotionMagnitude * 0.95) * edgeGate;
                    vec3 lumaDelta = vec3(clamp(lumaRes * gain, -0.24, 0.24));
                    vec3 chromaDelta = clamp((residual - vec3(lumaRes)) * (gain * 0.35), vec3(-0.08), vec3(0.08));

                    // Soft envelope clamping around local neighborhood to eliminate harsh white/black halos
                    vec3 envMin = min(color, min(min(mPos1, mNeg1), orthoAvg)) - vec3(0.09 * uDeblurAmount);
                    vec3 envMax = max(color, max(max(mPos1, mNeg1), orthoAvg)) + vec3(0.09 * uDeblurAmount);
                    color = clamp(clamp(color + lumaDelta + chromaDelta, envMin, envMax), 0.0, 1.0);
                }

                // 3. Unsharp mask sharpening with soft halo clamping
                if (uSharpen > 0.005) {
                    vec3 blur;
                    if (uEcoKernel > 0.5) {
                        blur = (color * 4.0 + nLeft + nRight + nUp + nDown) / 8.0;
                    } else {
                        vec3 nTL = texture2D(uTexSampler, clamp(uv + vec2(-stepUv.x, -stepUv.y), 0.0, 1.0)).rgb;
                        vec3 nTR = texture2D(uTexSampler, clamp(uv + vec2( stepUv.x, -stepUv.y), 0.0, 1.0)).rgb;
                        vec3 nBL = texture2D(uTexSampler, clamp(uv + vec2(-stepUv.x,  stepUv.y), 0.0, 1.0)).rgb;
                        vec3 nBR = texture2D(uTexSampler, clamp(uv + vec2( stepUv.x,  stepUv.y), 0.0, 1.0)).rgb;
                        blur = (color * 4.0 + (nLeft + nRight + nUp + nDown) * 2.0 + (nTL + nTR + nBL + nBR)) / 16.0;
                    }
                    vec3 detail = clamp(color - blur, vec3(-0.22), vec3(0.22));
                    color = clamp(color + detail * (uSharpen * 1.45), 0.0, 1.0);
                }

                // 4. Brightness, Contrast, Rec.709 Luma-Preserving Saturation & Warmth
                color += vec3(uBrightness);
                color = (color - vec3(0.5)) * uContrast + vec3(0.5);
                float luma = dot(color, vec3(0.2126, 0.7152, 0.0722));
                color = mix(vec3(luma), color, uSaturation);
                color.r += uWarmth * 0.16;
                color.g += uWarmth * 0.03;
                color.b -= uWarmth * 0.16;
                color = clamp(color, 0.0, 1.0);

                // 5. Cinema LUT look transformation (true 3D .cube atlas takes precedence over parametric matrix)
                if (uLut3dEnabled > 0.5 && uLutIntensity > 0.005) {
                    color = applyCubeLut3D(color);
                } else if (uLutEnabled > 0.5 && uLutIntensity > 0.005) {
                    color = applyCinemaLut(color);
                }

                gl_FragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
            }
        """
    }
}

@OptIn(UnstableApi::class)
private class UltraEnhanceShaderProgram(
    useHdr: Boolean,
    private val targetResolution: TargetResolution,
    private val config: EnhancementConfig,
    private val thermalMonitor: ThermalMonitor
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity = */ 3) {

    private val glProgram: GlProgram = try {
        GlProgram(UltraEnhanceGlEffect.ENHANCE_VERTEX_SHADER, UltraEnhanceGlEffect.ENHANCE_FRAGMENT_SHADER).also { program ->
            program.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
        }
    } catch (e: GlUtil.GlException) {
        throw VideoFrameProcessingException(e)
    }

    private val deshakeEnabled: Boolean = config.stabilizationMode != StabilizationMode.OFF
    private val deblurEnabled: Boolean = config.deblurMode != DeblurMode.OFF && config.effectiveDeblur > 0.01f
    private val temporalDenoiseEnabled: Boolean = config.effectiveTemporalDenoise > 0.005f
    private val needsMotionAnalysis: Boolean = deshakeEnabled || deblurEnabled
    private val deshakeEstimator: DeshakeMotionEstimator? = if (needsMotionAnalysis) {
        DeshakeMotionEstimator(
            mode = config.stabilizationMode,
            trackMotionForDeblur = deblurEnabled
        )
    } else null

    private var analysisProgram: GlProgram? = null
    private var analysisFboId: Int = 0
    private var analysisTexId: Int = 0
    private var analysisBuffer: ByteBuffer? = null
    private var analysisBytes: ByteArray? = null

    private var temporalCopyProgram: GlProgram? = null
    private var temporalHistoryFboId: Int = 0
    private var temporalHistoryTexId: Int = 0
    private var temporalHistoryWidth: Int = 0
    private var temporalHistoryHeight: Int = 0
    private var hasTemporalHistory: Boolean = false

    private val activeCubeLut = config.activeCubeLut
    private var cubeLutTexId: Int = 0
    private var cubeLutUploadAttempted: Boolean = false

    private val savedFbo = IntArray(1)
    private val savedViewport = IntArray(4)

    private var sourceWidth: Int = 1
    private var sourceHeight: Int = 1
    private var outputWidth: Int = 1
    private var outputHeight: Int = 1
    private var threadPriorityConfigured = false
    private var lastThermalPollMs = 0L
    private var cachedCooldownMs = 0L

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        sourceWidth = inputWidth.coerceAtLeast(1)
        sourceHeight = inputHeight.coerceAtLeast(1)
        deshakeEstimator?.reset()
        hasTemporalHistory = false
        val (editedW, editedH) = config.computeEditedSourceDimensions(sourceWidth, sourceHeight)
        val (outW, outH) = targetResolution.computeOutputDimensions(editedW, editedH)
        outputWidth = outW
        outputHeight = outH
        return Size(outputWidth, outputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val frameStartNs = System.nanoTime()
        applyCpuThreadPriorityIfNeeded()
        val useEcoKernel = config.resolvePowerProfile().useLightweightGpuKernel
        val crop = config.cropRect
        val rotSteps = ((((config.rotationDegrees % 360) + 360) % 360) / 90).toFloat()
        val motionInfo = if (needsMotionAnalysis) computeDeshakeTransform(inputTexId) else DeshakeTransform()

        val useTemporal = temporalDenoiseEnabled && ensureTemporalHistoryResources(sourceWidth, sourceHeight)
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex = */ 0)
            glProgram.setSamplerTexIdUniform(
                "uTemporalPrevTex",
                if (useTemporal && hasTemporalHistory) temporalHistoryTexId else inputTexId,
                /* texUnitIndex = */ 1
            )
            glProgram.setFloatUniform("uTemporalDenoise", config.effectiveTemporalDenoise)
            glProgram.setFloatUniform("uHasTemporalPrev", if (useTemporal && hasTemporalHistory) 1f else 0f)
            glProgram.setFloatsUniform(
                "uSourceSize",
                floatArrayOf(sourceWidth.toFloat(), sourceHeight.toFloat())
            )
            glProgram.setFloatsUniform(
                "uCropRect",
                floatArrayOf(crop.left, crop.top, crop.widthFraction, crop.heightFraction)
            )
            glProgram.setFloatUniform("uRotationSteps", rotSteps)
            glProgram.setFloatsUniform(
                "uFlip",
                floatArrayOf(
                    if (config.flipHorizontal) 1f else 0f,
                    if (config.flipVertical) 1f else 0f
                )
            )
            glProgram.setFloatsUniform(
                "uDeshakeOffset",
                floatArrayOf(motionInfo.offsetU, motionInfo.offsetV)
            )
            glProgram.setFloatUniform("uDeshakeScale", motionInfo.zoomScale)
            glProgram.setFloatUniform("uDeblurAmount", config.effectiveDeblur)
            glProgram.setFloatsUniform(
                "uMotionDir",
                floatArrayOf(motionInfo.motionDirU, motionInfo.motionDirV)
            )
            glProgram.setFloatUniform("uMotionMagnitude", motionInfo.motionMagnitude)
            glProgram.setFloatUniform("uLanczosEnabled", if (config.lanczosEnabled) 1f else 0f)
            glProgram.setFloatUniform("uEcoKernel", if (useEcoKernel) 1f else 0f)
            glProgram.setFloatUniform("uSharpen", config.effectiveSharpen)
            glProgram.setFloatUniform("uDenoise", config.effectiveDenoise)
            glProgram.setFloatUniform("uContrast", config.effectiveContrast)
            glProgram.setFloatUniform("uSaturation", config.effectiveSaturation)
            glProgram.setFloatUniform("uBrightness", config.effectiveBrightness)
            glProgram.setFloatUniform("uWarmth", config.effectiveWarmth)
            val lutActive = config.isLutActive
            val cubeLut = if (lutActive) ensureCubeLutTexture() else null
            val useCubeLut = lutActive && cubeLut != null && cubeLutTexId != 0
            val lutParams = config.activeLutParams
            val tone = if (lutParams.toneCurve.size >= 5) lutParams.toneCurve else CinemaLutParams.IDENTITY_TONE_CURVE
            val satC = if (lutParams.saturationCurve.size >= 5) lutParams.saturationCurve else CinemaLutParams.IDENTITY_SAT_CURVE
            glProgram.setSamplerTexIdUniform(
                "uLut3dTex",
                if (useCubeLut) cubeLutTexId else inputTexId,
                /* texUnitIndex = */ 2
            )
            glProgram.setFloatUniform("uLut3dEnabled", if (useCubeLut) 1f else 0f)
            glProgram.setFloatUniform("uLut3dSize", if (useCubeLut) cubeLut!!.size.toFloat() else 2f)
            glProgram.setFloatsUniform(
                "uLut3dDomainMin",
                if (useCubeLut) cubeLut!!.domainMin else floatArrayOf(0f, 0f, 0f)
            )
            glProgram.setFloatsUniform(
                "uLut3dDomainMax",
                if (useCubeLut) cubeLut!!.domainMax else floatArrayOf(1f, 1f, 1f)
            )
            glProgram.setFloatUniform("uLutEnabled", if (lutActive && !useCubeLut) 1f else 0f)
            glProgram.setFloatUniform("uLutIntensity", if (lutActive) config.effectiveLutIntensity else 0f)
            glProgram.setFloatsUniform("uLutRow0", lutParams.row0)
            glProgram.setFloatsUniform("uLutRow1", lutParams.row1)
            glProgram.setFloatsUniform("uLutRow2", lutParams.row2)
            glProgram.setFloatsUniform("uLutShadowTint", lutParams.shadowTint)
            glProgram.setFloatsUniform("uLutHighlightTint", lutParams.highlightTint)
            glProgram.setFloatsUniform(
                "uLutLiftCurveSat",
                floatArrayOf(lutParams.fadeLift, lutParams.sCurveStrength, lutParams.lutSaturation)
            )
            glProgram.setFloatsUniform("uLutToneLow", floatArrayOf(tone[0], tone[1], tone[2], tone[3]))
            glProgram.setFloatUniform("uLutToneTop", tone[4])
            glProgram.setFloatsUniform("uLutSatLow", floatArrayOf(satC[0], satC[1], satC[2], satC[3]))
            glProgram.setFloatUniform("uLutSatTop", satC[4])
            glProgram.bindAttributesAndUniforms()

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, /* first = */ 0, /* count = */ 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }

        if (useTemporal) {
            updateTemporalHistory(inputTexId)
        }

        val renderDurationUs = ((System.nanoTime() - frameStartNs) / 1000L).coerceAtLeast(100L)
        PipelineTelemetryTracker.recordFrameProcessed(
            renderDurationUs = renderDurationUs,
            hardwareMode = config.hardwareMode,
            targetFps = config.targetFrameRate.fps
        )

        applyThermalFramePacing()
    }

    private fun ensureTemporalHistoryResources(width: Int, height: Int): Boolean {
        val safeW = width.coerceAtLeast(2)
        val safeH = height.coerceAtLeast(2)
        if (temporalHistoryFboId != 0 &&
            temporalCopyProgram != null &&
            temporalHistoryWidth == safeW &&
            temporalHistoryHeight == safeH
        ) {
            return true
        }
        releaseTemporalHistoryResources()
        return runCatching {
            val prog = GlProgram(
                UltraEnhanceGlEffect.ENHANCE_VERTEX_SHADER,
                DESHAKE_ANALYSIS_FRAGMENT_SHADER
            ).also {
                it.setBufferAttribute(
                    "aFramePosition",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                )
            }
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
                safeW,
                safeH,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                null
            )
            val fboIds = IntArray(1)
            GLES20.glGenFramebuffers(1, fboIds, 0)
            val fboId = fboIds[0]
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, savedFbo, 0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER,
                GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D,
                texId,
                0
            )
            val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, savedFbo[0])
            if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                GLES20.glDeleteFramebuffers(1, fboIds, 0)
                GLES20.glDeleteTextures(1, texIds, 0)
                prog.delete()
                return@runCatching false
            }
            temporalCopyProgram = prog
            temporalHistoryTexId = texId
            temporalHistoryFboId = fboId
            temporalHistoryWidth = safeW
            temporalHistoryHeight = safeH
            hasTemporalHistory = false
            true
        }.getOrDefault(false)
    }

    private fun updateTemporalHistory(inputTexId: Int) {
        val prog = temporalCopyProgram ?: return
        if (temporalHistoryFboId == 0) return
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, savedFbo, 0)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, savedViewport, 0)
        try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, temporalHistoryFboId)
            GLES20.glViewport(0, 0, temporalHistoryWidth, temporalHistoryHeight)
            prog.use()
            prog.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            prog.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            hasTemporalHistory = true
        } catch (_: Throwable) {
            hasTemporalHistory = false
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, savedFbo[0])
            GLES20.glViewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3])
        }
    }

    private fun releaseTemporalHistoryResources() {
        runCatching {
            temporalCopyProgram?.delete()
            temporalCopyProgram = null
            if (temporalHistoryFboId != 0) {
                GLES20.glDeleteFramebuffers(1, intArrayOf(temporalHistoryFboId), 0)
                temporalHistoryFboId = 0
            }
            if (temporalHistoryTexId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(temporalHistoryTexId), 0)
                temporalHistoryTexId = 0
            }
            temporalHistoryWidth = 0
            temporalHistoryHeight = 0
            hasTemporalHistory = false
        }
    }

    private fun ensureDeshakeAnalysisResources(): Boolean {
        if (analysisFboId != 0 && analysisProgram != null && analysisBuffer != null) {
            return true
        }
        return runCatching {
            val gridW = DeshakeMotionEstimator.DEFAULT_GRID_WIDTH
            val gridH = DeshakeMotionEstimator.DEFAULT_GRID_HEIGHT

            val prog = GlProgram(
                UltraEnhanceGlEffect.ENHANCE_VERTEX_SHADER,
                DESHAKE_ANALYSIS_FRAGMENT_SHADER
            ).also {
                it.setBufferAttribute(
                    "aFramePosition",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                )
            }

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
                gridW,
                gridH,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                null
            )

            val fboIds = IntArray(1)
            GLES20.glGenFramebuffers(1, fboIds, 0)
            val fboId = fboIds[0]

            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, savedFbo, 0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER,
                GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D,
                texId,
                0
            )
            val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, savedFbo[0])

            if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                GLES20.glDeleteFramebuffers(1, fboIds, 0)
                GLES20.glDeleteTextures(1, texIds, 0)
                prog.delete()
                return@runCatching false
            }

            val byteSize = gridW * gridH * 4
            analysisProgram = prog
            analysisTexId = texId
            analysisFboId = fboId
            analysisBuffer = ByteBuffer.allocateDirect(byteSize).order(ByteOrder.nativeOrder())
            analysisBytes = ByteArray(byteSize)
            true
        }.getOrDefault(false)
    }

    private fun computeDeshakeTransform(inputTexId: Int): DeshakeTransform {
        val estimator = deshakeEstimator ?: return DeshakeTransform()
        if (!ensureDeshakeAnalysisResources()) return DeshakeTransform()
        val prog = analysisProgram ?: return DeshakeTransform()
        val buffer = analysisBuffer ?: return DeshakeTransform()
        val bytes = analysisBytes ?: return DeshakeTransform()

        val gridW = estimator.gridWidth
        val gridH = estimator.gridHeight

        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, savedFbo, 0)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, savedViewport, 0)
        try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, analysisFboId)
            GLES20.glViewport(0, 0, gridW, gridH)

            prog.use()
            prog.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex = */ 0)
            prog.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, /* first = */ 0, /* count = */ 4)

            buffer.clear()
            GLES20.glReadPixels(
                0,
                0,
                gridW,
                gridH,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                buffer
            )
        } catch (_: Throwable) {
            return DeshakeTransform(zoomScale = config.stabilizationMode.cropZoomScale)
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, savedFbo[0])
            GLES20.glViewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3])
        }

        buffer.rewind()
        buffer.get(bytes)
        return estimator.processRgbaFrame(bytes)
    }

    private fun applyCpuThreadPriorityIfNeeded() {
        if (threadPriorityConfigured) return
        threadPriorityConfigured = true
        ProcessingThrottleController.applyCurrentThreadPriority(config.resolvePowerProfile())
    }

    private fun applyThermalFramePacing() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastThermalPollMs >= THERMAL_POLL_INTERVAL_MS || lastThermalPollMs == 0L) {
            lastThermalPollMs = now
            val snapshot = thermalMonitor.readSnapshot(
                mode = config.performanceMode,
                autoThermalGuard = config.autoThermalGuard,
                powerSaveMode = config.powerSaveMode
            )
            cachedCooldownMs = snapshot.activeCooldownMs
        }

        if (cachedCooldownMs > 0L) {
            // Flush GPU command queue before yielding so the GPU actually cools down between frames
            GLES20.glFlush()
            try {
                Thread.sleep(cachedCooldownMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun ensureCubeLutTexture(): com.example.model.CubeLut3D? {
        val lut = activeCubeLut ?: return null
        if (cubeLutTexId != 0) return lut
        if (cubeLutUploadAttempted) return null
        cubeLutUploadAttempted = true
        cubeLutTexId = UltraEnhanceGlEffect.uploadCubeLutAtlasTexture(lut)
        return if (cubeLutTexId != 0) lut else null
    }

    override fun release() {
        super.release()
        releaseTemporalHistoryResources()
        if (cubeLutTexId != 0) {
            runCatching { GLES20.glDeleteTextures(1, intArrayOf(cubeLutTexId), 0) }
            cubeLutTexId = 0
        }
        runCatching {
            analysisProgram?.delete()
            analysisProgram = null
            if (analysisFboId != 0) {
                GLES20.glDeleteFramebuffers(1, intArrayOf(analysisFboId), 0)
                analysisFboId = 0
            }
            if (analysisTexId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(analysisTexId), 0)
                analysisTexId = 0
            }
            analysisBuffer = null
            analysisBytes = null
        }
        try {
            glProgram.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    companion object {
        private const val THERMAL_POLL_INTERVAL_MS = 1500L

        private const val DESHAKE_ANALYSIS_FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_FragColor = texture2D(uTexSampler, clamp(vTexSamplingCoord, 0.0, 1.0));
            }
        """
    }
}
