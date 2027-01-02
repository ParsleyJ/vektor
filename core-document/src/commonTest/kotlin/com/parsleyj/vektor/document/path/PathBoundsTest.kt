package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.internal.domain.pathBounds
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Characterization tests for [pathBounds] — the COVERING (not tight)
 * axis-aligned bounding box of a [PathData]. These PIN the function's
 * CURRENT, documented behaviour:
 *
 * - empty / close-only paths → `null` (no point ever added);
 * - the current point starts at (0,0) and drawing commands defensively
 *   include it, so a MoveTo-less path still covers (0,0);
 * - Bézier CONTROL points count toward the box (control-point hull,
 *   not curve extrema);
 * - an arc contributes the FULL rotated-ellipse extent box around its
 *   computed center, EXCEPT degenerate arcs (rx==0/ry==0 or coincident
 *   endpoints) which contribute only their endpoints.
 *
 * Covering boxes that exceed the drawn geometry are the contract, not a
 * bug. No production change accompanies these tests.
 */
class PathBoundsTest {
    /** @covers SVG11.F.6.2.02 */
    @Test
    fun `pathBounds pins covering-box behaviour across command kinds`() {
        val cases: List<Triple<String, PathData, Rect?>> =
            listOf(
                Triple(first = "empty path (no commands)", second = pd(), third = null),
                Triple(first = "close-only path", second = pd(PathCommand.Close), third = null),
                Triple(
                    first = "single MoveTo is a zero-area point",
                    second = pd(PathCommand.MoveTo(x = 3f, y = 7f)),
                    third = Rect(x = 3f, y = 7f, width = 0f, height = 0f),
                ),
                Triple(
                    first = "MoveTo + LineTo",
                    second = pd(PathCommand.MoveTo(x = 1f, y = 2f), PathCommand.LineTo(x = 5f, y = 9f)),
                    third = Rect(x = 1f, y = 2f, width = 4f, height = 7f),
                ),
                Triple(
                    first = "multi-segment polyline",
                    second =
                        pd(
                            PathCommand.MoveTo(x = 0f, y = 0f),
                            PathCommand.LineTo(x = 10f, y = 0f),
                            PathCommand.LineTo(x = 10f, y = 5f),
                            PathCommand.LineTo(x = 0f, y = 5f),
                        ),
                    third = Rect(x = 0f, y = 0f, width = 10f, height = 5f),
                ),
                Triple(
                    first = "MoveTo-less LineTo defensively includes (0,0)",
                    second = pd(PathCommand.LineTo(x = 4f, y = 4f)),
                    third = Rect(x = 0f, y = 0f, width = 4f, height = 4f),
                ),
                Triple(
                    first = "closed rect via MoveTo + Lines + Close",
                    second =
                        pd(
                            PathCommand.MoveTo(x = 2f, y = 2f),
                            PathCommand.LineTo(x = 8f, y = 2f),
                            PathCommand.LineTo(x = 8f, y = 6f),
                            PathCommand.LineTo(x = 2f, y = 6f),
                            PathCommand.Close,
                        ),
                    third = Rect(x = 2f, y = 2f, width = 6f, height = 4f),
                ),
                Triple(
                    first = "cubic control points extend the box past the endpoints",
                    second =
                        pd(
                            PathCommand.MoveTo(x = 0f, y = 0f),
                            PathCommand.CubicTo(x1 = 0f, y1 = 20f, x2 = 20f, y2 = 20f, x = 10f, y = 0f),
                        ),
                    third = Rect(x = 0f, y = 0f, width = 20f, height = 20f),
                ),
                Triple(
                    first = "quad control point extends the box past the endpoints",
                    second =
                        pd(
                            PathCommand.MoveTo(x = 0f, y = 0f),
                            PathCommand.QuadTo(x1 = 10f, y1 = 30f, x = 20f, y = 0f),
                        ),
                    third = Rect(x = 0f, y = 0f, width = 20f, height = 30f),
                ),
                Triple(
                    first = "degenerate arc rx==0 contributes endpoints only",
                    second =
                        pd(
                            PathCommand.MoveTo(x = 0f, y = 0f),
                            PathCommand.ArcTo(
                                rx = 0f,
                                ry = 5f,
                                xAxisRotation = 0f,
                                largeArc = false,
                                sweep = true,
                                x = 10f,
                                y = 0f,
                            ),
                        ),
                    third = Rect(x = 0f, y = 0f, width = 10f, height = 0f),
                ),
                Triple(
                    first = "degenerate arc with coincident endpoints contributes that point only",
                    second =
                        pd(
                            PathCommand.MoveTo(x = 5f, y = 5f),
                            PathCommand.ArcTo(
                                rx = 4f,
                                ry = 4f,
                                xAxisRotation = 0f,
                                largeArc = false,
                                sweep = true,
                                x = 5f,
                                y = 5f,
                            ),
                        ),
                    third = Rect(x = 5f, y = 5f, width = 0f, height = 0f),
                ),
            )

        for (case in cases) {
            assertEquals(expected = case.third, actual = pathBounds(data = case.second), message = case.first)
        }
    }

    /**
     * A real (non-degenerate) arc contributes the full rotated-ellipse
     * extent box around its computed center, so the covering box bulges
     * beyond the chord. A half-circle from (0,0) to (20,0) with
     * rx=ry=10 has its center on the chord at (10,0) and an ellipse
     * extent of ±10 in each axis, so the box spans x∈[0,20], y∈[-10,10]
     * — exceeding the chord's y-range. Edges compared with float
     * tolerance because the center parameterization is trigonometric.
     */
    @Test
    fun `pathBounds covers the full ellipse extent of a real arc`() {
        val bounds =
            pathBounds(
                data =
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
                    ),
            ).let(block = ::assertNotNull)

        assertCloseTo(expected = 0f, actual = bounds.x, epsilon = 1e-3f, message = "left")
        assertCloseTo(expected = -10f, actual = bounds.y, epsilon = 1e-3f, message = "top")
        assertCloseTo(expected = 20f, actual = bounds.right, epsilon = 1e-3f, message = "right")
        assertCloseTo(expected = 10f, actual = bounds.bottom, epsilon = 1e-3f, message = "bottom")
    }
}

private fun pd(vararg cmds: PathCommand): PathData = PathData(commands = persistentListOf(*cmds))
