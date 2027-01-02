package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Verifies [effectLayerGeometry] for the Android-effect coordinate contract:
 *
 * - Recording translate is `(-bounds.x, -bounds.y)` so container-local
 *   children are shifted into bitmap-local `[0..w] × [0..h]` space.
 * - Composite offset is `(+bounds.x, +bounds.y)` to restore the
 *   container-local position exactly.
 * - Bitmap size is `ceil(bounds.width) × ceil(bounds.height)`, minimum 1×1.
 *
 * These are commonTest so they run on every platform (JVM, iOS, …) and
 * exercise the pure helper without requiring an Android runtime.
 */
class EffectLayerGeometryTest {
    // -------------------------------------------------------------------------
    // Non-zero origin: the pathological case the bug was about.
    // -------------------------------------------------------------------------

    @Test
    fun `non-zero origin produces negative record translate and positive composite offset`() {
        val bounds = Rect(x = 30f, y = 50f, width = 100f, height = 80f)
        val geom = effectLayerGeometry(bounds = bounds)

        assertEquals(expected = -30f, actual = geom.recordDx, message = "recordDx must be -bounds.x")
        assertEquals(expected = -50f, actual = geom.recordDy, message = "recordDy must be -bounds.y")
        assertEquals(expected = 30f, actual = geom.compositeDx, message = "compositeDx must be +bounds.x")
        assertEquals(expected = 50f, actual = geom.compositeDy, message = "compositeDy must be +bounds.y")
    }

    @Test
    fun `non-zero origin bitmap size is ceiling of bounds extent`() {
        val bounds = Rect(x = 30f, y = 50f, width = 100f, height = 80f)
        val geom = effectLayerGeometry(bounds = bounds)

        assertEquals(
            expected = ceil(x = 100f).toInt(),
            actual = geom.bitmapWidth,
            message = "bitmapWidth must be ceil(bounds.width)",
        )
        assertEquals(
            expected = ceil(x = 80f).toInt(),
            actual = geom.bitmapHeight,
            message = "bitmapHeight must be ceil(bounds.height)",
        )
    }

    // -------------------------------------------------------------------------
    // Zero origin: translate is (0,0); offset and size still correct.
    // Verified via the round-trip invariant — direct assertEquals(0f, -0f)
    // fails under IEEE 754 Float.equals, so we check the sum instead.
    // -------------------------------------------------------------------------

    @Test
    fun `zero origin record and composite offsets cancel`() {
        val bounds = Rect(x = 0f, y = 0f, width = 64f, height = 48f)
        val geom = effectLayerGeometry(bounds = bounds)

        assertEquals(
            expected = 0f,
            actual = geom.recordDx + geom.compositeDx,
            message = "record and composite x-offsets must cancel",
        )
        assertEquals(
            expected = 0f,
            actual = geom.recordDy + geom.compositeDy,
            message = "record and composite y-offsets must cancel",
        )
        assertEquals(expected = 64, actual = geom.bitmapWidth, message = "bitmapWidth must equal ceil(64f)")
        assertEquals(expected = 48, actual = geom.bitmapHeight, message = "bitmapHeight must equal ceil(48f)")
    }

    // -------------------------------------------------------------------------
    // Fractional extent: bitmap size must be ceiling, not truncation.
    // -------------------------------------------------------------------------

    @Test
    fun `fractional width and height produce ceiling bitmap dimensions`() {
        val bounds = Rect(x = 10f, y = 10f, width = 20.3f, height = 15.9f)
        val geom = effectLayerGeometry(bounds = bounds)

        assertEquals(expected = 21, actual = geom.bitmapWidth, message = "bitmapWidth must ceil 20.3 to 21")
        assertEquals(expected = 16, actual = geom.bitmapHeight, message = "bitmapHeight must ceil 15.9 to 16")
    }

    // -------------------------------------------------------------------------
    // Minimum 1×1: degenerate bounds must not produce a zero-size bitmap.
    // -------------------------------------------------------------------------

