package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.GeometryBox
import com.parsleyj.vektor.core.style.InsetCorner
import com.parsleyj.vektor.core.style.InsetRadii
import com.parsleyj.vektor.core.style.ShapeRadius
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.fail

/**
 * Unit contracts for [ClipProjection.project] when [ClipPathValue.Shape] is
 * passed, via the scope-taking overload.
 * Basic-shape clips synthesise their clip region directly from geometry, so
 * the test-built scope's lowering back-edge must NEVER be called — the
 * default fail-on-invoke [projectionTestScope] stub is exactly that guard.
 *
 * [ClipProjection.project] accepts a `strokeWidth: Float = 0f` parameter for
 * stroke-box outset, and derives the view-box from the document root's `viewBox`.
 */
class ClipShapeProjectionTest {
    /**
     * Target element bounding box: origin 20,20; size 160x160.
     * Centre = (100,100), half-width = half-height = 80.
     */
    private val targetBounds = Rect(20f, 20f, 160f, 160f)

    @Test
    fun `inset percentages use reference box width and height independently`() {
        val zero = Length(0f, LengthUnit.USER)
        val corner = InsetCorner(Length(10f, LengthUnit.PERCENT), Length(10f, LengthUnit.PERCENT))
        val inset =
            ClipPathValue.Shape(
                BasicShape.Inset(zero, zero, zero, zero, InsetRadii(corner, corner, corner, corner)),
                GeometryBox.BorderBox,
            )
        val doc = Build.document { svg(viewBox = null) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val result =
            ClipProjection.project(
                projectionTestScope(doc),
                clipPath = inset,
                targetBounds = Rect(0f, 0f, 200f, 100f),
            )
        val commands =
            result
                .requireClipped()
                .children
                .single()
                .path.commands
        assertEquals(PathCommand.MoveTo(20f, 0f), commands[0])
        val topRight = assertIs<PathCommand.CubicTo>(commands[2])
        assertEquals(200f, topRight.x)
        assertEquals(10f, topRight.y)
    }

    @Test
    fun `inset scales distinct elliptical corners together and keeps a zero axis sharp`() {
        val zero = Length(0f, LengthUnit.USER)
        val radii =
            InsetRadii(
                InsetCorner(Length(100f, LengthUnit.PX), Length(20f, LengthUnit.PX)),
                InsetCorner(Length(100f, LengthUnit.PX), Length(40f, LengthUnit.PX)),
                InsetCorner(Length(20f, LengthUnit.PX), zero),
                InsetCorner(Length(40f, LengthUnit.PX), Length(80f, LengthUnit.PX)),
            )
        val inset = ClipPathValue.Shape(BasicShape.Inset(zero, zero, zero, zero, radii), GeometryBox.BorderBox)
        val commands =
            resolveShape(inset)
                .requireClipped()
                .children
                .single()
                .path.commands
        // JS does not round every Float arithmetic operation to 32 bits.
        val tolerance = 0.00002f
        val move = assertIs<PathCommand.MoveTo>(commands[0])
        assertEquals(100f, move.x, tolerance)
        assertEquals(20f, move.y, tolerance)
        val top = assertIs<PathCommand.LineTo>(commands[1])
        assertEquals(100f, top.x, tolerance)
        assertEquals(20f, top.y, tolerance)
        val topRight = assertIs<PathCommand.CubicTo>(commands[2])
        assertEquals(180f, topRight.x, tolerance)
        assertEquals(52f, topRight.y, tolerance)
        val right = assertIs<PathCommand.LineTo>(commands[3])
        assertEquals(180f, right.x, tolerance)
        assertEquals(180f, right.y, tolerance)
        val bottomRight = assertIs<PathCommand.CubicTo>(commands[4])
        assertEquals(180f, bottomRight.x, tolerance)
        assertEquals(180f, bottomRight.y, tolerance)
        val bottom = assertIs<PathCommand.LineTo>(commands[5])
        assertEquals(52f, bottom.x, tolerance)
        assertEquals(180f, bottom.y, tolerance)
        val bottomLeft = assertIs<PathCommand.CubicTo>(commands[6])
        assertEquals(20f, bottomLeft.x, tolerance)
        assertEquals(116f, bottomLeft.y, tolerance)
        val left = assertIs<PathCommand.LineTo>(commands[7])
        assertEquals(20f, left.x, tolerance)
        assertEquals(36f, left.y, tolerance)
    }

    @Test
    fun `a shape clip produces a single-child ClipDefinition with identity ctm`() {
        val circle =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(50f, LengthUnit.PERCENT),
                        cy = Length(50f, LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val def = resolveShape(circle).requireClipped()
        assertEquals(1, def.children.size, "a single basic-shape must produce exactly one ClipChild")
        assertEquals(Affine.identity(), def.children.single().ctm, "basic-shape clips are in target user space — ctm is identity")
        assertNull(def.intersect, "a standalone basic-shape clip has no chained intersect")
    }

    @Test
    fun `circle with border-box synthesises an ellipse-path clip with closest-side radius`() {
        // circle() on a 160x160 box centred at (100,100).
        // closest-side = min(dist-to-left, dist-to-right, dist-to-top, dist-to-bottom) = 80.
        // Expected: ellipsePath(cx=100, cy=100, rx=80, ry=80).
        val circle =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(50f, LengthUnit.PERCENT),
                        cy = Length(50f, LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val def = resolveShape(circle).requireClipped()
        val child = def.children.single()
        val expected = ShapeGeometry.ellipsePath(cx = 100f, cy = 100f, rx = 80f, ry = 80f)
        assertEquals(
            expected,
            child.path,
            "circle() with closest-side on a 160×160 box must produce an 80-radius ellipse path centred at (100,100)",
        )
    }

    // ---- single-child invariant ---------------------------------------------

    @Test
    fun `circle with explicit percentage radius resolves against the border box`() {
        // circle(25% at 50% 50%) on a 160x160 box: radius = 25% of diagonal / sqrt(2)?
        // CSS spec: for circle(), % resolves against sqrt((w²+h²)/2).
        // For a 160x160 box: sqrt((160²+160²)/2) = 160. So 25% → 40.
        val circle =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.Fixed(Length(25f, LengthUnit.PERCENT)),
                        cx = Length(50f, LengthUnit.PERCENT),
                        cy = Length(50f, LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val def = resolveShape(circle).requireClipped()
        val child = def.children.single()
        val cmds = child.path.commands
        // The path starts at (cx+r, cy) — check the MoveTo.
        val moveTo = assertIs<PathCommand.MoveTo>(cmds.first(), "first command must be MoveTo")
        // cx=100, cy=100, r=40 → MoveTo(140, 100).
        assertEquals(140f, moveTo.x, "MoveTo x must be cx+r = 140")
        assertEquals(100f, moveTo.y, "MoveTo y must be cy = 100")
    }

    // ---- circle() border-box ------------------------------------------------

    @Test
    fun `circle with stroke-box outsets the reference box by half the stroke width`() {
        // Scenario: targetBounds = 20,20,160,160 (geometry). Stroke width = 20.
        // Stroke-box outset by hw=10: left/top edge at 10, right/bottom at 180
        // → rect(10,10,180,180). centre=(100,100),
        // closest-side from (10,10,180,180) = 90.
        // Expected circle: ellipsePath(100, 100, 90, 90).
        val strokeWidth = 20f
        val circle =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(50f, LengthUnit.PERCENT),
                        cy = Length(50f, LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.StrokeBox,
            )
        val doc = Build.document { svg(viewBox = null) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val scope = projectionTestScope(doc)
        val result =
            ClipProjection.project(
                scope,
                clipPath = circle,
                targetBounds = targetBounds,
                strokeWidth = strokeWidth,
            )
        val def = result.requireClipped()
        val expected = ShapeGeometry.ellipsePath(cx = 100f, cy = 100f, rx = 90f, ry = 90f)
        assertEquals(
            expected,
            def.children.single().path,
            "stroke-box outsets the reference box by half-stroke before resolving the radius",
        )
    }

    @Test
    fun `inset with round radius synthesises a rounded rect clip`() {
        // inset(10% round 5px) on a (20,20,160,160) box:
        // top edge = 20 + 10% of 160 = 20+16 = 36; right = 20+160 - 16 = 164
        // bottom = 20+160 - 16 = 164; left = 20 + 16 = 36
        // The inset rect is (36, 36, 128, 128) with rx=ry=5.
        val inset =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Inset(
                        top = Length(10f, LengthUnit.PERCENT),
                        right = Length(10f, LengthUnit.PERCENT),
                        bottom = Length(10f, LengthUnit.PERCENT),
                        left = Length(10f, LengthUnit.PERCENT),
                        radii =
                            InsetCorner(Length(5f, LengthUnit.PX), Length(5f, LengthUnit.PX)).let {
                                InsetRadii(it, it, it, it)
                            },
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val def = resolveShape(inset).requireClipped()
        val child = def.children.single()
        val cmds = child.path.commands
        // A rounded rect path: 10 commands (MoveTo + 4 LineTo + 4 CubicTo + Close)
        assertEquals(10, cmds.size, "rounded inset must produce a 10-command rounded-rect path")
        val moveTo = assertIs<PathCommand.MoveTo>(cmds.first())
        // Start point: (x + rx, y) = (36 + 5, 36) = (41, 36)
        assertEquals(41f, moveTo.x, "inset rounded-rect must start at x+rx")
        assertEquals(36f, moveTo.y, "inset rounded-rect must start at y")
    }

    // ---- circle() stroke-box ------------------------------------------------

    @Test
    fun `inset with no round synthesises a sharp rect clip`() {
        // inset(0px) on the (20,20,160,160) target box → rect matches the box.
        val inset =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Inset(
                        top = Length(0f, LengthUnit.USER),
                        right = Length(0f, LengthUnit.USER),
                        bottom = Length(0f, LengthUnit.USER),
                        left = Length(0f, LengthUnit.USER),
                        radii = InsetRadii.SHARP,
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val def = resolveShape(inset).requireClipped()
        val child = def.children.single()
        val cmds = child.path.commands
        // Sharp rect: 5 commands (MoveTo + 3 LineTo + Close)
        assertEquals(5, cmds.size, "sharp inset must produce a 5-command rect path")
        assertEquals(PathCommand.MoveTo(20f, 20f), cmds[0], "sharp inset rect starts at box top-left")
    }

    // ---- inset() ------------------------------------------------------------

    @Test
    fun `polygon synthesises a closed line chain carrying its fill rule`() {
        val polygon =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Polygon(
                        rule = FillRule.EvenOdd,
                        points =
                            persistentListOf(
                                Length(0f, LengthUnit.PERCENT) to Length(0f, LengthUnit.PERCENT),
                                Length(100f, LengthUnit.PERCENT) to Length(0f, LengthUnit.PERCENT),
                                Length(50f, LengthUnit.PERCENT) to Length(100f, LengthUnit.PERCENT),
                            ),
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        // Target box (20,20,160,160): 0%→20, 100%→180, 50%→100.
        // Expected vertices: (20,20), (180,20), (100,180).
        val def = resolveShape(polygon).requireClipped()
        val child = def.children.single()
        assertEquals(FillRule.EvenOdd, child.fillRule, "polygon fill rule must propagate to ClipChild")
        val cmds = child.path.commands
        assertEquals(4, cmds.size, "polygon(3 pts) must produce: MoveTo + LineTo + LineTo + Close = 4 commands")
        assertEquals(PathCommand.MoveTo(20f, 20f), cmds[0])
        assertEquals(PathCommand.LineTo(180f, 20f), cmds[1])
        assertEquals(PathCommand.LineTo(100f, 180f), cmds[2])
        assertEquals(PathCommand.Close, cmds[3])
    }

    @Test
    fun `path shape emits the parsed PathData verbatim as the clip`() {
        // A simple triangle path in user coordinates — already absolute, no resolution needed.
        val pathData =
            com.parsleyj.vektor.core.path.PathData(
                persistentListOf(
                    PathCommand.MoveTo(10f, 10f),
                    PathCommand.LineTo(90f, 10f),
                    PathCommand.LineTo(50f, 90f),
                    PathCommand.Close,
                ),
            )
        val pathShape =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Path(
                        rule = FillRule.NonZero,
                        data = pathData,
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val def = resolveShape(pathShape).requireClipped()
        val child = def.children.single()
        assertEquals(FillRule.NonZero, child.fillRule, "path() fill rule must propagate to ClipChild")
        assertEquals(pathData, child.path, "path() shape must emit the PathData verbatim — no coordinate transformation")
    }

    // ---- polygon() ----------------------------------------------------------

    /**
     * `circle() view-box` on a 200×200 viewport: [ClipProjection.project]
     * reads the viewport from the document root's [com.parsleyj.vektor.core.model.SvgSvg.viewBox].
     * closest-side from centre (100,100) in the 200×200 box = 100.
     * Expected: ellipsePath(100, 100, 100, 100).
     */
    @Test
    fun `circle with view-box resolves the radius against the viewport`() {
        val viewportRect = Rect(0f, 0f, 200f, 200f)
        val circle =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(50f, LengthUnit.PERCENT),
                        cy = Length(50f, LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.ViewBox,
            )
        val doc = Build.document { svg(viewBox = viewportRect) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val scope = projectionTestScope(doc)
        val result = ClipProjection.project(scope, clipPath = circle, targetBounds = targetBounds)
        val def = result.requireClipped()
        val expected = ShapeGeometry.ellipsePath(cx = 100f, cy = 100f, rx = 100f, ry = 100f)
        assertEquals(
            expected,
            def.children.single().path,
            "view-box circle must resolve closest-side against the 200×200 viewport, giving r=100",
        )
    }

    // ---- path() -------------------------------------------------------------

    /**
     * Regression guard for the stroke-box resvg fixture geometry.
     *
     * A rect at (40,40,120,120) with stroke-width 20 has a stroke-box of
     * Rect(30,30,140,140) (outset by hw=10). `circle() stroke-box` with
     * `closest-side` at 50%/50%: centre=(100,100), all four distances = 70.
     * Expected radius = 70.
     *
     * The resvg pixel fixtures are deferred (white-bg artifact), but the
     * synthesised geometry is already correct — this test locks it in.
     */
    @Test
    fun `stroke-box fixture geometry — circle radius equals 70 for a 120x120 rect with stroke-width 20`() {
        val fixtureTargetBounds = Rect(40f, 40f, 120f, 120f)
        val strokeWidth = 20f
        val circle =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(50f, LengthUnit.PERCENT),
                        cy = Length(50f, LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.StrokeBox,
            )
        val doc = Build.document { svg(viewBox = null) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val scope = projectionTestScope(doc)
        val result =
            ClipProjection.project(
                scope,
                clipPath = circle,
                targetBounds = fixtureTargetBounds,
                strokeWidth = strokeWidth,
            )
        val def = result.requireClipped()
        val child = def.children.single()
        val expected = ShapeGeometry.ellipsePath(cx = 100f, cy = 100f, rx = 70f, ry = 70f)
        assertEquals(expected, child.path, "stroke-box outsets 120×120 rect by hw=10 → ref-box 140×140; closest-side from centre = 70")
    }

    // ---- view-box resolution ------------------------------------------------

    /**
     * Regression guard for the view-box resvg fixture geometry.
     *
     * A rect inside a 200×200 viewBox with `clip-path: circle() view-box`:
     * the reference box is the full viewport Rect(0,0,200,200). `closest-side`
     * at 50%/50%: centre=(100,100), all four distances = 100.
     * Expected radius = 100.
     *
     * The resvg pixel fixtures are deferred (white-bg artifact), but the
     * synthesised geometry is already correct — this test locks it in.
     */
    @Test
    fun `view-box fixture geometry — circle radius equals 100 for a 200x200 viewport`() {
        val viewportRect = Rect(0f, 0f, 200f, 200f)
        val fixtureTargetBounds = Rect(40f, 40f, 120f, 120f)
        val circle =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(50f, LengthUnit.PERCENT),
                        cy = Length(50f, LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.ViewBox,
            )
        val doc = Build.document { svg(viewBox = viewportRect) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val scope = projectionTestScope(doc)
        val result = ClipProjection.project(scope, clipPath = circle, targetBounds = fixtureTargetBounds)
        val def = result.requireClipped()
        val child = def.children.single()
        val expected = ShapeGeometry.ellipsePath(cx = 100f, cy = 100f, rx = 100f, ry = 100f)
        assertEquals(
            expected,
            child.path,
            "view-box circle resolves closest-side against 200×200 viewport → r=100, independent of targetBounds",
        )
    }

    // ---- fixture geometry regression guards ---------------------------------

    /**
     * Resolve a [ClipPathValue.Shape] via the current [ClipProjection.project]
     * entry point. Builds a scope over an empty [SvgDocument] (no `<clipPath>`
     * elements needed) whose lowering fails the test if ever invoked — shapes
     * synthesise clip geometry without a lowering pass over SVG children.
     */
    private fun resolveShape(shape: ClipPathValue.Shape): ClipProjection.ClipResolution {
        val doc = Build.document { svg(viewBox = null) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val scope = projectionTestScope(doc)
        return ClipProjection.project(scope, clipPath = shape, targetBounds = targetBounds)
    }

    /**
     * Unwrap a [ClipProjection.ClipResolution.Clipped] or fail with a
     * descriptive message.
     */
    private fun ClipProjection.ClipResolution.requireClipped(): ClipDefinition =
        when (this) {
            ClipProjection.ClipResolution.None -> fail("expected Clipped but got None")
            ClipProjection.ClipResolution.Hidden -> fail("expected Clipped but got Hidden")
            is ClipProjection.ClipResolution.Masked -> fail("expected Clipped but got Masked")
            is ClipProjection.ClipResolution.Clipped -> definition
        }
}
