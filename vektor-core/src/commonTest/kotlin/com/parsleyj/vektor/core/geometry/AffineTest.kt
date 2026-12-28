package com.parsleyj.vektor.core.geometry

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.internal.domain.inverseOrNull
import com.parsleyj.vektor.core.geometry.internal.domain.isCollapsed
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
        assertEquals(Affine(1f, 0f, 0f, 1f, 0f, 0f), Affine.identity())
    }

    @Test
    fun `identity times m equals m`() {
        val m = Affine.matrix(2f, 1f, 0.5f, 3f, 5f, 7f)
        assertAffineClose(m, Affine.identity() * m)
        assertAffineClose(m, m * Affine.identity())
    }

    @Test
    fun `multiplication is associative`() {
        val a = Affine.matrix(2f, 0f, 0f, 3f, 1f, 2f)
        val b = Affine.matrix(1f, 0.5f, 0.2f, 1f, 3f, 4f)
        val c = Affine.matrix(0f, 1f, -1f, 0f, 0f, 0f)
        assertAffineClose((a * b) * c, a * (b * c))
    }

    @Test
    fun `inverse times self is identity`() {
        val m = Affine.matrix(2f, 0f, 0f, 3f, 5f, 7f)
        assertAffineClose(Affine.identity(), m * m.inverse())
        assertAffineClose(Affine.identity(), m.inverse() * m)
    }

    @Test
    fun `singular inverse throws`() {
        val singular = Affine.matrix(1f, 1f, 1f, 1f, 0f, 0f) // det = 0
        assertFails { singular.inverse() }
    }

    /** A drawing in metres that covers a country, shown in a window. */
    @Test
    fun `a very small scale has an inverse`() {
        val small = Affine.scale(1e-5f, 1e-5f)
        val smallAndTurned = Affine.rotate(0.7f) * Affine.scale(1e-5f, 1e-9f)
        val smallAndSkewed = Affine.skewX(0.7f) * Affine.scale(1e-9f, 1e-9f)
        for (m in listOf(small, smallAndTurned, smallAndSkewed)) {
            assertAffineClose(Affine.identity(), m * m.inverse())
        }
    }

    @Test
    fun `a map onto a line or a point has no inverse`() {
        val line = Affine.rotate(0.5f) * Affine.scale(1f, 0f) * Affine.rotate(0.3f)
        for (m in listOf(line, Affine.scale(1000f, 1000f) * line, Affine.scale(0f, 0f), Affine.scale(Float.NaN, Float.NaN))) {
            assertFailsWith<ArithmeticException>(m.toString()) { m.inverse() }
        }
    }

    @Test
    fun `an inverse with a coefficient too large for a Float has no inverse`() {
        val m = Affine(1e-39f, 0f, 0f, 1e10f, 0f, 0f)
        assertFailsWith<ArithmeticException> { m.inverse() }
        assertNull(m.inverseOrNull())
        assertTrue(m.isCollapsed)
    }

    @Test
    fun `an inverse whose translation overflows a Float has no inverse`() {
        val m = Affine(1e-10f, 0f, 0f, 1e-10f, 1e30f, 0f)
        assertFailsWith<ArithmeticException> { m.inverse() }
        assertNull(m.inverseOrNull())
        assertTrue(m.isCollapsed)
    }

    @Test
    fun `a determinant within rounding noise of zero stays collapsed`() {
        val m = Affine(1f, 1f, 1f, 1.000001f, 0f, 0f)
        assertFailsWith<ArithmeticException> { m.inverse() }
        assertTrue(m.isCollapsed)
    }

    @Test
    fun `decompose - pure translate roundtrip`() {
        val d = Affine.translate(10f, 20f).decompose()
        assertCloseTo(10f, d.translate.x)
        assertCloseTo(20f, d.translate.y)
        assertCloseTo(0f, d.rotation)
        assertCloseTo(1f, d.scaleX)
        assertCloseTo(1f, d.scaleY)
        assertCloseTo(0f, d.skewX)
    }

    @Test
    fun `decompose - pure scale roundtrip`() {
        val d = Affine.scale(2f, 3f).decompose()
        assertCloseTo(0f, d.translate.x)
        assertCloseTo(0f, d.translate.y)
        assertCloseTo(0f, d.rotation)
        assertCloseTo(2f, d.scaleX)
        assertCloseTo(3f, d.scaleY)
    }

    @Test
    fun `decompose - pure rotation roundtrip`() {
        val r = (PI / 4).toFloat()
        val d = Affine.rotate(r).decompose()
        assertCloseTo(0f, d.translate.x)
        assertCloseTo(0f, d.translate.y)
        assertCloseTo(r, d.rotation)
        assertCloseTo(1f, d.scaleX)
        assertCloseTo(1f, d.scaleY)
    }

    @Test
    fun `decompose - TRS composition roundtrip`() {
        val tx = 5f
        val ty = 7f
        val r = (PI / 6).toFloat()
        val sx = 2f
        val sy = 3f
        val m = Affine.translate(tx, ty) * Affine.rotate(r) * Affine.scale(sx, sy)
        val d = m.decompose()
        assertCloseTo(tx, d.translate.x, message = "tx")
        assertCloseTo(ty, d.translate.y, message = "ty")
        assertCloseTo(r, d.rotation, message = "rotation")
        assertCloseTo(sx, d.scaleX, message = "scaleX")
        assertCloseTo(sy, d.scaleY, message = "scaleY")
    }

    @Test
    fun `apply - translate to point`() {
        val p = Affine.translate(10f, 20f).apply(Point(1f, 2f))
        assertCloseTo(11f, p.x)
        assertCloseTo(22f, p.y)
    }

    @Test
    fun `apply - scale to point`() {
        val p = Affine.scale(2f, 3f).apply(Point(4f, 5f))
        assertCloseTo(8f, p.x)
        assertCloseTo(15f, p.y)
    }

    @Test
    fun `apply - rotate 90deg to unit-x`() {
        val r = (PI / 2).toFloat()
        val p = Affine.rotate(r).apply(Point(1f, 0f))
        assertCloseTo(0f, p.x)
        assertCloseTo(1f, p.y)
    }

    @Test
    fun `apply - translate to rect`() {
        val r = Affine.translate(10f, 20f).apply(Rect(0f, 0f, 5f, 5f))
        assertCloseTo(10f, r.x)
        assertCloseTo(20f, r.y)
        assertCloseTo(5f, r.width)
        assertCloseTo(5f, r.height)
    }

    @Test
    fun `apply - rotate 90deg to rect returns AABB`() {
        // Rect (0,0,4,2), corners (0,0)(4,0)(4,2)(0,2).
        // After 90° rotation: (0,0)(0,4)(-2,4)(-2,0). AABB: x=-2, y=0, w=2, h=4.
        val r = Affine.rotate((PI / 2).toFloat()).apply(Rect(0f, 0f, 4f, 2f))
        assertCloseTo(-2f, r.x, message = "x")
        assertCloseTo(0f, r.y, message = "y")
        assertCloseTo(2f, r.width, message = "width")
        assertCloseTo(4f, r.height, message = "height")
    }

    @Test
    fun `matrix factory constructs directly`() {
        assertEquals(Affine(1f, 2f, 3f, 4f, 5f, 6f), Affine.matrix(1f, 2f, 3f, 4f, 5f, 6f))
    }

    @Test
    fun `skewX factory produces correct matrix`() {
        // skewX(r) = [[1, tan(r), 0], [0, 1, 0]] → Affine(a=1, b=0, c=tan(r), d=1, e=0, f=0)
        val r = (PI / 4).toFloat()
        val s = Affine.skewX(r)
        assertCloseTo(1f, s.a)
        assertCloseTo(0f, s.b)
        assertCloseTo(kotlin.math.tan(r), s.c)
        assertCloseTo(1f, s.d)
        assertCloseTo(0f, s.e)
        assertCloseTo(0f, s.f)
    }

    @Test
    fun `rotate around center equals T - R - T-inverse`() {
        val r = (PI / 2).toFloat()
        val composed = Affine.translate(10f, 20f) * Affine.rotate(r) * Affine.translate(-10f, -20f)
        assertAffineClose(composed, Affine.rotate(r, 10f, 20f))
    }

    private fun assertAffineClose(
        expected: Affine,
        actual: Affine,
        epsilon: Float = 1e-4f,
    ) {
        assertCloseTo(expected.a, actual.a, epsilon, message = "a")
        assertCloseTo(expected.b, actual.b, epsilon, message = "b")
        assertCloseTo(expected.c, actual.c, epsilon, message = "c")
        assertCloseTo(expected.d, actual.d, epsilon, message = "d")
        assertCloseTo(expected.e, actual.e, epsilon, message = "e")
        assertCloseTo(expected.f, actual.f, epsilon, message = "f")
    }
}
