package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.document.style.StrokeLineJoin
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.sqrt
import kotlin.test.Test

/**
 * Tests for [ShapeGeometry.strokeBounds] — the miter-aware stroke outset.
 *
 * The fixture is a 90° miter chevron: MoveTo(0,10) → LineTo(10,0) → LineTo(20,10).
 * The apex sits at (10, 0); both legs are at 45°, so the interior angle between
 * the two segments is 90°.
 *
 * Geometry:
 *   half-width hw = 1 (stroke width 2).
 *   interior angle θ = 90° ⟹ half-angle α = 45°.
 *   miter ratio m = 1 / sin(45°) = √2 ≈ 1.41421.
 *   The miter tip is hw·m above the apex ⟹ top edge y = 0 − √2 ≈ −1.41421.
 *   The naive outset(bounds, hw) gives y = 0 − 1 = −1.0.
 *
 * Tests verify:
 *  1. miterLimit 4 (default, m=√2 ≤ 4) ⟹ miter tip is kept ⟹ top y ≈ −√2.
 *  2. miterLimit 1.0 (below √2) ⟹ join is beveled ⟹ top y = −1.0 (naive hw).
 *  3. lineJoin = Round ⟹ top y = −1.0 (round never exceeds hw).
 *  4. lineJoin = Bevel ⟹ top y = −1.0.
 *
 * Numbers are plan-verified (issue-76 plan §3 AC-b):
 *  √2 ≈ 1.41421 — the expected miter spike distance.
 */
class StrokeBoundsTest {
    /** 90° chevron path: (0,10) → apex(10,0) → (20,10). */
    private val chevronPath: PathData =
        PathData(
            commands =
                persistentListOf(
                    PathCommand.MoveTo(x = 0f, y = 10f),
                    PathCommand.LineTo(x = 10f, y = 0f),
                    PathCommand.LineTo(x = 20f, y = 10f),
                ),
        )

    /**
     * The tight geometry bounding box for the chevron (before stroke outset).
     * x ∈ [0, 20], y ∈ [0, 10]  ⟹  Rect(0, 0, 20, 10).
     */
    private val chevronGeomBounds = Rect(x = 0f, y = 0f, width = 20f, height = 10f)

    private val strokeWidth = 2f
    private val hw = strokeWidth / 2f // = 1f
    private val miterRatio = sqrt(x = 2f) // = 1/sin(45°) ≈ 1.41421

    // ---- miterLimit 4 — miter is kept, tip at √2·hw above apex ------------------

    /**
     * With miterLimit = 4 and the computed miter ratio √2 ≤ 4, the join is
     * NOT clipped to a bevel, so the stroke bounds must include the miter tip.
     * The tip is at distance hw·m = √2 above the apex (y=0), giving top y ≈ −√2.
     *
     * The naive outset gives y = −1.0; the miter-aware result must be ≈ −1.41421.
     */
    @Test
    fun `strokeBounds miter join within limit - top edge at miter tip y = -sqrt2`() {
        val bounds =
            ShapeGeometry.strokeBounds(
                path = chevronPath,
                geometryBounds = chevronGeomBounds,
                width = strokeWidth,
                lineJoin = StrokeLineJoin.Miter,
                miterLimit = 4f,
            )

        // Top edge must reach the miter tip, not just the naive hw outset
        assertCloseTo(
            expected = -miterRatio, // ≈ −1.41421
            actual = bounds.y,
            epsilon = 1e-4f,
            message = "top edge must be at miter tip y = −√2 (hw·miterRatio)",
        )
    }

    /**
     * The bottom, left, and right edges are bounded by the naive hw outset for
     * this open chevron (no joins at the endpoints).  Confirm they are at the
     * expected half-width envelope values so we know the test fixture is correct.
     */
    @Test
    fun `strokeBounds miter join within limit - other edges at hw envelope`() {
        val bounds =
            ShapeGeometry.strokeBounds(
                path = chevronPath,
                geometryBounds = chevronGeomBounds,
                width = strokeWidth,
                lineJoin = StrokeLineJoin.Miter,
                miterLimit = 4f,
            )

        assertCloseTo(
            expected = chevronGeomBounds.bottom + hw, // = 11.0
            actual = bounds.bottom,
            epsilon = 1e-4f,
            message = "bottom edge at hw envelope",
        )
        assertCloseTo(
            expected = chevronGeomBounds.x - hw, // = −1.0
            actual = bounds.x,
            epsilon = 1e-4f,
            message = "left edge at hw envelope",
        )
        assertCloseTo(
            expected = chevronGeomBounds.right + hw, // = 21.0
            actual = bounds.right,
            epsilon = 1e-4f,
            message = "right edge at hw envelope",
        )
    }

    // ---- miterLimit 1.0 — miter ratio √2 > 1.0, join is beveled -----------------

    /**
     * When miterLimit = 1.0 < √2, the miter ratio exceeds the limit and the join
     * falls back to a bevel.  The top edge must then be exactly the naive hw
     * outset: y = 0 − hw = −1.0.
     */
    @Test
    fun `strokeBounds miter join exceeds limit - top edge at naive hw outset`() {
        val bounds =
            ShapeGeometry.strokeBounds(
                path = chevronPath,
                geometryBounds = chevronGeomBounds,
                width = strokeWidth,
                lineJoin = StrokeLineJoin.Miter,
                miterLimit = 1.0f,
            )

        assertCloseTo(
            expected = -hw, // = −1.0
            actual = bounds.y,
            epsilon = 1e-4f,
            message = "miter exceeds limit → bevel fallback → top y = −hw = −1",
        )
    }

    // ---- Round join — always bounded by hw --------------------------------------

    /**
     * Round joins never produce spikes beyond hw; bounds must equal the naive
     * outset regardless of the interior angle.
     */
    @Test
    fun `strokeBounds round join - top edge at naive hw outset`() {
        val bounds =
            ShapeGeometry.strokeBounds(
                path = chevronPath,
                geometryBounds = chevronGeomBounds,
                width = strokeWidth,
                lineJoin = StrokeLineJoin.Round,
                miterLimit = 4f,
            )

        assertCloseTo(
            expected = -hw,
            actual = bounds.y,
            epsilon = 1e-4f,
            message = "round join → top y = −hw = −1",
        )
    }

    // ---- Bevel join — always bounded by hw --------------------------------------

    /**
     * Bevel joins are flat; no spike beyond hw.
     */
    @Test
    fun `strokeBounds bevel join - top edge at naive hw outset`() {
        val bounds =
            ShapeGeometry.strokeBounds(
                path = chevronPath,
                geometryBounds = chevronGeomBounds,
                width = strokeWidth,
                lineJoin = StrokeLineJoin.Bevel,
                miterLimit = 4f,
            )

        assertCloseTo(
            expected = -hw,
            actual = bounds.y,
            epsilon = 1e-4f,
            message = "bevel join → top y = −hw = −1",
        )
    }
}
