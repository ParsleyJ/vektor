package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A screen of 400 x 800 pixels, 200 x 400 units at 2 pixels per unit, 1,000 units from the origin. */
private val SCREEN = Rect(x = 1_000f, y = 1_000f, width = 200f, height = 400f)

class VisibleAreaTest {
    @Test
    fun aLayerOverTheLimitCoversWhatIsVisibleAtFullScale() {
        val geom =
            effectLayerGeometry(
                bounds = Rect(x = -50_000f, y = -50_000f, width = 100_000f, height = 100_000f),
                scaleX = 2f,
                scaleY = 2f,
                visible = SCREEN,
            )

        assertEquals(expected = listOf(400, 800), actual = listOf(geom.bitmapWidth, geom.bitmapHeight))
        assertEquals(expected = listOf(1_000f, 1_000f), actual = listOf(geom.compositeDx, geom.compositeDy))
        assertEquals(expected = listOf(-1_000f, -1_000f), actual = listOf(geom.recordDx, geom.recordDy))
        assertEquals(expected = 2f, actual = geom.scaleX)
        assertTrue(actual = !geom.isReduced)
    }

    @Test
    fun aLayerWithinTheLimitStaysWhole() {
        val bounds = Rect(x = 1_100f, y = 900f, width = 1_000f, height = 1_000f)

        assertEquals(
            expected = effectLayerGeometry(bounds = bounds, scaleX = 2f, scaleY = 2f),
            actual = effectLayerGeometry(bounds = bounds, scaleX = 2f, scaleY = 2f, visible = SCREEN),
        )
    }

    @Test
    fun aVisiblePartOverTheLimitHasALowerScale() {
        val huge = Rect(x = -1e38f, y = -1e38f, width = 2e38f, height = 2e38f)
        // A window of 7,680 x 4,320 pixels.
        val geom = effectLayerGeometry(bounds = huge, visible = Rect(x = 0f, y = 0f, width = 7_680f, height = 4_320f))

        assertEquals(expected = .503f, actual = geom.scaleX, absoluteTolerance = .001f)
        assertEquals(expected = geom.scaleX, actual = geom.reductionX)
        assertTrue(actual = geom.bitmapWidth.toLong() * geom.bitmapHeight <= EFFECT_LAYER_MAX_PIXELS * 1_001L / 1_000)
    }

    @Test
    fun aLayerOutsideTheVisiblePartIsOnePixel() {
        val geom =
            effectLayerGeometry(
                bounds = Rect(x = 5_000f, y = 5_000f, width = 100_000f, height = 100_000f),
                visible = SCREEN,
            )

        assertEquals(expected = listOf(1, 1), actual = listOf(geom.bitmapWidth, geom.bitmapHeight))
    }

    @Test
    fun boundsWithoutAnEndAreCutToo() {
        val endless =
            Rect(
                x = Float.NEGATIVE_INFINITY,
                y = Float.NEGATIVE_INFINITY,
                width = Float.POSITIVE_INFINITY,
                height = Float.POSITIVE_INFINITY,
            )

        assertEquals(expected = SCREEN, actual = endless.partIn(other = SCREEN))
        assertEquals(
            expected = listOf(200, 400),
            actual =
                effectLayerGeometry(bounds = endless, visible = SCREEN).let {
                    listOf(it.bitmapWidth, it.bitmapHeight)
                },
        )
    }

    @Test
    fun anEffectReadsAroundTheVisiblePart() {
        val sigma = 10f
        val reach = ceil(x = 3 * sigma) + 1f
        val blurred = SCREEN.grownByEffect(sigmaX = sigma, sigmaY = 0f)
        assertTrue(
            actual = blurred.x <= SCREEN.x - reach && blurred.right >= SCREEN.right + reach,
            message = "$blurred",
        )
        assertTrue(actual = blurred.x >= SCREEN.x - 2 * reach, message = "not much more: $blurred")

        // A shadow to the right and up comes from the left and from below.
        val still = SCREEN.grownByEffect(sigmaX = 0f, sigmaY = 0f)
        val shadow = SCREEN.grownByEffect(sigmaX = 0f, sigmaY = 0f, shadowDx = 30f, shadowDy = -20f)
        assertEquals(expected = still.x - 30f, actual = shadow.x)
        assertEquals(expected = still.right, actual = shadow.right)
        assertEquals(expected = still.y, actual = shadow.y)
        assertEquals(expected = still.bottom + 20f, actual = shadow.bottom)
    }

    @Test
    fun aBlurFollowsTheScaleOfItsLayer() {
        val bounds = Rect(x = 0f, y = 0f, width = 100_000f, height = 50_000f)
        val reduced = effectLayerGeometry(bounds = bounds, scaleX = 2f, scaleY = 2f)
        assertTrue(actual = reduced.isReduced)
        assertEquals(expected = 10f * reduced.scaleX, actual = reduced.blurX(sigma = 10f))
        // The largest sigma is one of canvas pixels: a layer with fewer pixels has a smaller one.
        assertEquals(expected = MAX_BLUR_SIGMA * reduced.reductionX, actual = reduced.blurX(sigma = 1e30f))

        val whole =
            effectLayerGeometry(bounds = Rect(x = 0f, y = 0f, width = 100f, height = 100f), scaleX = 2f, scaleY = 3f)
        assertEquals(expected = listOf(20f, 30f), actual = listOf(whole.blurX(sigma = 10f), whole.blurY(sigma = 10f)))
        assertEquals(expected = whole.blurX(sigma = 1000f), actual = whole.blurX(sigma = 1e38f))
        assertEquals(expected = whole.blurY(sigma = 1000f), actual = whole.blurY(sigma = 1e38f))
    }
}
