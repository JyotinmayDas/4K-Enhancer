package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.engine.FrameClarityAnalyzer
import com.example.model.ClarityTier
import com.example.model.TargetResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches 4K Ultra Enhance`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("4K Ultra Enhance", appName)
    }

    @Test
    fun `only 2K and 4K resolution targets exist`() {
        val targets = TargetResolution.entries
        assertEquals(2, targets.size)
        assertEquals(TargetResolution.RES_2K, targets[0])
        assertEquals(TargetResolution.RES_4K, targets[1])
    }

    @Test
    fun `aspect ratio preserved without stretching for landscape and portrait`() {
        val (w2kLand, h2kLand) = TargetResolution.RES_2K.computeOutputDimensions(1280, 720)
        assertEquals(2560, w2kLand)
        assertEquals(1440, h2kLand)

        val (w4kPort, h4kPort) = TargetResolution.RES_4K.computeOutputDimensions(720, 1280)
        assertEquals(2160, w4kPort)
        assertEquals(3840, h4kPort)

        val (w4kSquare, h4kSquare) = TargetResolution.RES_4K.computeOutputDimensions(1080, 1080)
        assertEquals(2160, w4kSquare)
        assertEquals(2160, h4kSquare)
        assertTrue(w4kSquare % 2 == 0 && h4kSquare % 2 == 0)
    }

    @Test
    fun `soft frames recommend higher unsharp intensity than crisp frames`() {
        val soft = FrameClarityAnalyzer.computeAnalysisFromMetrics(
            laplacianVariance = 24.0,
            sobelEdgeEnergy = 4.5,
            noiseEstimate = 1.4,
            framesSampled = 5
        )
        val crisp = FrameClarityAnalyzer.computeAnalysisFromMetrics(
            laplacianVariance = 680.0,
            sobelEdgeEnergy = 28.0,
            noiseEstimate = 1.5,
            framesSampled = 5
        )

        assertEquals(ClarityTier.SOFT, soft.tier)
        assertEquals(ClarityTier.ULTRA_CRISP, crisp.tier)
        assertTrue(soft.clarityScore < crisp.clarityScore)
        assertTrue(soft.recommendedUnsharp > crisp.recommendedUnsharp)
        assertTrue(soft.recommendedUnsharp >= 0.70f)
        assertTrue(crisp.recommendedUnsharp <= 0.35f)
    }

    @Test
    fun `high frame noise caps auto unsharp intensity to avoid grain amplification`() {
        val noisySoft = FrameClarityAnalyzer.computeAnalysisFromMetrics(
            laplacianVariance = 20.0,
            sobelEdgeEnergy = 4.0,
            noiseEstimate = 6.5,
            framesSampled = 5
        )
        assertTrue(noisySoft.recommendedUnsharp <= 0.74f)
    }
}