    @Test
    fun `zero width bounds produces minimum bitmap width of 1`() {
        val bounds = Rect(x = 5f, y = 5f, width = 0f, height = 20f)
        val geom = effectLayerGeometry(bounds = bounds)

        assertEquals(
            expected = 1,
            actual = geom.bitmapWidth,
            message = "bitmapWidth must be at least 1 for zero-width bounds",
        )
        assertEquals(expected = 20, actual = geom.bitmapHeight, message = "bitmapHeight must equal ceil(20f)")
    }

    @Test
    fun `zero height bounds produces minimum bitmap height of 1`() {
        val bounds = Rect(x = 5f, y = 5f, width = 20f, height = 0f)
        val geom = effectLayerGeometry(bounds = bounds)

        assertEquals(expected = 20, actual = geom.bitmapWidth, message = "bitmapWidth must equal ceil(20f)")
        assertEquals(
            expected = 1,
            actual = geom.bitmapHeight,
            message = "bitmapHeight must be at least 1 for zero-height bounds",
        )
    }

    // -------------------------------------------------------------------------
    // Negative origin: bounds origin may be negative (e.g. outset filter halo).
    // -------------------------------------------------------------------------

    @Test
    fun `negative origin produces positive record translate and negative composite offset`() {
        val bounds = Rect(x = -10f, y = -5f, width = 120f, height = 60f)
        val geom = effectLayerGeometry(bounds = bounds)

        assertEquals(expected = 10f, actual = geom.recordDx, message = "recordDx must be -(-10f) = 10f")
        assertEquals(expected = 5f, actual = geom.recordDy, message = "recordDy must be -(-5f) = 5f")
        assertEquals(expected = -10f, actual = geom.compositeDx, message = "compositeDx must be -10f")
        assertEquals(expected = -5f, actual = geom.compositeDy, message = "compositeDy must be -5f")
    }

    // -------------------------------------------------------------------------
    // Round-trip invariant: recordDx + compositeDx == 0 for any bounds origin.
    // -------------------------------------------------------------------------

    @Test
    fun `record translate and composite offset are exact inverses`() {
        val bounds = Rect(x = 37.5f, y = -12.25f, width = 200f, height = 100f)
        val geom = effectLayerGeometry(bounds = bounds)

        assertEquals(
            expected = 0f,
            actual = geom.recordDx + geom.compositeDx,
            message = "recordDx and compositeDx must sum to zero",
        )
        assertEquals(
            expected = 0f,
            actual = geom.recordDy + geom.compositeDy,
            message = "recordDy and compositeDy must sum to zero",
        )
    }

    // -------------------------------------------------------------------------
    // Device scale: scale 1 is the pre-device-resolution result.
    // -------------------------------------------------------------------------

    @Test
    fun `explicit scale 1 equals the default geometry`() {
        val bounds = Rect(x = 30f, y = 50f, width = 100.5f, height = 80f)

        assertEquals(
            expected = effectLayerGeometry(bounds = bounds),
            actual = effectLayerGeometry(bounds = bounds, scaleX = 1f, scaleY = 1f),
        )
    }

    @Test
    fun `scale 3 gives 3x bitmap size and keeps the user-unit offsets`() {
        val bounds = Rect(x = 30f, y = 50f, width = 100f, height = 80f)
        val geom = effectLayerGeometry(bounds = bounds, scaleX = 3f, scaleY = 3f)

        assertEquals(expected = 300, actual = geom.bitmapWidth, message = "bitmapWidth must be 3 × ceil(100)")
        assertEquals(expected = 240, actual = geom.bitmapHeight, message = "bitmapHeight must be 3 × ceil(80)")
        assertEquals(expected = -30f, actual = geom.recordDx, message = "recordDx stays in user units")
        assertEquals(expected = -50f, actual = geom.recordDy, message = "recordDy stays in user units")
        assertEquals(expected = 30f, actual = geom.compositeDx, message = "compositeDx stays in user units")
        assertEquals(expected = 50f, actual = geom.compositeDy, message = "compositeDy stays in user units")
        assertEquals(expected = 3f, actual = geom.scaleX, message = "scaleX must be the requested device scale")
        assertEquals(expected = 3f, actual = geom.scaleY, message = "scaleY must be the requested device scale")
    }

