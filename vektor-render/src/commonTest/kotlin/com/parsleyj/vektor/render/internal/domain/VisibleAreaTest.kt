package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.geometry.Rect
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A screen of 400 x 800 pixels, 200 x 400 units at 2 pixels per unit, 1,000 units from the origin. */
private val SCREEN = Rect(1_000f, 1_000f, 200f, 400f)

class VisibleAreaTest {
    @Test
    fun aLayerOverTheLimitCoversWhatIsVisibleAtFullScale() {
        val geom = effectLayerGeometry(Rect(-50_000f, -50_000f, 100_000f, 100_000f), scaleX = 2f, scaleY = 2f, visible = SCREEN)

        assertEquals(listOf(400, 800), listOf(geom.bitmapWidth, geom.bitmapHeight))
        assertEquals(listOf(1_000f, 1_000f), listOf(geom.compositeDx, geom.compositeDy))
        assertEquals(listOf(-1_000f, -1_000f), listOf(geom.recordDx, geom.recordDy))
        assertEquals(2f, geom.scaleX)
        assertTrue(!geom.isReduced)
    }

    @Test
    fun aLayerWithinTheLimitStaysWhole() {
        val bounds = Rect(1_100f, 900f, 1_000f, 1_000f)

        assertEquals(effectLayerGeometry(bounds, 2f, 2f), effectLayerGeometry(bounds, 2f, 2f, visible = SCREEN))
    }

    @Test
    fun aVisiblePartOverTheLimitHasALowerScale() {
        val huge = Rect(-1e38f, -1e38f, 2e38f, 2e38f)
        // A window of 7,680 x 4,320 pixels.
        val geom = effectLayerGeometry(huge, visible = Rect(0f, 0f, 7_680f, 4_320f))

        assertEquals(.503f, geom.scaleX, .001f)
        assertEquals(geom.scaleX, geom.reductionX)
        assertTrue(geom.bitmapWidth.toLong() * geom.bitmapHeight <= EFFECT_LAYER_MAX_PIXELS * 1_001L / 1_000)
    }

    @Test
    fun aLayerOutsideTheVisiblePartIsOnePixel() {
        val geom = effectLayerGeometry(Rect(5_000f, 5_000f, 100_000f, 100_000f), visible = SCREEN)

        assertEquals(listOf(1, 1), listOf(geom.bitmapWidth, geom.bitmapHeight))
    }

    @Test
    fun boundsWithoutAnEndAreCutToo() {
        val endless = Rect(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)

        assertEquals(SCREEN, endless.partIn(SCREEN))
        assertEquals(listOf(200, 400), effectLayerGeometry(endless, visible = SCREEN).let { listOf(it.bitmapWidth, it.bitmapHeight) })
    }

    @Test
    fun anEffectReadsAroundTheVisiblePart() {
        val sigma = 10f
        val reach = ceil(3 * sigma) + 1f
        val blurred = SCREEN.grownByEffect(sigma, 0f)
        assertTrue(blurred.x <= SCREEN.x - reach && blurred.right >= SCREEN.right + reach, "$blurred")
        assertTrue(blurred.x >= SCREEN.x - 2 * reach, "not much more: $blurred")

        // A shadow to the right and up comes from the left and from below.
        val still = SCREEN.grownByEffect(0f, 0f)
        val shadow = SCREEN.grownByEffect(0f, 0f, shadowDx = 30f, shadowDy = -20f)
        assertEquals(still.x - 30f, shadow.x)
        assertEquals(still.right, shadow.right)
        assertEquals(still.y, shadow.y)
        assertEquals(still.bottom + 20f, shadow.bottom)
    }

    @Test
    fun aBlurFollowsTheScaleOfItsLayer() {
        val bounds = Rect(0f, 0f, 100_000f, 50_000f)
        val reduced = effectLayerGeometry(bounds, scaleX = 2f, scaleY = 2f)
        assertTrue(reduced.isReduced)
        assertEquals(10f * reduced.scaleX, reduced.blurX(10f))
        // The largest sigma is one of canvas pixels: a layer with fewer pixels has a smaller one.
        assertEquals(MAX_BLUR_SIGMA * reduced.reductionX, reduced.blurX(1e30f))

        val whole = effectLayerGeometry(Rect(0f, 0f, 100f, 100f), scaleX = 2f, scaleY = 3f)
        assertEquals(listOf(20f, 30f), listOf(whole.blurX(10f), whole.blurY(10f)))
        assertEquals(whole.blurX(1000f), whole.blurX(1e38f))
        assertEquals(whole.blurY(1000f), whole.blurY(1e38f))
    }
}
