package com.parsleyj.vektor.document.path.internal.domain

import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Unit contracts for the pure shape/path geometry math now owned by
 * [ShapeGeometry]: the Bézier ellipse approximation,
 * the sharp/rounded rect outlines, ellipse-radius mirroring, and the
 * bounds outset. These pin the collaborator independently of the
 * `BasicShapesProjectGeometry` dispatch that the existing
 * `ShapeProjectionTest` drives end-to-end.
 */
class ShapeGeometryTest {
    private val k = ShapeGeometry.KAPPA

    // ---- ellipsePath -----------------------------------------------------------

    @Test
    fun `ellipsePath winds clockwise from the rightmost point with KAPPA-scaled controls`() {
        // KAPPA is the quarter-circle Bézier constant the control points
        // scale by; pin its exact value here where it is load-bearing.
        assertEquals(expected = 0.5522847498f, actual = ShapeGeometry.KAPPA)
        val cx = 10f
        val cy = 20f
        val rx = 8f
        val ry = 4f
        val kx = rx * k
        val ky = ry * k
        val c = ShapeGeometry.ellipsePath(cx = cx, cy = cy, rx = rx, ry = ry).commands
        assertEquals(expected = 6, actual = c.size, message = "MoveTo + 4 CubicTo + Close")

        // Starts at the rightmost point.
        assertEquals(expected = PathCommand.MoveTo(x = cx + rx, y = cy), actual = c[0])

        // Quarter 1: rightmost -> bottom, clockwise (+y down).
        val q1 = assertIs<PathCommand.CubicTo>(value = c[1])
        assertCloseTo(expected = cx + rx, actual = q1.x1)
        assertCloseTo(expected = cy + ky, actual = q1.y1)
        assertCloseTo(expected = cx + kx, actual = q1.x2)
        assertCloseTo(expected = cy + ry, actual = q1.y2)
        assertCloseTo(expected = cx, actual = q1.x)
        assertCloseTo(expected = cy + ry, actual = q1.y)

        // Quarter 2: bottom -> leftmost.
        val q2 = assertIs<PathCommand.CubicTo>(value = c[2])
        assertCloseTo(expected = cx - kx, actual = q2.x1)
        assertCloseTo(expected = cy + ry, actual = q2.y1)
        assertCloseTo(expected = cx - rx, actual = q2.x2)
        assertCloseTo(expected = cy + ky, actual = q2.y2)
        assertCloseTo(expected = cx - rx, actual = q2.x)
        assertCloseTo(expected = cy, actual = q2.y)

        // Quarter 3: leftmost -> top.
        val q3 = assertIs<PathCommand.CubicTo>(value = c[3])
        assertCloseTo(expected = cx - rx, actual = q3.x1)
        assertCloseTo(expected = cy - ky, actual = q3.y1)
        assertCloseTo(expected = cx - kx, actual = q3.x2)
        assertCloseTo(expected = cy - ry, actual = q3.y2)
        assertCloseTo(expected = cx, actual = q3.x)
        assertCloseTo(expected = cy - ry, actual = q3.y)

        // Quarter 4: top -> back to the rightmost start.
        val q4 = assertIs<PathCommand.CubicTo>(value = c[4])
        assertCloseTo(expected = cx + kx, actual = q4.x1)
        assertCloseTo(expected = cy - ry, actual = q4.y1)
        assertCloseTo(expected = cx + rx, actual = q4.x2)
        assertCloseTo(expected = cy - ky, actual = q4.y2)
        assertCloseTo(expected = cx + rx, actual = q4.x)
        assertCloseTo(expected = cy, actual = q4.y)

        assertEquals(expected = PathCommand.Close, actual = c[5])
    }

    // ---- mirroredEllipseRadius -------------------------------------------------

    @Test
    fun `mirroredEllipseRadius mirrors a negative axis to a positive fallback and nulls when both fail`() {
        assertEquals(
            expected = 3f,
            actual = ShapeGeometry.mirroredEllipseRadius(value = -1f, fallback = 3f),
            message = "negative mirrors to positive fallback",
        )
        assertEquals(
            expected = 2f,
            actual = ShapeGeometry.mirroredEllipseRadius(value = 2f, fallback = -1f),
            message = "a valid value ignores the fallback",
        )
        assertNull(
            actual = ShapeGeometry.mirroredEllipseRadius(value = -1f, fallback = -1f),
            message = "negative with non-positive fallback does not render",
        )
        assertNull(
            actual = ShapeGeometry.mirroredEllipseRadius(value = -1f, fallback = 0f),
            message = "zero fallback is non-positive -> null",
        )
    }

