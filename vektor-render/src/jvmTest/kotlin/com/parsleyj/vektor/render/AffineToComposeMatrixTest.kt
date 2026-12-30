package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Offset
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.render.internal.outbound.toComposeMatrix
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * [Affine.toComposeMatrix] must agree with [Affine.apply] on sample
 * points: the row-major 2×3 affine and Compose's column-major 4×4
 * matrix are easy to transpose by accident.
 */
class AffineToComposeMatrixTest {
    private val samples = listOf(Point(0f, 0f), Point(1f, 0f), Point(0f, 1f), Point(-3f, 7.5f))

    @Test
    fun `identity translate scale agree on sample points`() {
        assertAgrees(Affine.identity())
        assertAgrees(Affine.translate(10f, -20f))
        assertAgrees(Affine.scale(2f, 3f))
    }

    @Test
    fun `rotation skew and composed transforms agree on sample points`() {
        assertAgrees(Affine.rotate(0.7f))
        assertAgrees(Affine.skewX(0.4f))
        assertAgrees(Affine.skewY(-0.3f))
        assertAgrees(Affine.translate(10f, 20f) * Affine.rotate(0.5f) * Affine.scale(2f, 0.5f))
    }

    private fun assertAgrees(affine: Affine) {
        val matrix = affine.toComposeMatrix()
        for (p in samples) {
            val expected = affine.apply(p)
            val got = matrix.map(Offset(p.x, p.y))
            assertTrue(
                abs(expected.x - got.x) <= 1e-4f && abs(expected.y - got.y) <= 1e-4f,
                "point $p under $affine: Affine.apply gives $expected, Compose Matrix gives $got",
            )
        }
    }
}
