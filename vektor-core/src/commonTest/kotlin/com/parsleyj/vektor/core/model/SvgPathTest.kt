package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.g
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.set
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.path
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.PathScope
import com.parsleyj.vektor.core.path.arcTo
import com.parsleyj.vektor.core.path.close
import com.parsleyj.vektor.core.path.cubicTo
import com.parsleyj.vektor.core.path.lineTo
import com.parsleyj.vektor.core.path.moveTo
import com.parsleyj.vektor.core.path.quadTo
import com.parsleyj.vektor.core.projection.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.style.InheritingCascadeStyle
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.svg
import com.parsleyj.vektor.core.testutil.assertCloseTo
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.fail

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
                        moveTo(0f, 0f)
                        lineTo(10f, 0f)
                        cubicTo(11f, 1f, 12f, 2f, 13f, 3f)
                        quadTo(14f, 4f, 15f, 5f)
                        arcTo(rx = 5f, ry = 5f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 20f, y = 0f)
                        close()
                    }
                }
            }
        val path = assertIs<SvgPath>(doc.root.children.single())
        assertEquals(
            persistentListOf(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.CubicTo(11f, 1f, 12f, 2f, 13f, 3f),
                PathCommand.QuadTo(14f, 4f, 15f, 5f),
                PathCommand.ArcTo(5f, 5f, 0f, largeArc = false, sweep = true, x = 20f, y = 0f),
                PathCommand.Close,
            ),
            path.d.commands,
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
                        moveTo(0f, 0f)
                        notch(10f)
                        close()
                    }
                }
            }
        val path = assertIs<SvgPath>(doc.root.children.single())
        assertEquals(
            persistentListOf(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 5f),
                PathCommand.LineTo(12f, 0f),
                PathCommand.Close,
            ),
            path.d.commands,
        )
    }

    @Test
    fun `path dsl carries style and transform`() {
        val t = Affine.translate(3f, 4f)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path(style = Style(fill = Paint.Solid(TestColors.RED)), transform = t) {
                        moveTo(0f, 0f)
                        lineTo(1f, 1f)
                    }
                }
            }
        val path = assertIs<SvgPath>(doc.root.children.single())
        assertEquals(Paint.Solid(TestColors.RED), path.style.fill)
        assertEquals(t, path.transform)
    }

    // ---- cascade -------------------------------------------------------------

    @Test
    fun `path inherits fill through a group`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(fill = Paint.Solid(TestColors.RED))) {
                        path {
                            moveTo(0f, 0f)
                            lineTo(1f, 1f)
                        }
                    }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val g = assertIs<SvgG>(out.root.children.single())
        val path = assertIs<SvgPath>(g.children.single())
        assertEquals(Paint.Solid(TestColors.RED), path.style.fill)
    }

    // ---- projection ------------------------------------------------------------

    private fun projectSingle(doc: SvgDocument): PathLike {
        val root = assertIs<Container>(pg(doc, { false }, null, NoopIssueSink).single())
        return assertIs<PathLike>(root.children.single())
    }

    @Test
    fun `projection passes the PathData reference through untouched`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path {
                        moveTo(0f, 0f)
                        lineTo(10f, 20f)
                    }
                }
            }
        val source = assertIs<SvgPath>(doc.root.children.single())
        val leaf = projectSingle(doc)
        assertSame(source.d, leaf.path, "renderer cache keys on PathData; no copy allowed")
    }

    @Test
    fun `line-only path bounds are the point AABB`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path {
                        moveTo(5f, 10f)
                        lineTo(25f, 2f)
                        lineTo(15f, 30f)
                        close()
                    }
                }
            }
        assertEquals(Rect(5f, 2f, 20f, 28f), projectSingle(doc).bounds)
    }

    @Test
    fun `curve bounds use curve extrema not control points`() {
        // Tight bounds (issue #76): <path> projects to the SVG-spec geometry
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
                        moveTo(0f, 0f)
                        quadTo(50f, -40f, 100f, 0f)
                    }
                }
            }
        val b = projectSingle(doc).bounds
        assertEquals(Rect(0f, -20f, 100f, 20f), b)
    }

    @Test
    fun `arc bounds use the swept extent not the full ellipse`() {
        // Tight bounds (issue #76): <path> projects to the swept arc extent,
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
                        moveTo(0f, 0f)
                        arcTo(rx = 10f, ry = 10f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 20f, y = 0f)
                    }
                }
            }
        // Tight box Rect(0,-10,20,10); the swept y-cardinal is computed via
        // trig, so compare edges with a tolerance (e.g. y=-10 lands at
        // -10.000002 from sin(3π/2)).
        val b = projectSingle(doc).bounds
        assertCloseTo(0f, b.x, epsilon = 1e-3f, message = "left")
        assertCloseTo(-10f, b.y, epsilon = 1e-3f, message = "top (swept y-cardinal at -10)")
        assertCloseTo(20f, b.right, epsilon = 1e-3f, message = "right")
        assertCloseTo(0f, b.bottom, epsilon = 1e-3f, message = "bottom (unswept y=+10 excluded)")
    }

    @Test
    fun `arc with degenerate radii bounds like a line`() {
        // rx=0 → the arc renders as a straight line per spec; bounds are
        // the endpoint box.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path {
                        moveTo(0f, 0f)
                        arcTo(rx = 0f, ry = 10f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 20f, y = 5f)
                    }
                }
            }
        assertEquals(Rect(0f, 0f, 20f, 5f), projectSingle(doc).bounds)
    }

    @Test
    fun `empty path projects to nothing`() {
        val doc =
            Build.document {
                svg(viewBox = null) { path { } }
            }
        val root = assertIs<Container>(pg(doc, { false }, null, NoopIssueSink).single())
        assertEquals(0, root.children.size)
    }

    @Test
    fun `stroked path bounds gain the half-width outset`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    path(
                        style = Style(stroke = Paint.Solid(TestColors.RED), strokeWidth = 4f),
                    ) {
                        moveTo(0f, 0f)
                        lineTo(10f, 0f)
                    }
                }
            }
        assertEquals(Rect(-2f, -2f, 14f, 4f), projectSingle(doc).bounds)
    }

    // ---- mutation -------------------------------------------------------------

    // (see `custom context-parameter helpers compose into the dsl`)

    @Test
    fun `D lens swaps path data preserving nodeId`() {
        var pathId: NodeId? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    pathId =
                        path {
                            moveTo(0f, 0f)
                            lineTo(1f, 1f)
                        }.nodeId
                }
            }
        val id = pathId ?: fail("path id not captured")
        val newData = PathData(persistentListOf(PathCommand.MoveTo(5f, 5f)))
        val updated = doc.set(id, SvgPath.D, newData)
        val path = assertIs<SvgPath>(updated.root.children.single())
        assertSame(newData, path.d)
        assertEquals(id, path.nodeId)
    }
}

/** User-defined context-parameter DSL helper under test. */
context(_: PathScope)
private fun notch(x: Float) {
    lineTo(x, 5f)
    lineTo(x + 2f, 0f)
}
