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
    fun roundedEdgesUseIndependentRatiosAndKeepTheTileOrigin() {
        val tile = Rect(.25f, .5f, .25f, .125f)
        val transform = Affine.translate(7f, 9f) * Affine.scale(42f, 18f)
        val geometry = patternTileGeometry(tile, transform, renderScale = 3f)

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
        val geometry = patternTileGeometry(tile, Affine.scale(2f, .5f), renderScale = 3f)

        assertEquals(8192, geometry.bitmapWidth)
        assertEquals(18, geometry.bitmapHeight)
        assertEquals(.5f, geometry.contentScaleX)
        assertEquals(3f, geometry.contentScaleY)
        assertEquals(Point(16384f, 6f), geometry.localMatrix.apply(Point(8192f, 18f)))
    }

    @Test
    fun aSubpixelWidthAndCappedHeightStillFitTheWholeTile() {
        val geometry = patternTileGeometry(Rect(0f, 0f, .25f, 16384f), Affine.identity(), renderScale = 1f)

        assertEquals(1, geometry.bitmapWidth)
        assertEquals(8192, geometry.bitmapHeight)
        assertEquals(4f, geometry.contentScaleX)
        assertEquals(.5f, geometry.contentScaleY)
    }

    @Test
    fun aTileOverTheAreaLimitHasFewerPixelsAndTheSamePeriod() {
        val geometry = patternTileGeometry(Rect(0f, 0f, 100_000f, 50_000f), Affine.identity(), renderScale = 3f)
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
        val geometry = patternTileGeometry(Rect(0f, 0f, 54f, 54f), Affine.identity(), renderScale = 416f / 96f)

        assertEquals(234, geometry.bitmapWidth)
        assertEquals(234, geometry.bitmapHeight)
    }

    @Test
    fun wholePixelTilesAreRecognisedInEveryQuarterTurnAndMirrored() {
        val tile = Rect(5f, 7f, 24f, 12f)
        for (quarter in 0..3) {
            val turn = Affine.rotate((quarter * PI / 2).toFloat())
            assertTrue(patternTileGeometry(tile, turn, renderScale = 3f).isOnWholePixels, "quarter turn $quarter")
            val mirrored = turn * Affine.scale(-1f, 1f)
            assertTrue(patternTileGeometry(tile, mirrored, renderScale = 3f).isOnWholePixels, "mirrored, quarter turn $quarter")
        }
        // Float noise in the scale: 54 * (416 / 96) is slightly more than 234.
        assertTrue(patternTileGeometry(Rect(0f, 0f, 54f, 54f), Affine.identity(), 416f / 96f).isOnWholePixels, "noise")
    }

    @Test
    fun tilesOffTheWholePixelsAreNotRecognised() {
        val identity = Affine.identity()
        val tile = Rect(0f, 0f, 24f, 24f)
        val cases =
            mapOf(
                "half-pixel offset" to patternTileGeometry(Rect(0f, .5f, 24f, 24f), identity, 1f),
                "fractional size" to patternTileGeometry(Rect(0f, 0f, 24f, 24.5f), identity, 1f),
                "wide fractional size" to patternTileGeometry(Rect(0f, 0f, 2000.5f, 24f), identity, 1f),
                "fractional scale" to patternTileGeometry(tile, identity, 1.02f),
                "rotation" to patternTileGeometry(tile, Affine.rotate(.5f), 1f),
                "slight rotation" to patternTileGeometry(tile, Affine.rotate(.001f), 1f),
                "skew" to patternTileGeometry(tile, Affine.skewX(.3f), 1f),
                "size limit" to patternTileGeometry(Rect(0f, 0f, 16384f, 24f), identity, 1f),
                "subpixel size" to patternTileGeometry(Rect(0f, 0f, .25f, 24f), identity, 1f),
            )
        for (case in cases) {
            assertFalse(case.value.isOnWholePixels, case.key)
        }
    }
}
