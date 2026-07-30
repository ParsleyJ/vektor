package com.parsleyj.vektor.core.path.internal

import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.internal.ShapeGeometry
import com.parsleyj.vektor.core.testutil.assertCloseTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Unit contracts for the pure shape/path geometry math now owned by
 * [ShapeGeometry] (issue #27 split): the Bézier ellipse approximation,
 * the sharp/rounded rect outlines, ellipse-radius mirroring, and the
 * bounds outset. These pin the collaborator independently of the
 * `BasicShapesProjectGeometry` dispatch that the existing
 * `ShapeProjectionTest` drives end-to-end.
 *
 * RED until issue #27 GREEN moves the bodies out of `ProjectGeometry.kt`
 * (the stubs throw `NotImplementedError`).
 */
class ShapeGeometryTest {
    private val k = ShapeGeometry.KAPPA

    // ---- ellipsePath -----------------------------------------------------------

    @Test
    fun `ellipsePath winds clockwise from the rightmost point with KAPPA-scaled controls`() {
        // KAPPA is the quarter-circle Bézier constant the control points
        // scale by; pin its exact value here where it is load-bearing.
        assertEquals(0.5522847498f, ShapeGeometry.KAPPA)
        val cx = 10f
        val cy = 20f
        val rx = 8f
        val ry = 4f
        val kx = rx * k
        val ky = ry * k
        val c = ShapeGeometry.ellipsePath(cx, cy, rx, ry).commands
        assertEquals(6, c.size, "MoveTo + 4 CubicTo + Close")

        // Starts at the rightmost point.
        assertEquals(PathCommand.MoveTo(cx + rx, cy), c[0])

        // Quarter 1: rightmost -> bottom, clockwise (+y down).
        val q1 = assertIs<PathCommand.CubicTo>(c[1])
        assertCloseTo(cx + rx, q1.x1)
        assertCloseTo(cy + ky, q1.y1)
        assertCloseTo(cx + kx, q1.x2)
        assertCloseTo(cy + ry, q1.y2)
        assertCloseTo(cx, q1.x)
        assertCloseTo(cy + ry, q1.y)

        // Quarter 2: bottom -> leftmost.
        val q2 = assertIs<PathCommand.CubicTo>(c[2])
        assertCloseTo(cx - kx, q2.x1)
        assertCloseTo(cy + ry, q2.y1)
        assertCloseTo(cx - rx, q2.x2)
        assertCloseTo(cy + ky, q2.y2)
        assertCloseTo(cx - rx, q2.x)
        assertCloseTo(cy, q2.y)

        // Quarter 3: leftmost -> top.
        val q3 = assertIs<PathCommand.CubicTo>(c[3])
        assertCloseTo(cx - rx, q3.x1)
        assertCloseTo(cy - ky, q3.y1)
        assertCloseTo(cx - kx, q3.x2)
        assertCloseTo(cy - ry, q3.y2)
        assertCloseTo(cx, q3.x)
        assertCloseTo(cy - ry, q3.y)

        // Quarter 4: top -> back to the rightmost start.
        val q4 = assertIs<PathCommand.CubicTo>(c[4])
        assertCloseTo(cx + kx, q4.x1)
        assertCloseTo(cy - ry, q4.y1)
        assertCloseTo(cx + rx, q4.x2)
        assertCloseTo(cy - ky, q4.y2)
        assertCloseTo(cx + rx, q4.x)
        assertCloseTo(cy, q4.y)

        assertEquals(PathCommand.Close, c[5])
    }

    // ---- mirroredEllipseRadius -------------------------------------------------

    @Test
    fun `mirroredEllipseRadius mirrors a negative axis to a positive fallback and nulls when both fail`() {
        assertEquals(3f, ShapeGeometry.mirroredEllipseRadius(-1f, 3f), "negative mirrors to positive fallback")
        assertEquals(2f, ShapeGeometry.mirroredEllipseRadius(2f, -1f), "a valid value ignores the fallback")
        assertNull(ShapeGeometry.mirroredEllipseRadius(-1f, -1f), "negative with non-positive fallback does not render")
        assertNull(ShapeGeometry.mirroredEllipseRadius(-1f, 0f), "zero fallback is non-positive -> null")
    }

    @Test
    fun `mirroredEllipseRadius treats null as auto`() {
        assertEquals(3f, ShapeGeometry.mirroredEllipseRadius(null, 3f), "auto mirrors to positive fallback")
        assertEquals(2f, ShapeGeometry.mirroredEllipseRadius(2f, null), "a valid value ignores a null fallback")
        assertNull(ShapeGeometry.mirroredEllipseRadius(null, null), "both auto does not render")
        assertNull(ShapeGeometry.mirroredEllipseRadius(null, -1f), "auto with invalid fallback does not render")
        assertNull(ShapeGeometry.mirroredEllipseRadius(null, 0f), "auto with zero fallback does not render")
    }

    // ---- outset ----------------------------------------------------------------

    @Test
    fun `outset expands a Rect by d on all four sides`() {
        assertEquals(
            Rect(-2f, -2f, 14f, 14f),
            ShapeGeometry.outset(Rect(0f, 0f, 10f, 10f), 2f),
            "x-d, y-d, width+2d, height+2d",
        )
    }

    // ---- sharpRectPath ---------------------------------------------------------

    @Test
    fun `sharpRectPath emits a 4-corner closed path clockwise from top-left`() {
        val c = ShapeGeometry.sharpRectPath(10f, 20f, 100f, 50f).commands
        assertEquals(5, c.size)
        assertEquals(PathCommand.MoveTo(10f, 20f), c[0])
        assertEquals(PathCommand.LineTo(110f, 20f), c[1])
        assertEquals(PathCommand.LineTo(110f, 70f), c[2])
        assertEquals(PathCommand.LineTo(10f, 70f), c[3])
        assertEquals(PathCommand.Close, c[4])
    }

    // ---- roundedRectPath -------------------------------------------------------

    @Test
    fun `roundedRectPath emits 4 edge lines alternating with 4 KAPPA-scaled corner cubics`() {
        val x = 0f
        val y = 0f
        val w = 100f
        val h = 60f
        val rx = 10f
        val ry = 20f
        val kx = rx * k
        val ky = ry * k
        val right = x + w
        val bottom = y + h
        val c = ShapeGeometry.roundedRectPath(x, y, w, h, rx, ry).commands
        assertEquals(10, c.size, "MoveTo + 4 LineTo + 4 CubicTo + Close")

        // Clockwise from the end of the top-left corner arc.
        assertEquals(PathCommand.MoveTo(x + rx, y), c[0])
        assertEquals(PathCommand.LineTo(right - rx, y), c[1])

        val topRight = assertIs<PathCommand.CubicTo>(c[2])
        assertCloseTo(right - rx + kx, topRight.x1)
        assertCloseTo(y, topRight.y1)
        assertCloseTo(right, topRight.x2)
        assertCloseTo(y + ry - ky, topRight.y2)
        assertCloseTo(right, topRight.x)
        assertCloseTo(y + ry, topRight.y)

        assertEquals(PathCommand.LineTo(right, bottom - ry), c[3])

        val bottomRight = assertIs<PathCommand.CubicTo>(c[4])
        assertCloseTo(right, bottomRight.x1)
        assertCloseTo(bottom - ry + ky, bottomRight.y1)
        assertCloseTo(right - rx + kx, bottomRight.x2)
        assertCloseTo(bottom, bottomRight.y2)
        assertCloseTo(right - rx, bottomRight.x)
        assertCloseTo(bottom, bottomRight.y)

        assertEquals(PathCommand.LineTo(x + rx, bottom), c[5])

        val bottomLeft = assertIs<PathCommand.CubicTo>(c[6])
        assertCloseTo(x + rx - kx, bottomLeft.x1)
        assertCloseTo(bottom, bottomLeft.y1)
        assertCloseTo(x, bottomLeft.x2)
        assertCloseTo(bottom - ry + ky, bottomLeft.y2)
        assertCloseTo(x, bottomLeft.x)
        assertCloseTo(bottom - ry, bottomLeft.y)

        assertEquals(PathCommand.LineTo(x, y + ry), c[7])

        val topLeft = assertIs<PathCommand.CubicTo>(c[8])
        assertCloseTo(x, topLeft.x1)
        assertCloseTo(y + ry - ky, topLeft.y1)
        assertCloseTo(x + rx - kx, topLeft.x2)
        assertCloseTo(y, topLeft.y2)
        assertCloseTo(x + rx, topLeft.x)
        assertCloseTo(y, topLeft.y)

        assertEquals(PathCommand.Close, c[9])
    }
}
