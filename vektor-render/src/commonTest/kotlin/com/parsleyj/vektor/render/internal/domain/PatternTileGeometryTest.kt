package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PatternTileGeometryTest {
    @Test
    fun wholePixelSamplingRequiresUprightLayerCanvas() {
        val turn = Affine.rotate(radians = (PI / 4).toFloat())
        val geometry =
            patternTileGeometry(
                tileRect = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                transform = Affine.rotate(radians = (-PI / 4).toFloat()),
                deviceTransform = turn,
                canvasTransform = Affine.identity(),
            )
        assertFalse(actual = geometry.isOnWholePixels)
        val aligned =
            patternTileGeometry(
                tileRect = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                transform = Affine.rotate(radians = (-PI / 4).toFloat()),
                deviceTransform = turn,
                canvasTransform = turn,
            )
        assertTrue(actual = aligned.isOnWholePixels)
    }

    @Test
    fun cappedDeviceSideIsReducedEvenWhenAreaFits() {
        val wide =
            patternTileGeometry(
                tileRect = Rect(x = 0f, y = 0f, width = 500f, height = 100f),
                transform = Affine.identity(),
                deviceTransform = Affine.scale(sx = 40f, sy = 8f),
            )
        val wider =
            patternTileGeometry(
                tileRect = Rect(x = 0f, y = 0f, width = 1000f, height = 1000f),
                transform = Affine.identity(),
                deviceTransform = Affine.scale(sx = 200f, sy = 1f),
            )
        assertTrue(actual = wide.isReduced)
        assertTrue(actual = wider.isReduced)
    }

    @Test
    fun stretchedAreaLimitKeepsDeviceAxisRatio() {
        val geometry =
            patternTileGeometry(
                tileRect = Rect(x = 0f, y = 0f, width = 3000f, height = 3000f),
                transform = Affine.identity(),
                deviceTransform = Affine.scale(sx = 2f, sy = 1f),
            )
        assertTrue(actual = geometry.isReduced)
        assertEquals(expected = 4096, actual = geometry.bitmapWidth)
        assertEquals(expected = 2048, actual = geometry.bitmapHeight)
    }

    @Test
    fun arbitraryRotationAfterStretchRetainsAxisLengthsAndNeedsSmoothing() {
        val device = Affine.rotate(radians = (PI / 6).toFloat()) * Affine.scale(sx = 1f, sy = 4f)
        val geometry =
            patternTileGeometry(
                tileRect = Rect(x = 0f, y = 0f, width = 2f, height = 2f),
                transform = Affine.identity(),
                deviceTransform = device,
            )
        assertEquals(expected = 2, actual = geometry.bitmapWidth)
        assertEquals(expected = 8, actual = geometry.bitmapHeight)
        assertFalse(actual = geometry.isOnWholePixels)
    }

    @Test
    fun unevenDeviceScalesSizeAndRecogniseWholePixelsPerAxis() {
        val tile = Rect(x = 0f, y = 0f, width = 2f, height = 2f)
        val transform = Affine.identity()
        val vertical =
            patternTileGeometry(
                tileRect = tile,
                transform = transform,
                deviceTransform = Affine.scale(sx = 1f, sy = 4f),
            )
        assertEquals(expected = 2, actual = vertical.bitmapWidth)
        assertEquals(expected = 8, actual = vertical.bitmapHeight)
        assertTrue(actual = vertical.isOnWholePixels)
        val horizontal =
            patternTileGeometry(
                tileRect = tile,
                transform = transform,
                deviceTransform = Affine.scale(sx = 4f, sy = 1f),
            )
        assertEquals(expected = 8, actual = horizontal.bitmapWidth)
        assertEquals(expected = 2, actual = horizontal.bitmapHeight)
        assertTrue(actual = horizontal.isOnWholePixels)
        val mixed =
            patternTileGeometry(
                tileRect = tile,
                transform = transform,
                deviceTransform = Affine.scale(sx = 3f, sy = .5f),
            )
        assertEquals(expected = 6, actual = mixed.bitmapWidth)
        assertEquals(expected = 1, actual = mixed.bitmapHeight)
        assertTrue(actual = mixed.isOnWholePixels)
        val turned =
            patternTileGeometry(
                tileRect = tile,
                transform = transform,
                deviceTransform =
                    Affine.rotate(radians = (PI / 2).toFloat()) * Affine.scale(sx = 1f, sy = 4f),
            )
        assertEquals(expected = 2, actual = turned.bitmapWidth)
        assertEquals(expected = 8, actual = turned.bitmapHeight)
        assertTrue(actual = turned.isOnWholePixels)
    }

    @Test
    fun tileAxesAreMeasuredAfterPatternAndDeviceTransforms() {
        val tile = Rect(x = 0f, y = 0f, width = 2f, height = 3f)
        val quarter = Affine.rotate(radians = (PI / 2).toFloat())
        val device = Affine.scale(sx = 1f, sy = 4f)
        val turned = patternTileGeometry(tileRect = tile, transform = quarter, deviceTransform = device)
        assertEquals(expected = 8, actual = turned.bitmapWidth)
        assertEquals(expected = 3, actual = turned.bitmapHeight)
        assertTrue(actual = turned.isOnWholePixels)
        val skew =
            patternTileGeometry(
                tileRect = tile,
                transform = Affine.skewX(radians = (PI / 4).toFloat()),
                deviceTransform = device,
            )
        assertEquals(expected = 2, actual = skew.bitmapWidth)
        assertEquals(expected = 13, actual = skew.bitmapHeight)
        assertFalse(actual = skew.isOnWholePixels)
        val capped =
            patternTileGeometry(
                tileRect = Rect(x = 0f, y = 0f, width = 10f, height = 3000f),
                transform = Affine.identity(),
                deviceTransform = device,
            )
        assertEquals(expected = 10, actual = capped.bitmapWidth)
        assertEquals(expected = 8192, actual = capped.bitmapHeight)
    }

    @Test
    fun roundedEdgesUseIndependentRatiosAndKeepTheTileOrigin() {
        val tile = Rect(x = .25f, y = .5f, width = .25f, height = .125f)
        val transform = Affine.translate(tx = 7f, ty = 9f) * Affine.scale(sx = 42f, sy = 18f)
        val geometry =
            patternTileGeometry(
                tileRect = tile,
                transform = transform,
                deviceTransform = Affine.scale(sx = 3f, sy = 3f),
            )

        assertEquals(expected = 32, actual = geometry.bitmapWidth)
        assertEquals(expected = 7, actual = geometry.bitmapHeight)
        assertEquals(expected = 32f / 10.5f, actual = geometry.contentScaleX)
        assertEquals(expected = 7f / 2.25f, actual = geometry.contentScaleY)
        assertEquals(
            expected = Point(x = 17.5f, y = 18f),
            actual = geometry.localMatrix.apply(p = Point(x = 0f, y = 0f)),
        )
        assertEquals(
            expected = Point(x = 28f, y = 20.25f),
            actual = geometry.localMatrix.apply(p = Point(x = 32f, y = 7f)),
        )
    }

    @Test
    fun cappingOneSideFitsAllTheContentWithoutShrinkingThePeriod() {
        val tile = Rect(x = 0f, y = 0f, width = 8192f, height = 12f)
        val geometry =
            patternTileGeometry(
                tileRect = tile,
                transform = Affine.scale(sx = 2f, sy = .5f),
                deviceTransform = Affine.scale(sx = 3f, sy = 3f),
            )

        assertEquals(expected = 8192, actual = geometry.bitmapWidth)
        assertEquals(expected = 18, actual = geometry.bitmapHeight)
        assertEquals(expected = .5f, actual = geometry.contentScaleX)
        assertEquals(expected = 3f, actual = geometry.contentScaleY)
        assertEquals(
            expected = Point(x = 16384f, y = 6f),
            actual = geometry.localMatrix.apply(p = Point(x = 8192f, y = 18f)),
        )
    }

    @Test
    fun aSubpixelWidthAndCappedHeightStillFitTheWholeTile() {
        val geometry =
            patternTileGeometry(
                tileRect = Rect(x = 0f, y = 0f, width = .25f, height = 16384f),
                transform = Affine.identity(),
                deviceTransform = Affine.identity(),
            )

        assertEquals(expected = 1, actual = geometry.bitmapWidth)
        assertEquals(expected = 8192, actual = geometry.bitmapHeight)
        assertEquals(expected = 4f, actual = geometry.contentScaleX)
        assertEquals(expected = .5f, actual = geometry.contentScaleY)
    }

    @Test
    fun aTileOverTheAreaLimitHasFewerPixelsAndTheSamePeriod() {
        val geometry =
            patternTileGeometry(
                tileRect = Rect(x = 0f, y = 0f, width = 100_000f, height = 50_000f),
                transform = Affine.identity(),
                deviceTransform = Affine.scale(sx = 3f, sy = 3f),
            )
        val area = geometry.bitmapWidth.toLong() * geometry.bitmapHeight

        assertTrue(actual = area in EFFECT_LAYER_MAX_PIXELS * 9L / 10..EFFECT_LAYER_MAX_PIXELS, message = "area $area")
        assertEquals(
            expected = 2f,
            actual = geometry.bitmapWidth / geometry.bitmapHeight.toFloat(),
            absoluteTolerance = .001f,
        )
        assertEquals(
            expected = geometry.bitmapWidth / 100_000f,
            actual = geometry.contentScaleX,
            absoluteTolerance = .0001f,
        )
        val corner =
            geometry.localMatrix.apply(
                p = Point(x = geometry.bitmapWidth.toFloat(), y = geometry.bitmapHeight.toFloat()),
            )
        assertEquals(expected = 100_000f, actual = corner.x, absoluteTolerance = 1f)
        assertEquals(expected = 50_000f, actual = corner.y, absoluteTolerance = 1f)
    }

    @Test
    fun floatNoiseDoesNotAddAPixelToAWholeTile() {
        // In Float, 54 * (416 / 96) is slightly more than 234.
        val geometry =
            patternTileGeometry(
                tileRect = Rect(x = 0f, y = 0f, width = 54f, height = 54f),
                transform = Affine.identity(),
                deviceTransform =
                    Affine.scale(
                        sx =
                            416f / 96f,
                        sy = 416f / 96f,
                    ),
            )

        assertEquals(expected = 234, actual = geometry.bitmapWidth)
        assertEquals(expected = 234, actual = geometry.bitmapHeight)
    }

    @Test
    fun wholePixelTilesAreRecognisedInEveryQuarterTurnAndMirrored() {
        val tile = Rect(x = 5f, y = 7f, width = 24f, height = 12f)
        for (quarter in 0..3) {
            val turn = Affine.rotate(radians = (quarter * PI / 2).toFloat())
            assertTrue(
                actual =
                    patternTileGeometry(
                        tileRect = tile,
                        transform = turn,
                        deviceTransform = Affine.scale(sx = 3f, sy = 3f),
                    ).isOnWholePixels,
                message = "quarter turn $quarter",
            )
            val mirrored = turn * Affine.scale(sx = -1f, sy = 1f)
            assertTrue(
                actual =
                    patternTileGeometry(
                        tileRect = tile,
                        transform = mirrored,
                        deviceTransform = Affine.scale(sx = 3f, sy = 3f),
                    ).isOnWholePixels,
                message = "mirrored, quarter turn $quarter",
            )
        }
        // Float noise in the scale: 54 * (416 / 96) is slightly more than 234.
        assertTrue(
            actual =
                patternTileGeometry(
                    tileRect = Rect(x = 0f, y = 0f, width = 54f, height = 54f),
                    transform = Affine.identity(),
                    deviceTransform =
                        Affine.scale(
                            sx =
                                416f / 96f,
                            sy = 416f / 96f,
                        ),
                ).isOnWholePixels,
            message = "noise",
        )
    }

    @Test
    fun tilesOffTheWholePixelsAreNotRecognised() {
        val identity = Affine.identity()
        val tile = Rect(x = 0f, y = 0f, width = 24f, height = 24f)
        val cases =
            mapOf(
                "half-pixel offset" to
                    patternTileGeometry(
                        tileRect = Rect(x = 0f, y = .5f, width = 24f, height = 24f),
                        transform = identity,
                        deviceTransform = identity,
                    ),
                "fractional size" to
                    patternTileGeometry(
                        tileRect = Rect(x = 0f, y = 0f, width = 24f, height = 24.5f),
                        transform = identity,
                        deviceTransform = identity,
                    ),
                "wide fractional size" to
                    patternTileGeometry(
                        tileRect = Rect(x = 0f, y = 0f, width = 2000.5f, height = 24f),
                        transform = identity,
                        deviceTransform = identity,
                    ),
                "fractional scale" to
                    patternTileGeometry(
                        tileRect = tile,
                        transform = identity,
                        deviceTransform = Affine.scale(sx = 1.02f, sy = 1.02f),
                    ),
                "rotation" to
                    patternTileGeometry(
                        tileRect = tile,
                        transform = Affine.rotate(radians = .5f),
                        deviceTransform = identity,
                    ),
                "slight rotation" to
                    patternTileGeometry(
                        tileRect = tile,
                        transform = Affine.rotate(radians = .001f),
                        deviceTransform = identity,
                    ),
                "skew" to
                    patternTileGeometry(
                        tileRect = tile,
                        transform = Affine.skewX(radians = .3f),
                        deviceTransform = identity,
                    ),
                "size limit" to
                    patternTileGeometry(
                        tileRect = Rect(x = 0f, y = 0f, width = 16384f, height = 24f),
                        transform = identity,
                        deviceTransform = identity,
                    ),
                "subpixel size" to
                    patternTileGeometry(
                        tileRect = Rect(x = 0f, y = 0f, width = .25f, height = 24f),
                        transform = identity,
                        deviceTransform = identity,
                    ),
            )
        for (case in cases) {
            assertFalse(actual = case.value.isOnWholePixels, message = case.key)
        }
    }
}
