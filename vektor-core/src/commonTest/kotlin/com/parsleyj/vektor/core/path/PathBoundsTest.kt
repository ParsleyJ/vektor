package com.parsleyj.vektor.core.path

import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.domain.pathBounds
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
                Triple("empty path (no commands)", pd(), null),
                Triple("close-only path", pd(PathCommand.Close), null),
                Triple(
                    "single MoveTo is a zero-area point",
                    pd(PathCommand.MoveTo(3f, 7f)),
                    Rect(3f, 7f, 0f, 0f),
                ),
                Triple(
                    "MoveTo + LineTo",
                    pd(PathCommand.MoveTo(1f, 2f), PathCommand.LineTo(5f, 9f)),
                    Rect(1f, 2f, 4f, 7f),
                ),
                Triple(
                    "multi-segment polyline",
                    pd(
                        PathCommand.MoveTo(0f, 0f),
                        PathCommand.LineTo(10f, 0f),
                        PathCommand.LineTo(10f, 5f),
                        PathCommand.LineTo(0f, 5f),
                    ),
                    Rect(0f, 0f, 10f, 5f),
                ),
                Triple(
                    "MoveTo-less LineTo defensively includes (0,0)",
                    pd(PathCommand.LineTo(4f, 4f)),
                    Rect(0f, 0f, 4f, 4f),
                ),
                Triple(
                    "closed rect via MoveTo + Lines + Close",
                    pd(
                        PathCommand.MoveTo(2f, 2f),
                        PathCommand.LineTo(8f, 2f),
                        PathCommand.LineTo(8f, 6f),
                        PathCommand.LineTo(2f, 6f),
                        PathCommand.Close,
                    ),
                    Rect(2f, 2f, 6f, 4f),
                ),
                Triple(
                    "cubic control points extend the box past the endpoints",
                    pd(
                        PathCommand.MoveTo(0f, 0f),
                        PathCommand.CubicTo(0f, 20f, 20f, 20f, 10f, 0f),
                    ),
                    Rect(0f, 0f, 20f, 20f),
                ),
                Triple(
                    "quad control point extends the box past the endpoints",
                    pd(
                        PathCommand.MoveTo(0f, 0f),
                        PathCommand.QuadTo(10f, 30f, 20f, 0f),
                    ),
                    Rect(0f, 0f, 20f, 30f),
                ),
                Triple(
                    "degenerate arc rx==0 contributes endpoints only",
                    pd(
                        PathCommand.MoveTo(0f, 0f),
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
                    Rect(0f, 0f, 10f, 0f),
                ),
                Triple(
                    "degenerate arc with coincident endpoints contributes that point only",
                    pd(
                        PathCommand.MoveTo(5f, 5f),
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
                    Rect(5f, 5f, 0f, 0f),
                ),
            )

        for (case in cases) {
            assertEquals(case.third, pathBounds(case.second), case.first)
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
                pd(
                    PathCommand.MoveTo(0f, 0f),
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
            ).let(::assertNotNull)

        assertCloseTo(0f, bounds.x, epsilon = 1e-3f, message = "left")
        assertCloseTo(-10f, bounds.y, epsilon = 1e-3f, message = "top")
        assertCloseTo(20f, bounds.right, epsilon = 1e-3f, message = "right")
        assertCloseTo(10f, bounds.bottom, epsilon = 1e-3f, message = "bottom")
    }
}

private fun pd(vararg cmds: PathCommand): PathData = PathData(persistentListOf(*cmds))
