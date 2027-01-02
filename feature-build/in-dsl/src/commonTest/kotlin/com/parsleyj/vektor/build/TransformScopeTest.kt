package com.parsleyj.vektor.build

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

private const val HALF_PI: Float = (PI / 2).toFloat()

/**
 * Compares two [Affine] component-wise within [tol]. Use for any case
 * involving rotation or skew, where trig introduces floating-point noise;
 * pure translate/scale/matrix cases assert exact equality instead.
 */
private fun assertAffineEquals(
    expected: Affine,
    actual: Affine,
    tol: Float = 1e-4f,
) {
    assertEquals(expected = expected.a, actual = actual.a, absoluteTolerance = tol)
    assertEquals(expected = expected.b, actual = actual.b, absoluteTolerance = tol)
    assertEquals(expected = expected.c, actual = actual.c, absoluteTolerance = tol)
    assertEquals(expected = expected.d, actual = actual.d, absoluteTolerance = tol)
    assertEquals(expected = expected.e, actual = actual.e, absoluteTolerance = tol)
    assertEquals(expected = expected.f, actual = actual.f, absoluteTolerance = tol)
}

class TransformScopeTest {
    @Test
    fun `empty transform block equals identity`() {
        assertEquals(expected = Affine.identity(), actual = transform {})
    }

    @Test
    fun `translate maps to Affine translate`() {
        assertEquals(
            expected = Affine.translate(tx = 10f, ty = 5f),
            actual = transform { translate(tx = 10f, ty = 5f) },
        )
    }

    @Test
    fun `uniform scale maps to Affine scale`() {
        assertEquals(expected = Affine.scale(sx = 2f, sy = 2f), actual = transform { scale(s = 2f) })
    }

    @Test
    fun `non-uniform scale maps to Affine scale`() {
        assertEquals(expected = Affine.scale(sx = 2f, sy = 3f), actual = transform { scale(sx = 2f, sy = 3f) })
    }

    @Test
    fun `rotate maps to Affine rotate`() {
        assertAffineEquals(
            expected = Affine.rotate(radians = HALF_PI),
            actual =
                transform {
                    rotate(radians = deg(degrees = 90f))
                },
        )
    }

    @Test
    fun `matrix maps to Affine matrix`() {
        assertEquals(
            expected = Affine.matrix(a = 1f, b = 2f, c = 3f, d = 4f, e = 5f, f = 6f),
            actual = transform { matrix(a = 1f, b = 2f, c = 3f, d = 4f, e = 5f, f = 6f) },
        )
    }

    @Test
    fun `skewX maps to Affine skewX`() {
        assertAffineEquals(
            expected = Affine.skewX(radians = deg(degrees = 15f)),
            actual =
                transform {
                    skewX(radians = deg(degrees = 15f))
                },
        )
    }

    @Test
    fun `skewY maps to Affine skewY`() {
        assertAffineEquals(
            expected = Affine.skewY(radians = deg(degrees = 15f)),
            actual =
                transform {
                    skewY(radians = deg(degrees = 15f))
                },
        )
    }

    @Test
    fun `rotate about a pivot maps to Affine rotate with center`() {
        assertAffineEquals(
            expected = Affine.rotate(radians = HALF_PI, cx = 10f, cy = 20f),
            actual = transform { rotate(radians = deg(degrees = 90f), cx = 10f, cy = 20f) },
        )
    }

    @Test
    fun `setters compose left to right`() {
        assertAffineEquals(
            expected = Affine.translate(tx = 10f, ty = 5f) * Affine.rotate(radians = deg(degrees = 30f)),
            actual =
                transform {
                    translate(tx = 10f, ty = 5f)
                    rotate(radians = deg(degrees = 30f))
                },
        )
    }

    @Test
    fun `composition order matters`() {
        val rotateThenTranslate =
            transform {
                rotate(radians = deg(degrees = 90f))
                translate(tx = 10f, ty = 0f)
            }
        val translateThenRotate =
            transform {
                translate(tx = 10f, ty = 0f)
                rotate(radians = deg(degrees = 90f))
            }
        assertNotEquals(illegal = rotateThenTranslate, actual = translateThenRotate)
        assertAffineEquals(
            expected = Affine.rotate(radians = deg(degrees = 90f)) * Affine.translate(tx = 10f, ty = 0f),
            actual = rotateThenTranslate,
        )
    }

    @Test
    fun `transform value drops into an unchanged transform parameter`() {
        val circle = Build.circle(cx = 0f, cy = 0f, r = 5f, transform = transform { translate(tx = 3f, ty = 4f) })
        assertEquals(expected = Affine.translate(tx = 3f, ty = 4f), actual = circle.transform)
    }
}
