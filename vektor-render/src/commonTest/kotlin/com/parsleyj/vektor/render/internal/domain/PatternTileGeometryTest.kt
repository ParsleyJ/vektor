package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PatternTileGeometryTest {
    @Test
    fun wholePixelSamplingRequiresUprightLayerCanvas() {
        val turn = Affine.rotate((PI / 4).toFloat())
        val geometry =
            patternTileGeometry(
                Rect(0f, 0f, 10f, 10f),
                Affine.rotate((-PI / 4).toFloat()),
                turn,
                canvasTransform = Affine.identity(),
            )
        assertFalse(geometry.isOnWholePixels)
        val aligned =
            patternTileGeometry(
                Rect(0f, 0f, 10f, 10f),
                Affine.rotate((-PI / 4).toFloat()),
                turn,
                canvasTransform = turn,
            )
        assertTrue(aligned.isOnWholePixels)
    }

    @Test
    fun cappedDeviceSideIsReducedEvenWhenAreaFits() {
        val wide = patternTileGeometry(Rect(0f, 0f, 500f, 100f), Affine.identity(), Affine.scale(40f, 8f))
        val wider = patternTileGeometry(Rect(0f, 0f, 1000f, 1000f), Affine.identity(), Affine.scale(200f, 1f))
        assertTrue(wide.isReduced)
        assertTrue(wider.isReduced)
    }

    @Test
    fun stretchedAreaLimitKeepsDeviceAxisRatio() {
        val geometry = patternTileGeometry(Rect(0f, 0f, 3000f, 3000f), Affine.identity(), Affine.scale(2f, 1f))
        assertTrue(geometry.isReduced)
        assertEquals(4096, geometry.bitmapWidth)
        assertEquals(2048, geometry.bitmapHeight)
    }

    @Test
    fun arbitraryRotationAfterStretchRetainsAxisLengthsAndNeedsSmoothing() {
        val device = Affine.rotate((PI / 6).toFloat()) * Affine.scale(1f, 4f)
        val geometry = patternTileGeometry(Rect(0f, 0f, 2f, 2f), Affine.identity(), device)
        assertEquals(2, geometry.bitmapWidth)
        assertEquals(8, geometry.bitmapHeight)
        assertFalse(geometry.isOnWholePixels)
    }

    @Test
    fun unevenDeviceScalesSizeAndRecogniseWholePixelsPerAxis() {
        val tile = Rect(0f, 0f, 2f, 2f)
        val transform = Affine.identity()
        val vertical = patternTileGeometry(tile, transform, Affine.scale(1f, 4f))
        assertEquals(2, vertical.bitmapWidth)
        assertEquals(8, vertical.bitmapHeight)
        assertTrue(vertical.isOnWholePixels)
        val horizontal = patternTileGeometry(tile, transform, Affine.scale(4f, 1f))
        assertEquals(8, horizontal.bitmapWidth)
        assertEquals(2, horizontal.bitmapHeight)
        assertTrue(horizontal.isOnWholePixels)
        val mixed = patternTileGeometry(tile, transform, Affine.scale(3f, .5f))
        assertEquals(6, mixed.bitmapWidth)
        assertEquals(1, mixed.bitmapHeight)
        assertTrue(mixed.isOnWholePixels)
        val turned = patternTileGeometry(tile, transform, Affine.rotate((PI / 2).toFloat()) * Affine.scale(1f, 4f))
        assertEquals(2, turned.bitmapWidth)
        assertEquals(8, turned.bitmapHeight)
        assertTrue(turned.isOnWholePixels)
    }

    @Test
    fun tileAxesAreMeasuredAfterPatternAndDeviceTransforms() {
        val tile = Rect(0f, 0f, 2f, 3f)
        val quarter = Affine.rotate((PI / 2).toFloat())
        val device = Affine.scale(1f, 4f)
        val turned = patternTileGeometry(tile, quarter, device)
        assertEquals(8, turned.bitmapWidth)
        assertEquals(3, turned.bitmapHeight)
        assertTrue(turned.isOnWholePixels)
        val skew = patternTileGeometry(tile, Affine.skewX((PI / 4).toFloat()), device)
        assertEquals(2, skew.bitmapWidth)
        assertEquals(13, skew.bitmapHeight)
        assertFalse(skew.isOnWholePixels)
        val capped = patternTileGeometry(Rect(0f, 0f, 10f, 3000f), Affine.identity(), device)
        assertEquals(10, capped.bitmapWidth)
        assertEquals(8192, capped.bitmapHeight)
    }

    @Test
    fun roundedEdgesUseIndependentRatiosAndKeepTheTileOrigin() {
        val tile = Rect(.25f, .5f, .25f, .125f)
        val transform = Affine.translate(7f, 9f) * Affine.scale(42f, 18f)
        val geometry = patternTileGeometry(tile, transform, Affine.scale(3f, 3f))

        assertEquals(32, geometry.bitmapWidth)
        assertEquals(7, geometry.bitmapHeight)
        assertEquals(32f / 10.5f, geometry.contentScaleX)
        assertEquals(7f / 2.25f, geometry.contentScaleY)
        assertEquals(Point(17.5f, 18f), geometry.localMatrix.apply(Point(0f, 0f)))
        assertEquals(Point(28f, 20.25f), geometry.localMatrix.apply(Point(32f, 7f)))
    }

    @Test
    fun cappingOneSideFitsAllTheContentWithoutShrinkingThePeriod() {
        val tile = Rect(0f, 0f, 8192f, 12f)
        val geometry = patternTileGeometry(tile, Affine.scale(2f, .5f), Affine.scale(3f, 3f))

        assertEquals(8192, geometry.bitmapWidth)
        assertEquals(18, geometry.bitmapHeight)
        assertEquals(.5f, geometry.contentScaleX)
        assertEquals(3f, geometry.contentScaleY)
        assertEquals(Point(16384f, 6f), geometry.localMatrix.apply(Point(8192f, 18f)))
    }

    @Test
    fun aSubpixelWidthAndCappedHeightStillFitTheWholeTile() {
        val geometry = patternTileGeometry(Rect(0f, 0f, .25f, 16384f), Affine.identity(), Affine.identity())

        assertEquals(1, geometry.bitmapWidth)
        assertEquals(8192, geometry.bitmapHeight)
        assertEquals(4f, geometry.contentScaleX)
        assertEquals(.5f, geometry.contentScaleY)
    }

    @Test
    fun aTileOverTheAreaLimitHasFewerPixelsAndTheSamePeriod() {
        val geometry = patternTileGeometry(Rect(0f, 0f, 100_000f, 50_000f), Affine.identity(), Affine.scale(3f, 3f))
        val area = geometry.bitmapWidth.toLong() * geometry.bitmapHeight

        assertTrue(area in EFFECT_LAYER_MAX_PIXELS * 9L / 10..EFFECT_LAYER_MAX_PIXELS, "area $area")
        assertEquals(2f, geometry.bitmapWidth / geometry.bitmapHeight.toFloat(), .001f)
        assertEquals(geometry.bitmapWidth / 100_000f, geometry.contentScaleX, .0001f)
        val corner = geometry.localMatrix.apply(Point(geometry.bitmapWidth.toFloat(), geometry.bitmapHeight.toFloat()))
        assertEquals(100_000f, corner.x, 1f)
        assertEquals(50_000f, corner.y, 1f)
    }

    @Test
    fun floatNoiseDoesNotAddAPixelToAWholeTile() {
        // In Float, 54 * (416 / 96) is slightly more than 234.
        val geometry = patternTileGeometry(Rect(0f, 0f, 54f, 54f), Affine.identity(), Affine.scale(416f / 96f, 416f / 96f))

        assertEquals(234, geometry.bitmapWidth)
        assertEquals(234, geometry.bitmapHeight)
    }

    @Test
    fun wholePixelTilesAreRecognisedInEveryQuarterTurnAndMirrored() {
        val tile = Rect(5f, 7f, 24f, 12f)
        for (quarter in 0..3) {
            val turn = Affine.rotate((quarter * PI / 2).toFloat())
            assertTrue(patternTileGeometry(tile, turn, Affine.scale(3f, 3f)).isOnWholePixels, "quarter turn $quarter")
            val mirrored = turn * Affine.scale(-1f, 1f)
            assertTrue(patternTileGeometry(tile, mirrored, Affine.scale(3f, 3f)).isOnWholePixels, "mirrored, quarter turn $quarter")
        }
        // Float noise in the scale: 54 * (416 / 96) is slightly more than 234.
        assertTrue(
            patternTileGeometry(Rect(0f, 0f, 54f, 54f), Affine.identity(), Affine.scale(416f / 96f, 416f / 96f)).isOnWholePixels,
            "noise",
        )
    }

    @Test
    fun tilesOffTheWholePixelsAreNotRecognised() {
        val identity = Affine.identity()
        val tile = Rect(0f, 0f, 24f, 24f)
        val cases =
            mapOf(
                "half-pixel offset" to patternTileGeometry(Rect(0f, .5f, 24f, 24f), identity, identity),
                "fractional size" to patternTileGeometry(Rect(0f, 0f, 24f, 24.5f), identity, identity),
                "wide fractional size" to patternTileGeometry(Rect(0f, 0f, 2000.5f, 24f), identity, identity),
                "fractional scale" to patternTileGeometry(tile, identity, Affine.scale(1.02f, 1.02f)),
                "rotation" to patternTileGeometry(tile, Affine.rotate(.5f), identity),
                "slight rotation" to patternTileGeometry(tile, Affine.rotate(.001f), identity),
                "skew" to patternTileGeometry(tile, Affine.skewX(.3f), identity),
                "size limit" to patternTileGeometry(Rect(0f, 0f, 16384f, 24f), identity, identity),
                "subpixel size" to patternTileGeometry(Rect(0f, 0f, .25f, 24f), identity, identity),
            )
        for (case in cases) {
            assertFalse(case.value.isOnWholePixels, case.key)
        }
    }
}
