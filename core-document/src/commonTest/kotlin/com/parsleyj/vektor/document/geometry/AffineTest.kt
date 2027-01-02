package com.parsleyj.vektor.document.geometry

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.internal.domain.inverseOrNull
import com.parsleyj.vektor.document.geometry.internal.domain.isCollapsed
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AffineTest {
    @Test
    fun `identity is the identity matrix`() {
        assertEquals(expected = Affine(a = 1f, b = 0f, c = 0f, d = 1f, e = 0f, f = 0f), actual = Affine.identity())
    }

    @Test
    fun `identity times m equals m`() {
        val m = Affine.matrix(a = 2f, b = 1f, c = 0.5f, d = 3f, e = 5f, f = 7f)
        assertAffineClose(expected = m, actual = Affine.identity() * m)
        assertAffineClose(expected = m, actual = m * Affine.identity())
    }

    @Test
    fun `multiplication is associative`() {
        val a = Affine.matrix(a = 2f, b = 0f, c = 0f, d = 3f, e = 1f, f = 2f)
        val b = Affine.matrix(a = 1f, b = 0.5f, c = 0.2f, d = 1f, e = 3f, f = 4f)
        val c = Affine.matrix(a = 0f, b = 1f, c = -1f, d = 0f, e = 0f, f = 0f)
        assertAffineClose(expected = (a * b) * c, actual = a * (b * c))
    }

    @Test
    fun `inverse times self is identity`() {
        val m = Affine.matrix(a = 2f, b = 0f, c = 0f, d = 3f, e = 5f, f = 7f)
        assertAffineClose(expected = Affine.identity(), actual = m * m.inverse())
        assertAffineClose(expected = Affine.identity(), actual = m.inverse() * m)
    }

    @Test
    fun `singular inverse throws`() {
        val singular = Affine.matrix(a = 1f, b = 1f, c = 1f, d = 1f, e = 0f, f = 0f) // det = 0
        assertFails { singular.inverse() }
    }

    /** A drawing in metres that covers a country, shown in a window. */
    @Test
    fun `a very small scale has an inverse`() {
        val small = Affine.scale(sx = 1e-5f, sy = 1e-5f)
        val smallAndTurned = Affine.rotate(radians = 0.7f) * Affine.scale(sx = 1e-5f, sy = 1e-9f)
        val smallAndSkewed = Affine.skewX(radians = 0.7f) * Affine.scale(sx = 1e-9f, sy = 1e-9f)
        for (m in listOf(small, smallAndTurned, smallAndSkewed)) {
            assertAffineClose(expected = Affine.identity(), actual = m * m.inverse())
        }
    }

    @Test
    fun `a map onto a line or a point has no inverse`() {
        val line = Affine.rotate(radians = 0.5f) * Affine.scale(sx = 1f, sy = 0f) * Affine.rotate(radians = 0.3f)
        for (m in listOf(
            line,
            Affine.scale(sx = 1000f, sy = 1000f) * line,
            Affine.scale(sx = 0f, sy = 0f),
            Affine.scale(sx = Float.NaN, sy = Float.NaN),
        )) {
            assertFailsWith<ArithmeticException>(message = m.toString()) { m.inverse() }
        }
    }

    @Test
    fun `an inverse with a coefficient too large for a Float has no inverse`() {
        val m = Affine(a = 1e-39f, b = 0f, c = 0f, d = 1e10f, e = 0f, f = 0f)
        assertFailsWith<ArithmeticException> { m.inverse() }
        assertNull(actual = m.inverseOrNull())
        assertTrue(actual = m.isCollapsed)
    }

    @Test
    fun `an inverse whose translation overflows a Float has no inverse`() {
        val m = Affine(a = 1e-10f, b = 0f, c = 0f, d = 1e-10f, e = 1e30f, f = 0f)
        assertFailsWith<ArithmeticException> { m.inverse() }
        assertNull(actual = m.inverseOrNull())
        assertTrue(actual = m.isCollapsed)
    }

    @Test
    fun `a determinant within rounding noise of zero stays collapsed`() {
        val m = Affine(a = 1f, b = 1f, c = 1f, d = 1.000001f, e = 0f, f = 0f)
        assertFailsWith<ArithmeticException> { m.inverse() }
        assertTrue(actual = m.isCollapsed)
    }

    @Test
    fun `decompose - pure translate roundtrip`() {
        val d = Affine.translate(tx = 10f, ty = 20f).decompose()
        assertCloseTo(expected = 10f, actual = d.translate.x)
        assertCloseTo(expected = 20f, actual = d.translate.y)
        assertCloseTo(expected = 0f, actual = d.rotation)
        assertCloseTo(expected = 1f, actual = d.scaleX)
        assertCloseTo(expected = 1f, actual = d.scaleY)
        assertCloseTo(expected = 0f, actual = d.skewX)
    }

    @Test
    fun `decompose - pure scale roundtrip`() {
        val d = Affine.scale(sx = 2f, sy = 3f).decompose()
        assertCloseTo(expected = 0f, actual = d.translate.x)
        assertCloseTo(expected = 0f, actual = d.translate.y)
        assertCloseTo(expected = 0f, actual = d.rotation)
        assertCloseTo(expected = 2f, actual = d.scaleX)
        assertCloseTo(expected = 3f, actual = d.scaleY)
    }

    @Test
    fun `decompose - pure rotation roundtrip`() {
        val r = (PI / 4).toFloat()
        val d = Affine.rotate(radians = r).decompose()
        assertCloseTo(expected = 0f, actual = d.translate.x)
        assertCloseTo(expected = 0f, actual = d.translate.y)
        assertCloseTo(expected = r, actual = d.rotation)
        assertCloseTo(expected = 1f, actual = d.scaleX)
        assertCloseTo(expected = 1f, actual = d.scaleY)
    }

    @Test
    fun `decompose - TRS composition roundtrip`() {
        val tx = 5f
        val ty = 7f
        val r = (PI / 6).toFloat()
        val sx = 2f
        val sy = 3f
        val m = Affine.translate(tx = tx, ty = ty) * Affine.rotate(radians = r) * Affine.scale(sx = sx, sy = sy)
        val d = m.decompose()
        assertCloseTo(expected = tx, actual = d.translate.x, message = "tx")
        assertCloseTo(expected = ty, actual = d.translate.y, message = "ty")
        assertCloseTo(expected = r, actual = d.rotation, message = "rotation")
        assertCloseTo(expected = sx, actual = d.scaleX, message = "scaleX")
        assertCloseTo(expected = sy, actual = d.scaleY, message = "scaleY")
    }

    @Test
    fun `apply - translate to point`() {
        val p = Affine.translate(tx = 10f, ty = 20f).apply(p = Point(x = 1f, y = 2f))
        assertCloseTo(expected = 11f, actual = p.x)
        assertCloseTo(expected = 22f, actual = p.y)
    }

    @Test
    fun `apply - scale to point`() {
        val p = Affine.scale(sx = 2f, sy = 3f).apply(p = Point(x = 4f, y = 5f))
        assertCloseTo(expected = 8f, actual = p.x)
        assertCloseTo(expected = 15f, actual = p.y)
    }

    @Test
    fun `apply - rotate 90deg to unit-x`() {
        val r = (PI / 2).toFloat()
        val p = Affine.rotate(radians = r).apply(p = Point(x = 1f, y = 0f))
        assertCloseTo(expected = 0f, actual = p.x)
        assertCloseTo(expected = 1f, actual = p.y)
    }

    @Test
    fun `apply - translate to rect`() {
        val r = Affine.translate(tx = 10f, ty = 20f).apply(r = Rect(x = 0f, y = 0f, width = 5f, height = 5f))
        assertCloseTo(expected = 10f, actual = r.x)
        assertCloseTo(expected = 20f, actual = r.y)
        assertCloseTo(expected = 5f, actual = r.width)
        assertCloseTo(expected = 5f, actual = r.height)
    }

    @Test
    fun `apply - rotate 90deg to rect returns AABB`() {
        // Rect (0,0,4,2), corners (0,0)(4,0)(4,2)(0,2).
        // After 90° rotation: (0,0)(0,4)(-2,4)(-2,0). AABB: x=-2, y=0, w=2, h=4.
        val r = Affine.rotate(radians = (PI / 2).toFloat()).apply(r = Rect(x = 0f, y = 0f, width = 4f, height = 2f))
        assertCloseTo(expected = -2f, actual = r.x, message = "x")
        assertCloseTo(expected = 0f, actual = r.y, message = "y")
        assertCloseTo(expected = 2f, actual = r.width, message = "width")
        assertCloseTo(expected = 4f, actual = r.height, message = "height")
    }

    @Test
    fun `matrix factory constructs directly`() {
        assertEquals(
            expected = Affine(a = 1f, b = 2f, c = 3f, d = 4f, e = 5f, f = 6f),
            actual = Affine.matrix(a = 1f, b = 2f, c = 3f, d = 4f, e = 5f, f = 6f),
        )
    }

    @Test
    fun `skewX factory produces correct matrix`() {
        // skewX(r) = [[1, tan(r), 0], [0, 1, 0]] → Affine(a=1, b=0, c=tan(r), d=1, e=0, f=0)
        val r = (PI / 4).toFloat()
        val s = Affine.skewX(radians = r)
        assertCloseTo(expected = 1f, actual = s.a)
        assertCloseTo(expected = 0f, actual = s.b)
        assertCloseTo(expected = kotlin.math.tan(x = r), actual = s.c)
        assertCloseTo(expected = 1f, actual = s.d)
        assertCloseTo(expected = 0f, actual = s.e)
        assertCloseTo(expected = 0f, actual = s.f)
    }

    @Test
    fun `rotate around center equals T - R - T-inverse`() {
        val r = (PI / 2).toFloat()
        val composed =
            Affine.translate(tx = 10f, ty = 20f) * Affine.rotate(radians = r) * Affine.translate(tx = -10f, ty = -20f)
        assertAffineClose(expected = composed, actual = Affine.rotate(radians = r, cx = 10f, cy = 20f))
    }

    private fun assertAffineClose(
        expected: Affine,
        actual: Affine,
        epsilon: Float = 1e-4f,
    ) {
        assertCloseTo(expected = expected.a, actual = actual.a, epsilon = epsilon, message = "a")
        assertCloseTo(expected = expected.b, actual = actual.b, epsilon = epsilon, message = "b")
        assertCloseTo(expected = expected.c, actual = actual.c, epsilon = epsilon, message = "c")
        assertCloseTo(expected = expected.d, actual = actual.d, epsilon = epsilon, message = "d")
        assertCloseTo(expected = expected.e, actual = actual.e, epsilon = epsilon, message = "e")
        assertCloseTo(expected = expected.f, actual = actual.f, epsilon = epsilon, message = "f")
    }
}
