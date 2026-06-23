package com.parsleyj.vektor.build

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.geometry.Affine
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
    assertEquals(expected.a, actual.a, tol)
    assertEquals(expected.b, actual.b, tol)
    assertEquals(expected.c, actual.c, tol)
    assertEquals(expected.d, actual.d, tol)
    assertEquals(expected.e, actual.e, tol)
    assertEquals(expected.f, actual.f, tol)
}

class TransformScopeTest {
    @Test
    fun `empty transform block equals identity`() {
        assertEquals(Affine.identity(), transform {})
    }

    @Test
    fun `translate maps to Affine translate`() {
        assertEquals(Affine.translate(10f, 5f), transform { translate(10f, 5f) })
    }

    @Test
    fun `uniform scale maps to Affine scale`() {
        assertEquals(Affine.scale(2f, 2f), transform { scale(2f) })
    }

    @Test
    fun `non-uniform scale maps to Affine scale`() {
        assertEquals(Affine.scale(2f, 3f), transform { scale(2f, 3f) })
    }

    @Test
    fun `rotate maps to Affine rotate`() {
        assertAffineEquals(Affine.rotate(HALF_PI), transform { rotate(deg(90f)) })
    }

    @Test
    fun `matrix maps to Affine matrix`() {
        assertEquals(
            Affine.matrix(1f, 2f, 3f, 4f, 5f, 6f),
            transform { matrix(1f, 2f, 3f, 4f, 5f, 6f) },
        )
    }

    @Test
    fun `skewX maps to Affine skewX`() {
        assertAffineEquals(Affine.skewX(deg(15f)), transform { skewX(deg(15f)) })
    }

    @Test
    fun `skewY maps to Affine skewY`() {
        assertAffineEquals(Affine.skewY(deg(15f)), transform { skewY(deg(15f)) })
    }

    @Test
    fun `rotate about a pivot maps to Affine rotate with center`() {
        assertAffineEquals(
            Affine.rotate(HALF_PI, 10f, 20f),
            transform { rotate(deg(90f), 10f, 20f) },
        )
    }

    @Test
    fun `setters compose left to right`() {
        assertAffineEquals(
            Affine.translate(10f, 5f) * Affine.rotate(deg(30f)),
            transform {
                translate(10f, 5f)
                rotate(deg(30f))
            },
        )
    }

    @Test
    fun `composition order matters`() {
        val rotateThenTranslate =
            transform {
                rotate(deg(90f))
                translate(10f, 0f)
            }
        val translateThenRotate =
            transform {
                translate(10f, 0f)
                rotate(deg(90f))
            }
        assertNotEquals(rotateThenTranslate, translateThenRotate)
        assertAffineEquals(
            Affine.rotate(deg(90f)) * Affine.translate(10f, 0f),
            rotateThenTranslate,
        )
    }

    @Test
    fun `transform value drops into an unchanged transform parameter`() {
        val circle = Build.circle(0f, 0f, 5f, transform = transform { translate(3f, 4f) })
        assertEquals(Affine.translate(3f, 4f), circle.transform)
    }
}