    @Test
    fun `fractional scaled extent rounds up to whole device pixels`() {
        val bounds = Rect(x = 0f, y = 0f, width = 20.3f, height = 15.9f)
        val geom = effectLayerGeometry(bounds = bounds, scaleX = 2f, scaleY = 2f)

        assertEquals(expected = 41, actual = geom.bitmapWidth, message = "bitmapWidth must ceil 20.3 × 2 = 40.6 to 41")
        assertEquals(
            expected = 32,
            actual = geom.bitmapHeight,
            message = "bitmapHeight must ceil 15.9 × 2 = 31.8 to 32",
        )
    }

    @Test
    fun `anisotropic scale gives independent axis sizes`() {
        val bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
        val geom = effectLayerGeometry(bounds = bounds, scaleX = 2f, scaleY = 4f)

        assertEquals(expected = 20, actual = geom.bitmapWidth, message = "bitmapWidth follows scaleX")
        assertEquals(expected = 40, actual = geom.bitmapHeight, message = "bitmapHeight follows scaleY")
    }

    @Test
    fun `non-finite or non-positive scale falls back to 1`() {
        val bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f)

        assertEquals(
            expected = 1f,
            actual = effectLayerGeometry(bounds = bounds, scaleX = Float.NaN, scaleY = 0f).scaleX,
        )
        assertEquals(
            expected = 1f,
            actual = effectLayerGeometry(bounds = bounds, scaleX = -2f, scaleY = Float.POSITIVE_INFINITY).scaleY,
        )
    }

    // -------------------------------------------------------------------------
    // Cap: the scale is limited by the edge and area bounds, below 1 too.
    // -------------------------------------------------------------------------

    @Test
    fun `cap limits the scale so the edge and area bounds hold`() {
        // 2048 × 1024 user units: the edge cap gives 2, the area cap gives 2.
        val bounds = Rect(x = 0f, y = 0f, width = 2048f, height = 1024f)
        val geom = effectLayerGeometry(bounds = bounds, scaleX = 100f, scaleY = 100f)

        assertEquals(expected = 2f, actual = geom.scaleX, message = "scaleX must be clamped to the cap")
        assertEquals(expected = 2f, actual = geom.scaleY, message = "scaleY must be clamped to the cap")
        assertEquals(expected = 4096, actual = geom.bitmapWidth, message = "bitmapWidth must be at the edge cap")
        assertEquals(expected = 2048, actual = geom.bitmapHeight, message = "bitmapHeight must be at the edge cap")
    }

    @Test
    fun `a layer over the limit at scale 1 is drawn smaller`() {
        val bounds = Rect(x = -20f, y = 0f, width = 100_000f, height = 100_000f)
        for (scale in listOf(.5f, 1f, 3f)) {
            val geom = effectLayerGeometry(bounds = bounds, scaleX = scale, scaleY = scale)
            val area = geom.bitmapWidth.toLong() * geom.bitmapHeight

            assertTrue(
                actual = area in EFFECT_LAYER_MAX_PIXELS * 9L / 10..EFFECT_LAYER_MAX_PIXELS * 1_001L / 1_000,
                message = "area $area at scale $scale",
            )
            assertEquals(
                expected = geom.bitmapWidth / 100_000f,
                actual = geom.scaleX,
                absoluteTolerance = .0001f,
                message = "the whole width at scale $scale",
            )
            assertEquals(expected = 20f, actual = geom.recordDx, message = "the origin stays in user units")
        }
    }

    // -------------------------------------------------------------------------
    // Pure helpers: canvas axis lengths and user-unit to device conversion.
    // -------------------------------------------------------------------------

    @Test
    fun `canvas axis scale is the length of the transformed unit vector`() {
        assertEquals(expected = 5f, actual = canvasAxisScale(a = 3f, b = 4f), message = "a (3,4) column has length 5")
        assertEquals(
            expected = 1f,
            actual = canvasAxisScale(a = 1f, b = 0f),
            message = "an identity column has length 1",
        )
    }

    @Test
    fun `user-unit lengths convert per axis`() {
        val geom =
            effectLayerGeometry(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f), scaleX = 2f, scaleY = 8f)

        assertEquals(expected = 3f, actual = geom.deviceX(userLength = 1.5f), message = "deviceX multiplies by scaleX")
        assertEquals(expected = 12f, actual = geom.deviceY(userLength = 1.5f), message = "deviceY multiplies by scaleY")
    }
}