    @Test
    fun `mirroredEllipseRadius treats null as auto`() {
        assertEquals(
            expected = 3f,
            actual = ShapeGeometry.mirroredEllipseRadius(value = null, fallback = 3f),
            message = "auto mirrors to positive fallback",
        )
        assertEquals(
            expected = 2f,
            actual = ShapeGeometry.mirroredEllipseRadius(value = 2f, fallback = null),
            message = "a valid value ignores a null fallback",
        )
        assertNull(
            actual = ShapeGeometry.mirroredEllipseRadius(value = null, fallback = null),
            message = "both auto does not render",
        )
        assertNull(
            actual = ShapeGeometry.mirroredEllipseRadius(value = null, fallback = -1f),
            message = "auto with invalid fallback does not render",
        )
        assertNull(
            actual = ShapeGeometry.mirroredEllipseRadius(value = null, fallback = 0f),
            message = "auto with zero fallback does not render",
        )
    }

    // ---- outset ----------------------------------------------------------------

    @Test
    fun `outset expands a Rect by d on all four sides`() {
        assertEquals(
            expected = Rect(x = -2f, y = -2f, width = 14f, height = 14f),
            actual = ShapeGeometry.outset(rect = Rect(x = 0f, y = 0f, width = 10f, height = 10f), d = 2f),
            message = "x-d, y-d, width+2d, height+2d",
        )
    }

    // ---- sharpRectPath ---------------------------------------------------------

    @Test
    fun `sharpRectPath emits a 4-corner closed path clockwise from top-left`() {
        val c = ShapeGeometry.sharpRectPath(x = 10f, y = 20f, w = 100f, h = 50f).commands
        assertEquals(expected = 5, actual = c.size)
        assertEquals(expected = PathCommand.MoveTo(x = 10f, y = 20f), actual = c[0])
        assertEquals(expected = PathCommand.LineTo(x = 110f, y = 20f), actual = c[1])
        assertEquals(expected = PathCommand.LineTo(x = 110f, y = 70f), actual = c[2])
        assertEquals(expected = PathCommand.LineTo(x = 10f, y = 70f), actual = c[3])
        assertEquals(expected = PathCommand.Close, actual = c[4])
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
        val c =
            ShapeGeometry
                .roundedRectPath(
                    rect = Rect(x = x, y = y, width = w, height = h),
                    rx = rx,
                    ry = ry,
                ).commands
        assertEquals(expected = 10, actual = c.size, message = "MoveTo + 4 LineTo + 4 CubicTo + Close")

        // Clockwise from the end of the top-left corner arc.
        assertEquals(expected = PathCommand.MoveTo(x = x + rx, y = y), actual = c[0])
        assertEquals(expected = PathCommand.LineTo(x = right - rx, y = y), actual = c[1])

        val topRight = assertIs<PathCommand.CubicTo>(value = c[2])
        assertCloseTo(expected = right - rx + kx, actual = topRight.x1)
        assertCloseTo(expected = y, actual = topRight.y1)
        assertCloseTo(expected = right, actual = topRight.x2)
        assertCloseTo(expected = y + ry - ky, actual = topRight.y2)
        assertCloseTo(expected = right, actual = topRight.x)
        assertCloseTo(expected = y + ry, actual = topRight.y)

        assertEquals(expected = PathCommand.LineTo(x = right, y = bottom - ry), actual = c[3])

        val bottomRight = assertIs<PathCommand.CubicTo>(value = c[4])
        assertCloseTo(expected = right, actual = bottomRight.x1)
        assertCloseTo(expected = bottom - ry + ky, actual = bottomRight.y1)
        assertCloseTo(expected = right - rx + kx, actual = bottomRight.x2)
        assertCloseTo(expected = bottom, actual = bottomRight.y2)
        assertCloseTo(expected = right - rx, actual = bottomRight.x)
        assertCloseTo(expected = bottom, actual = bottomRight.y)

        assertEquals(expected = PathCommand.LineTo(x = x + rx, y = bottom), actual = c[5])

        val bottomLeft = assertIs<PathCommand.CubicTo>(value = c[6])
        assertCloseTo(expected = x + rx - kx, actual = bottomLeft.x1)
        assertCloseTo(expected = bottom, actual = bottomLeft.y1)
        assertCloseTo(expected = x, actual = bottomLeft.x2)
        assertCloseTo(expected = bottom - ry + ky, actual = bottomLeft.y2)
        assertCloseTo(expected = x, actual = bottomLeft.x)
        assertCloseTo(expected = bottom - ry, actual = bottomLeft.y)

        assertEquals(expected = PathCommand.LineTo(x = x, y = y + ry), actual = c[7])

        val topLeft = assertIs<PathCommand.CubicTo>(value = c[8])
        assertCloseTo(expected = x, actual = topLeft.x1)
        assertCloseTo(expected = y + ry - ky, actual = topLeft.y1)
        assertCloseTo(expected = x + rx - kx, actual = topLeft.x2)
        assertCloseTo(expected = y, actual = topLeft.y2)
        assertCloseTo(expected = x + rx, actual = topLeft.x)
        assertCloseTo(expected = y, actual = topLeft.y)

        assertEquals(expected = PathCommand.Close, actual = c[9])
    }
}
