package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.GeometryBox
import com.parsleyj.vektor.document.style.InsetCorner
import com.parsleyj.vektor.document.style.InsetRadii
import com.parsleyj.vektor.document.style.ShapeRadius
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.fail
import com.parsleyj.vektor.build.document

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
    private val targetBounds = Rect(x = 20f, y = 20f, width = 160f, height = 160f)

    @Test
    fun `inset percentages use reference box width and height independently`() {
        val zero = Length(value = 0f, unit = LengthUnit.USER)
        val corner =
            InsetCorner(
                horizontal = Length(value = 10f, unit = LengthUnit.PERCENT),
                vertical = Length(value = 10f, unit = LengthUnit.PERCENT),
            )
        val inset =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Inset(
                        top = zero,
                        right = zero,
                        bottom = zero,
                        left = zero,
                        radii =
                            InsetRadii(
                                topLeft = corner,
                                topRight = corner,
                                bottomRight = corner,
                                bottomLeft = corner,
                            ),
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val doc = Build.document { svg(viewBox = null) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val result =
            ClipProjection.project(
                scope = projectionTestScope(doc = doc),
                clipPath = inset,
                targetBounds = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
            )
        val commands =
            result
                .requireClipped()
                .children
                .single()
                .path.commands
        assertEquals(expected = PathCommand.MoveTo(x = 20f, y = 0f), actual = commands[0])
        val topRight = assertIs<PathCommand.CubicTo>(value = commands[2])
        assertEquals(expected = 200f, actual = topRight.x)
        assertEquals(expected = 10f, actual = topRight.y)
    }

    @Test
    fun `inset scales distinct elliptical corners together and keeps a zero axis sharp`() {
        val zero = Length(value = 0f, unit = LengthUnit.USER)
        val radii =
            InsetRadii(
                topLeft =
                    InsetCorner(
                        horizontal = Length(value = 100f, unit = LengthUnit.PX),
                        vertical = Length(value = 20f, unit = LengthUnit.PX),
                    ),
                topRight =
                    InsetCorner(
                        horizontal = Length(value = 100f, unit = LengthUnit.PX),
                        vertical = Length(value = 40f, unit = LengthUnit.PX),
                    ),
                bottomRight =
                    InsetCorner(
                        horizontal = Length(value = 20f, unit = LengthUnit.PX),
                        vertical = zero,
                    ),
                bottomLeft =
                    InsetCorner(
                        horizontal = Length(value = 40f, unit = LengthUnit.PX),
                        vertical = Length(value = 80f, unit = LengthUnit.PX),
                    ),
            )
        val inset =
            ClipPathValue.Shape(
                shape = BasicShape.Inset(top = zero, right = zero, bottom = zero, left = zero, radii = radii),
                referenceBox = GeometryBox.BorderBox,
            )
        val commands =
            resolveShape(shape = inset)
                .requireClipped()
                .children
                .single()
                .path.commands
        // JS does not round every Float arithmetic operation to 32 bits.
        val tolerance = 0.00002f
        val move = assertIs<PathCommand.MoveTo>(value = commands[0])
        assertEquals(expected = 100f, actual = move.x, absoluteTolerance = tolerance)
        assertEquals(expected = 20f, actual = move.y, absoluteTolerance = tolerance)
        val top = assertIs<PathCommand.LineTo>(value = commands[1])
        assertEquals(expected = 100f, actual = top.x, absoluteTolerance = tolerance)
        assertEquals(expected = 20f, actual = top.y, absoluteTolerance = tolerance)
        val topRight = assertIs<PathCommand.CubicTo>(value = commands[2])
        assertEquals(expected = 180f, actual = topRight.x, absoluteTolerance = tolerance)
        assertEquals(expected = 52f, actual = topRight.y, absoluteTolerance = tolerance)
        val right = assertIs<PathCommand.LineTo>(value = commands[3])
        assertEquals(expected = 180f, actual = right.x, absoluteTolerance = tolerance)
        assertEquals(expected = 180f, actual = right.y, absoluteTolerance = tolerance)
        val bottomRight = assertIs<PathCommand.CubicTo>(value = commands[4])
        assertEquals(expected = 180f, actual = bottomRight.x, absoluteTolerance = tolerance)
        assertEquals(expected = 180f, actual = bottomRight.y, absoluteTolerance = tolerance)
        val bottom = assertIs<PathCommand.LineTo>(value = commands[5])
        assertEquals(expected = 52f, actual = bottom.x, absoluteTolerance = tolerance)
        assertEquals(expected = 180f, actual = bottom.y, absoluteTolerance = tolerance)
        val bottomLeft = assertIs<PathCommand.CubicTo>(value = commands[6])
        assertEquals(expected = 20f, actual = bottomLeft.x, absoluteTolerance = tolerance)
        assertEquals(expected = 116f, actual = bottomLeft.y, absoluteTolerance = tolerance)
        val left = assertIs<PathCommand.LineTo>(value = commands[7])
        assertEquals(expected = 20f, actual = left.x, absoluteTolerance = tolerance)
        assertEquals(expected = 36f, actual = left.y, absoluteTolerance = tolerance)
    }

    @Test
    fun `a shape clip produces a single-child ClipDefinition with identity ctm`() {
        val circle =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(value = 50f, unit = LengthUnit.PERCENT),
                        cy = Length(value = 50f, unit = LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val def = resolveShape(shape = circle).requireClipped()
        assertEquals(
            expected = 1,
            actual = def.children.size,
            message = "a single basic-shape must produce exactly one ClipChild",
        )
        assertEquals(
            expected = Affine.identity(),
            actual = def.children.single().ctm,
            message = "basic-shape clips are in target user space — ctm is identity",
        )
        assertNull(actual = def.intersect, message = "a standalone basic-shape clip has no chained intersect")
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
                        cx = Length(value = 50f, unit = LengthUnit.PERCENT),
                        cy = Length(value = 50f, unit = LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val def = resolveShape(shape = circle).requireClipped()
        val child = def.children.single()
        val expected = ShapeGeometry.ellipsePath(cx = 100f, cy = 100f, rx = 80f, ry = 80f)
        assertEquals(
            expected = expected,
            actual = child.path,
            message = "circle() with closest-side on a 160×160 box must produce an 80-radius ellipse path centred at (100,100)",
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
                        radius = ShapeRadius.Fixed(length = Length(value = 25f, unit = LengthUnit.PERCENT)),
                        cx = Length(value = 50f, unit = LengthUnit.PERCENT),
                        cy = Length(value = 50f, unit = LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val def = resolveShape(shape = circle).requireClipped()
        val child = def.children.single()
        val cmds = child.path.commands
        // The path starts at (cx+r, cy) — check the MoveTo.
        val moveTo = assertIs<PathCommand.MoveTo>(value = cmds.first(), message = "first command must be MoveTo")
        // cx=100, cy=100, r=40 → MoveTo(140, 100).
        assertEquals(expected = 140f, actual = moveTo.x, message = "MoveTo x must be cx+r = 140")
        assertEquals(expected = 100f, actual = moveTo.y, message = "MoveTo y must be cy = 100")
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
                        cx = Length(value = 50f, unit = LengthUnit.PERCENT),
                        cy = Length(value = 50f, unit = LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.StrokeBox,
            )
        val doc = Build.document { svg(viewBox = null) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val scope = projectionTestScope(doc = doc)
        val result =
            ClipProjection.project(
                scope = scope,
                clipPath = circle,
                targetBounds = targetBounds,
                strokeWidth = strokeWidth,
            )
        val def = result.requireClipped()
        val expected = ShapeGeometry.ellipsePath(cx = 100f, cy = 100f, rx = 90f, ry = 90f)
        assertEquals(
            expected = expected,
            actual = def.children.single().path,
            message = "stroke-box outsets the reference box by half-stroke before resolving the radius",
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
                        top = Length(value = 10f, unit = LengthUnit.PERCENT),
                        right = Length(value = 10f, unit = LengthUnit.PERCENT),
                        bottom = Length(value = 10f, unit = LengthUnit.PERCENT),
                        left = Length(value = 10f, unit = LengthUnit.PERCENT),
                        radii =
                            InsetCorner(
                                horizontal = Length(value = 5f, unit = LengthUnit.PX),
                                vertical = Length(value = 5f, unit = LengthUnit.PX),
                            ).let {
                                InsetRadii(topLeft = it, topRight = it, bottomRight = it, bottomLeft = it)
                            },
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val def = resolveShape(shape = inset).requireClipped()
        val child = def.children.single()
        val cmds = child.path.commands
        // A rounded rect path: 10 commands (MoveTo + 4 LineTo + 4 CubicTo + Close)
        assertEquals(
            expected = 10,
            actual = cmds.size,
            message = "rounded inset must produce a 10-command rounded-rect path",
        )
        val moveTo = assertIs<PathCommand.MoveTo>(value = cmds.first())
        // Start point: (x + rx, y) = (36 + 5, 36) = (41, 36)
        assertEquals(expected = 41f, actual = moveTo.x, message = "inset rounded-rect must start at x+rx")
        assertEquals(expected = 36f, actual = moveTo.y, message = "inset rounded-rect must start at y")
    }

    // ---- circle() stroke-box ------------------------------------------------

    @Test
    fun `inset with no round synthesises a sharp rect clip`() {
        // inset(0px) on the (20,20,160,160) target box → rect matches the box.
        val inset =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Inset(
                        top = Length(value = 0f, unit = LengthUnit.USER),
                        right = Length(value = 0f, unit = LengthUnit.USER),
                        bottom = Length(value = 0f, unit = LengthUnit.USER),
                        left = Length(value = 0f, unit = LengthUnit.USER),
                        radii = InsetRadii.SHARP,
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val def = resolveShape(shape = inset).requireClipped()
        val child = def.children.single()
        val cmds = child.path.commands
        // Sharp rect: 5 commands (MoveTo + 3 LineTo + Close)
        assertEquals(expected = 5, actual = cmds.size, message = "sharp inset must produce a 5-command rect path")
        assertEquals(
            expected = PathCommand.MoveTo(x = 20f, y = 20f),
            actual = cmds[0],
            message = "sharp inset rect starts at box top-left",
        )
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
                                Length(value = 0f, unit = LengthUnit.PERCENT) to
                                    Length(value = 0f, unit = LengthUnit.PERCENT),
                                Length(value = 100f, unit = LengthUnit.PERCENT) to
                                    Length(value = 0f, unit = LengthUnit.PERCENT),
                                Length(value = 50f, unit = LengthUnit.PERCENT) to
                                    Length(value = 100f, unit = LengthUnit.PERCENT),
                            ),
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        // Target box (20,20,160,160): 0%→20, 100%→180, 50%→100.
        // Expected vertices: (20,20), (180,20), (100,180).
        val def = resolveShape(shape = polygon).requireClipped()
        val child = def.children.single()
        assertEquals(
            expected = FillRule.EvenOdd,
            actual = child.fillRule,
            message = "polygon fill rule must propagate to ClipChild",
        )
        val cmds = child.path.commands
        assertEquals(
            expected = 4,
            actual = cmds.size,
            message = "polygon(3 pts) must produce: MoveTo + LineTo + LineTo + Close = 4 commands",
        )
        assertEquals(expected = PathCommand.MoveTo(x = 20f, y = 20f), actual = cmds[0])
        assertEquals(expected = PathCommand.LineTo(x = 180f, y = 20f), actual = cmds[1])
        assertEquals(expected = PathCommand.LineTo(x = 100f, y = 180f), actual = cmds[2])
        assertEquals(expected = PathCommand.Close, actual = cmds[3])
    }

    @Test
    fun `path shape emits the parsed PathData verbatim as the clip`() {
        // A simple triangle path in user coordinates — already absolute, no resolution needed.
        val pathData =
            com.parsleyj.vektor.document.path.PathData(
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 10f, y = 10f),
                        PathCommand.LineTo(x = 90f, y = 10f),
                        PathCommand.LineTo(x = 50f, y = 90f),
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
        val def = resolveShape(shape = pathShape).requireClipped()
        val child = def.children.single()
        assertEquals(
            expected = FillRule.NonZero,
            actual = child.fillRule,
            message = "path() fill rule must propagate to ClipChild",
        )
        assertEquals(
            expected = pathData,
            actual = child.path,
            message = "path() shape must emit the PathData verbatim — no coordinate transformation",
        )
    }

    // ---- polygon() ----------------------------------------------------------

    /**
     * `circle() view-box` on a 200×200 viewport: [ClipProjection.project]
     * reads the viewport from the document root's [com.parsleyj.vektor.document.model.SvgSvg.viewBox].
     * closest-side from centre (100,100) in the 200×200 box = 100.
     * Expected: ellipsePath(100, 100, 100, 100).
     */
    @Test
    fun `circle with view-box resolves the radius against the viewport`() {
        val viewportRect = Rect(x = 0f, y = 0f, width = 200f, height = 200f)
        val circle =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(value = 50f, unit = LengthUnit.PERCENT),
                        cy = Length(value = 50f, unit = LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.ViewBox,
            )
        val doc = Build.document { svg(viewBox = viewportRect) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val scope = projectionTestScope(doc = doc)
        val result = ClipProjection.project(scope = scope, clipPath = circle, targetBounds = targetBounds)
        val def = result.requireClipped()
        val expected = ShapeGeometry.ellipsePath(cx = 100f, cy = 100f, rx = 100f, ry = 100f)
        assertEquals(
            expected = expected,
            actual = def.children.single().path,
            message = "view-box circle must resolve closest-side against the 200×200 viewport, giving r=100",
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
        val fixtureTargetBounds = Rect(x = 40f, y = 40f, width = 120f, height = 120f)
        val strokeWidth = 20f
        val circle =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(value = 50f, unit = LengthUnit.PERCENT),
                        cy = Length(value = 50f, unit = LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.StrokeBox,
            )
        val doc = Build.document { svg(viewBox = null) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val scope = projectionTestScope(doc = doc)
        val result =
            ClipProjection.project(
                scope = scope,
                clipPath = circle,
                targetBounds = fixtureTargetBounds,
                strokeWidth = strokeWidth,
            )
        val def = result.requireClipped()
        val child = def.children.single()
        val expected = ShapeGeometry.ellipsePath(cx = 100f, cy = 100f, rx = 70f, ry = 70f)
        assertEquals(
            expected = expected,
            actual = child.path,
            message = "stroke-box outsets 120×120 rect by hw=10 → ref-box 140×140; closest-side from centre = 70",
        )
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
        val viewportRect = Rect(x = 0f, y = 0f, width = 200f, height = 200f)
        val fixtureTargetBounds = Rect(x = 40f, y = 40f, width = 120f, height = 120f)
        val circle =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(value = 50f, unit = LengthUnit.PERCENT),
                        cy = Length(value = 50f, unit = LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.ViewBox,
            )
        val doc = Build.document { svg(viewBox = viewportRect) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val scope = projectionTestScope(doc = doc)
        val result = ClipProjection.project(scope = scope, clipPath = circle, targetBounds = fixtureTargetBounds)
        val def = result.requireClipped()
        val child = def.children.single()
        val expected = ShapeGeometry.ellipsePath(cx = 100f, cy = 100f, rx = 100f, ry = 100f)
        assertEquals(
            expected = expected,
            actual = child.path,
            message = "view-box circle resolves closest-side against 200×200 viewport → r=100, independent of targetBounds",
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
        val scope = projectionTestScope(doc = doc)
        return ClipProjection.project(scope = scope, clipPath = shape, targetBounds = targetBounds)
    }

    /**
     * Unwrap a [ClipProjection.ClipResolution.Clipped] or fail with a
     * descriptive message.
     */
    private fun ClipProjection.ClipResolution.requireClipped(): ClipDefinition =
        when (this) {
            ClipProjection.ClipResolution.None -> fail(message = "expected Clipped but got None")
            ClipProjection.ClipResolution.Hidden -> fail(message = "expected Clipped but got Hidden")
            is ClipProjection.ClipResolution.Masked -> fail(message = "expected Clipped but got Masked")
            is ClipProjection.ClipResolution.Clipped -> definition
        }
}
