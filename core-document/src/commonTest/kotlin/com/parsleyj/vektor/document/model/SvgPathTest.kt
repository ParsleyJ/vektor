package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.PathScope
import com.parsleyj.vektor.build.arcTo
import com.parsleyj.vektor.build.close
import com.parsleyj.vektor.build.cubicTo
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.quadTo
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.fail
import com.parsleyj.vektor.build.document

/**
 * Contracts for [SvgPath]: the context-parameter command
 * DSL, cascade participation, projection to [PathLike] with covering
 * bounds, and mutation via the [SvgPath.D] lens.
 */
class SvgPathTest {
    private val pg = BasicShapesProjectGeometry()
    private val cascade = InheritingCascadeStyle()

    // ---- DSL ---------------------------------------------------------------

    @Test
    fun `path dsl builds commands in order`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path {
                        moveTo(x = 0f, y = 0f)
                        lineTo(x = 10f, y = 0f)
                        cubicTo(x1 = 11f, y1 = 1f, x2 = 12f, y2 = 2f, x = 13f, y = 3f)
                        quadTo(x1 = 14f, y1 = 4f, x = 15f, y = 5f)
                        arcTo(rx = 5f, ry = 5f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 20f, y = 0f)
                        close()
                    }
                }
            }
        val path = assertIs<SvgPath>(value = doc.root.children.single())
        assertEquals(
            expected =
                persistentListOf(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = 10f, y = 0f),
                    PathCommand.CubicTo(x1 = 11f, y1 = 1f, x2 = 12f, y2 = 2f, x = 13f, y = 3f),
                    PathCommand.QuadTo(x1 = 14f, y1 = 4f, x = 15f, y = 5f),
                    PathCommand.ArcTo(
                        rx = 5f,
                        ry = 5f,
                        xAxisRotation = 0f,
                        largeArc = false,
                        sweep = true,
                        x = 20f,
                        y = 0f,
                    ),
                    PathCommand.Close,
                ),
            actual = path.d.commands,
        )
    }

    @Test
    fun `custom context-parameter helpers compose into the dsl`() {
        // `notch` (file-bottom) is a user-defined context-parameter
        // helper: it resolves against the enclosing PathScope without
        // extension-function syntax — the point of the context-param DSL.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path {
                        moveTo(x = 0f, y = 0f)
                        notch(x = 10f)
                        close()
                    }
                }
            }
        val path = assertIs<SvgPath>(value = doc.root.children.single())
        assertEquals(
            expected =
                persistentListOf(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = 10f, y = 5f),
                    PathCommand.LineTo(x = 12f, y = 0f),
                    PathCommand.Close,
                ),
            actual = path.d.commands,
        )
    }

    @Test
    fun `path dsl carries style and transform`() {
        val t = Affine.translate(tx = 3f, ty = 4f)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path(style = Style(fill = Paint.Solid(color = TestColors.RED)), transform = t) {
                        moveTo(x = 0f, y = 0f)
                        lineTo(x = 1f, y = 1f)
                    }
                }
            }
        val path = assertIs<SvgPath>(value = doc.root.children.single())
        assertEquals(expected = Paint.Solid(color = TestColors.RED), actual = path.style.fill)
        assertEquals(expected = t, actual = path.transform)
    }

    // ---- cascade -------------------------------------------------------------

    @Test
    fun `path inherits fill through a group`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(fill = Paint.Solid(color = TestColors.RED))) {
                        path {
                            moveTo(x = 0f, y = 0f)
                            lineTo(x = 1f, y = 1f)
                        }
                    }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val g = assertIs<SvgG>(value = out.root.children.single())
        val path = assertIs<SvgPath>(value = g.children.single())
        assertEquals(expected = Paint.Solid(color = TestColors.RED), actual = path.style.fill)
    }

    // ---- projection ------------------------------------------------------------

    @Test
    fun `projection passes the PathData reference through untouched`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path {
                        moveTo(x = 0f, y = 0f)
                        lineTo(x = 10f, y = 20f)
                    }
                }
            }
        val source = assertIs<SvgPath>(value = doc.root.children.single())
        val leaf = projectSingle(doc = doc)
        assertSame(
            expected = source.d,
            actual = leaf.path,
            message = "renderer cache keys on PathData; no copy allowed",
        )
    }

    @Test
    fun `line-only path bounds are the point AABB`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path {
                        moveTo(x = 5f, y = 10f)
                        lineTo(x = 25f, y = 2f)
                        lineTo(x = 15f, y = 30f)
                        close()
                    }
                }
            }
        assertEquals(
            expected = Rect(x = 5f, y = 2f, width = 20f, height = 28f),
            actual = projectSingle(doc = doc).bounds,
        )
    }

    @Test
    fun `curve bounds use curve extrema not control points`() {
        // Tight bounds: <path> projects to the SVG-spec geometry
        // bbox — the curve's true extrema, NOT the control-point hull.
        // Quadratic P0=(0,0), P1=(50,-40), P2=(100,0):
        //  X: denom P0x-2·P1x+P2x = 0-100+100 = 0 → X monotone, x∈[0,100].
        //  Y: vertex t* = (P0y-P1y)/(P0y-2·P1y+P2y) = 40/80 = 0.5;
        //     B_y(0.5) = 2·0.5·0.5·(-40) = -20, so y∈[-20,0].
        // The control point y=-40 lies OUTSIDE the tight box; the old
        // covering hull (Rect(0,-40,100,40)) over-reached to include it.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path {
                        moveTo(x = 0f, y = 0f)
                        quadTo(x1 = 50f, y1 = -40f, x = 100f, y = 0f)
                    }
                }
            }
        val b = projectSingle(doc = doc).bounds
        assertEquals(expected = Rect(x = 0f, y = -20f, width = 100f, height = 20f), actual = b)
    }

    @Test
    fun `arc bounds use the swept extent not the full ellipse`() {
        // Tight bounds: <path> projects to the swept arc extent,
        // NOT the full-ellipse box. Semicircle M 0 0 A 10 10 0 0 1 20 0:
        // center (10,0), radius 10, point at θ is (10+10·cosθ, 10·sinθ).
        // Endpoints map to θ₁=π and θ=2π; sweep=true forces Δθ=+π, so the
        // swept interval is [π,2π]. The swept y-cardinal is at θ=3π/2 →
        // y=-10; the unswept +10 cardinal (θ=π/2) is excluded. X-extrema are
        // the endpoints (x=0,20). Tight box: Rect(0,-10,20,10) — only the
        // swept (upper-in-y-down) half, not the full y∈[-10,10] ellipse.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path {
                        moveTo(x = 0f, y = 0f)
                        arcTo(rx = 10f, ry = 10f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 20f, y = 0f)
                    }
                }
            }
        // Tight box Rect(0,-10,20,10); the swept y-cardinal is computed via
        // trig, so compare edges with a tolerance (e.g. y=-10 lands at
        // -10.000002 from sin(3π/2)).
        val b = projectSingle(doc = doc).bounds
        assertCloseTo(expected = 0f, actual = b.x, epsilon = 1e-3f, message = "left")
        assertCloseTo(expected = -10f, actual = b.y, epsilon = 1e-3f, message = "top (swept y-cardinal at -10)")
        assertCloseTo(expected = 20f, actual = b.right, epsilon = 1e-3f, message = "right")
        assertCloseTo(expected = 0f, actual = b.bottom, epsilon = 1e-3f, message = "bottom (unswept y=+10 excluded)")
    }

    @Test
    fun `arc with degenerate radii bounds like a line`() {
        // rx=0 → the arc renders as a straight line per spec; bounds are
        // the endpoint box.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path {
                        moveTo(x = 0f, y = 0f)
                        arcTo(rx = 0f, ry = 10f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 20f, y = 5f)
                    }
                }
            }
        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 20f, height = 5f),
            actual = projectSingle(doc = doc).bounds,
        )
    }

    @Test
    fun `empty path projects to nothing`() {
        val doc =
            Build.document {
                svg(viewBox = null) { path { } }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        assertEquals(expected = 0, actual = root.children.size)
    }

    @Test
    fun `stroked path bounds gain the half-width outset`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path(
                        style = Style(stroke = Paint.Solid(color = TestColors.RED), strokeWidth = 4f),
                    ) {
                        moveTo(x = 0f, y = 0f)
                        lineTo(x = 10f, y = 0f)
                    }
                }
            }
        assertEquals(
            expected = Rect(x = -2f, y = -2f, width = 14f, height = 4f),
            actual = projectSingle(doc = doc).bounds,
        )
    }

    @Test
    fun `D lens swaps path data preserving nodeId`() {
        var pathId: NodeId? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    pathId =
                        path {
                            moveTo(x = 0f, y = 0f)
                            lineTo(x = 1f, y = 1f)
                        }.nodeId
                }
            }
        val id = pathId ?: fail(message = "path id not captured")
        val newData = PathData(commands = persistentListOf(PathCommand.MoveTo(x = 5f, y = 5f)))
        val updated = doc.set(id = id, attr = SvgPath.D, value = newData)
        val path = assertIs<SvgPath>(value = updated.root.children.single())
        assertSame(expected = newData, actual = path.d)
        assertEquals(expected = id, actual = path.nodeId)
    }

    // ---- mutation -------------------------------------------------------------

    // (see `custom context-parameter helpers compose into the dsl`)

    private fun projectSingle(doc: SvgDocument): PathLike {
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        return assertIs<PathLike>(value = root.children.single())
    }
}

/** User-defined context-parameter DSL helper under test. */
context(_: PathScope)
private fun notch(x: Float) {
    lineTo(x = x, y = 5f)
    lineTo(x = x + 2f, y = 0f)
}
