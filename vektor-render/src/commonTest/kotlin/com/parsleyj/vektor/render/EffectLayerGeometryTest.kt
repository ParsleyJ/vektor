package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.geometry.Rect
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals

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
        val geom = effectLayerGeometry(bounds)

        assertEquals(-30f, geom.recordDx, "recordDx must be -bounds.x")
        assertEquals(-50f, geom.recordDy, "recordDy must be -bounds.y")
        assertEquals(30f, geom.compositeDx, "compositeDx must be +bounds.x")
        assertEquals(50f, geom.compositeDy, "compositeDy must be +bounds.y")
    }

    @Test
    fun `non-zero origin bitmap size is ceiling of bounds extent`() {
        val bounds = Rect(x = 30f, y = 50f, width = 100f, height = 80f)
        val geom = effectLayerGeometry(bounds)

        assertEquals(ceil(100f).toInt(), geom.bitmapWidth, "bitmapWidth must be ceil(bounds.width)")
        assertEquals(ceil(80f).toInt(), geom.bitmapHeight, "bitmapHeight must be ceil(bounds.height)")
    }

    // -------------------------------------------------------------------------
    // Zero origin: translate is (0,0); offset and size still correct.
    // Verified via the round-trip invariant — direct assertEquals(0f, -0f)
    // fails under IEEE 754 Float.equals, so we check the sum instead.
    // -------------------------------------------------------------------------

    @Test
    fun `zero origin record and composite offsets cancel`() {
        val bounds = Rect(x = 0f, y = 0f, width = 64f, height = 48f)
        val geom = effectLayerGeometry(bounds)

        assertEquals(0f, geom.recordDx + geom.compositeDx, "record and composite x-offsets must cancel")
        assertEquals(0f, geom.recordDy + geom.compositeDy, "record and composite y-offsets must cancel")
        assertEquals(64, geom.bitmapWidth, "bitmapWidth must equal ceil(64f)")
        assertEquals(48, geom.bitmapHeight, "bitmapHeight must equal ceil(48f)")
    }

    // -------------------------------------------------------------------------
    // Fractional extent: bitmap size must be ceiling, not truncation.
    // -------------------------------------------------------------------------

    @Test
    fun `fractional width and height produce ceiling bitmap dimensions`() {
        val bounds = Rect(x = 10f, y = 10f, width = 20.3f, height = 15.9f)
        val geom = effectLayerGeometry(bounds)

        assertEquals(21, geom.bitmapWidth, "bitmapWidth must ceil 20.3 to 21")
        assertEquals(16, geom.bitmapHeight, "bitmapHeight must ceil 15.9 to 16")
    }

    // -------------------------------------------------------------------------
    // Minimum 1×1: degenerate bounds must not produce a zero-size bitmap.
    // -------------------------------------------------------------------------

    @Test
    fun `zero width bounds produces minimum bitmap width of 1`() {
        val bounds = Rect(x = 5f, y = 5f, width = 0f, height = 20f)
        val geom = effectLayerGeometry(bounds)

        assertEquals(1, geom.bitmapWidth, "bitmapWidth must be at least 1 for zero-width bounds")
        assertEquals(20, geom.bitmapHeight, "bitmapHeight must equal ceil(20f)")
    }

    @Test
    fun `zero height bounds produces minimum bitmap height of 1`() {
        val bounds = Rect(x = 5f, y = 5f, width = 20f, height = 0f)
        val geom = effectLayerGeometry(bounds)

        assertEquals(20, geom.bitmapWidth, "bitmapWidth must equal ceil(20f)")
        assertEquals(1, geom.bitmapHeight, "bitmapHeight must be at least 1 for zero-height bounds")
    }

    // -------------------------------------------------------------------------
    // Negative origin: bounds origin may be negative (e.g. outset filter halo).
    // -------------------------------------------------------------------------

    @Test
    fun `negative origin produces positive record translate and negative composite offset`() {
        val bounds = Rect(x = -10f, y = -5f, width = 120f, height = 60f)
        val geom = effectLayerGeometry(bounds)

        assertEquals(10f, geom.recordDx, "recordDx must be -(-10f) = 10f")
        assertEquals(5f, geom.recordDy, "recordDy must be -(-5f) = 5f")
        assertEquals(-10f, geom.compositeDx, "compositeDx must be -10f")
        assertEquals(-5f, geom.compositeDy, "compositeDy must be -5f")
    }

    // -------------------------------------------------------------------------
    // Round-trip invariant: recordDx + compositeDx == 0 for any bounds origin.
    // -------------------------------------------------------------------------

    @Test
    fun `record translate and composite offset are exact inverses`() {
        val bounds = Rect(x = 37.5f, y = -12.25f, width = 200f, height = 100f)
        val geom = effectLayerGeometry(bounds)

        assertEquals(
            0f,
            geom.recordDx + geom.compositeDx,
            "recordDx and compositeDx must sum to zero",
        )
        assertEquals(
            0f,
            geom.recordDy + geom.compositeDy,
            "recordDy and compositeDy must sum to zero",
        )
    }
}
