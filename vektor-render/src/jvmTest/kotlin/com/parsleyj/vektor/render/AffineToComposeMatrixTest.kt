package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Offset
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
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
    private val samples =
        listOf(Point(x = 0f, y = 0f), Point(x = 1f, y = 0f), Point(x = 0f, y = 1f), Point(x = -3f, y = 7.5f))

    @Test
    fun `identity translate scale agree on sample points`() {
        assertAgrees(affine = Affine.identity())
        assertAgrees(affine = Affine.translate(tx = 10f, ty = -20f))
        assertAgrees(affine = Affine.scale(sx = 2f, sy = 3f))
    }

    @Test
    fun `rotation skew and composed transforms agree on sample points`() {
        assertAgrees(affine = Affine.rotate(radians = 0.7f))
        assertAgrees(affine = Affine.skewX(radians = 0.4f))
        assertAgrees(affine = Affine.skewY(radians = -0.3f))
        assertAgrees(
            affine =
                Affine.translate(tx = 10f, ty = 20f) * Affine.rotate(radians = 0.5f) * Affine.scale(sx = 2f, sy = 0.5f),
        )
    }

    private fun assertAgrees(affine: Affine) {
        val matrix = affine.toComposeMatrix()
        for (p in samples) {
            val expected = affine.apply(p = p)
            val got = matrix.map(point = Offset(x = p.x, y = p.y))
            assertTrue(
                actual = abs(x = expected.x - got.x) <= 1e-4f && abs(x = expected.y - got.y) <= 1e-4f,
                message = "point $p under $affine: Affine.apply gives $expected, Compose Matrix gives $got",
            )
        }
    }
}
