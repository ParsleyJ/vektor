package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.PathFrame
import com.parsleyj.vektor.document.path.frameAtLength
import com.parsleyj.vektor.document.path.length
import com.parsleyj.vektor.document.path.pointAtLength
import com.parsleyj.vektor.document.path.tangentAtLength
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test

/**
 * Tests for [PathData.frameAtLength]: the combined [PathFrame] must agree
 * with [PathData.pointAtLength] and [PathData.tangentAtLength] at the same t.
 *
 * Tolerance guide (shared by the PathData arc-length test files):
 *  - Lines / Close: exact via Pythagoras — use 1e-4f.
 *  - Sampled curves (QuadTo, CubicTo): approximation — use 1e-2f unless
 *    the test case is degenerate/collinear, where 1e-2f is also safe.
 *  - Arcs: parametric sampling over a circle — use 1e-2f; full-circle
 *    case uses 2e-2f to stay within accumulation error over 2 semicircles.
 *  - Point coordinates on curves/arcs: 5e-2f (sampling error + lerp).
 */
class PathFrameAtLengthTest {
    // ─────────────────────────────────────────────────────────────────────────
    // T8a  frameAtLength diagonal: .point equals pointAtLength at same t
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `frameAtLength point on diagonal equals pointAtLength at same t`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 10f))
        listOf(0f, 0.3f, 0.7f, 1f).forEach { tVal ->
            val frame = path.frameAtLength(t = tVal)
            val pt = path.pointAtLength(t = tVal)
            assertCloseTo(expected = pt.x, actual = frame.point.x, epsilon = 1e-4f, message = "point.x at t=$tVal")
            assertCloseTo(expected = pt.y, actual = frame.point.y, epsilon = 1e-4f, message = "point.y at t=$tVal")
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T8b  frameAtLength diagonal: .tangent equals tangentAtLength at same t
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `frameAtLength tangent on diagonal equals tangentAtLength at same t`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 10f))
        listOf(0f, 0.5f, 1f).forEach { tVal ->
            val frame = path.frameAtLength(t = tVal)
            val tan = path.tangentAtLength(t = tVal)
            assertCloseTo(expected = tan.x, actual = frame.tangent.x, epsilon = 1e-4f, message = "tangent.x at t=$tVal")
            assertCloseTo(expected = tan.y, actual = frame.tangent.y, epsilon = 1e-4f, message = "tangent.y at t=$tVal")
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T8c  frameAtLength arc: .point equals pointAtLength at same t
    //      Uses the semicircle arc from L9/P6; tolerance 5e-2f (arc sampling).
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `frameAtLength point on arc equals pointAtLength at same t`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.ArcTo(
                    rx = 10f,
                    ry = 10f,
                    xAxisRotation = 0f,
                    largeArc = false,
                    sweep = true,
                    x = 20f,
                    y = 0f,
                ),
            )
        listOf(0.25f, 0.5f, 0.75f).forEach { tVal ->
            val frame = path.frameAtLength(t = tVal)
            val pt = path.pointAtLength(t = tVal)
            assertCloseTo(expected = pt.x, actual = frame.point.x, epsilon = 5e-2f, message = "point.x at t=$tVal")
            assertCloseTo(expected = pt.y, actual = frame.point.y, epsilon = 5e-2f, message = "point.y at t=$tVal")
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T8d  frameAtLength arc: .tangent equals tangentAtLength at same t
    //      Tolerance 1e-2f (arc sampling approximation).
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `frameAtLength tangent on arc equals tangentAtLength at same t`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.ArcTo(
                    rx = 10f,
                    ry = 10f,
                    xAxisRotation = 0f,
                    largeArc = false,
                    sweep = true,
                    x = 20f,
                    y = 0f,
                ),
            )
        listOf(0.25f, 0.5f, 0.75f).forEach { tVal ->
            val frame = path.frameAtLength(t = tVal)
            val tan = path.tangentAtLength(t = tVal)
            assertCloseTo(expected = tan.x, actual = frame.tangent.x, epsilon = 1e-2f, message = "tangent.x at t=$tVal")
            assertCloseTo(expected = tan.y, actual = frame.tangent.y, epsilon = 1e-2f, message = "tangent.y at t=$tVal")
        }
    }
}

private fun pd(vararg cmds: PathCommand): PathData = PathData(commands = persistentListOf(*cmds))
