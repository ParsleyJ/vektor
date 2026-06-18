package com.parsleyj.vektor.core

import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue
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
                    add(
                        Build.path {
                            moveTo(0f, 0f)
                            lineTo(10f, 0f)
                            cubicTo(11f, 1f, 12f, 2f, 13f, 3f)
                            quadTo(14f, 4f, 15f, 5f)
                            arcTo(rx = 5f, ry = 5f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 20f, y = 0f)
                            close()
                        },
                    )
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
                    add(
                        Build.path {
                            moveTo(0f, 0f)
                            notch(10f)
                            close()
                        },
                    )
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
                    add(
                        Build.path(style = Style(fill = Paint.Solid(TestColors.RED)), transform = t) {
                            moveTo(0f, 0f)
                            lineTo(1f, 1f)
                        },
                    )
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
                        add(
                            Build.path {
                                moveTo(0f, 0f)
                                lineTo(1f, 1f)
                            },
                        )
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
        val root = assertIs<Container>(pg(doc, { false }, NoopIssueSink).single())
        return assertIs<PathLike>(root.children.single())
    }

    @Test
    fun `projection passes the PathData reference through untouched`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    add(
                        Build.path {
                            moveTo(0f, 0f)
                            lineTo(10f, 20f)
                        },
                    )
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
                    add(
                        Build.path {
                            moveTo(5f, 10f)
                            lineTo(25f, 2f)
                            lineTo(15f, 30f)
                            close()
                        },
                    )
                }
            }
        assertEquals(Rect(5f, 2f, 20f, 28f), projectSingle(doc).bounds)
    }

    @Test
    fun `curve bounds cover control points`() {
        // Covering hull semantics: the control point (50, -40) is outside
        // the curve but inside the bounds (documented loose-but-covering).
        val doc =
            Build.document {
                svg(viewBox = null) {
                    add(
                        Build.path {
                            moveTo(0f, 0f)
                            quadTo(50f, -40f, 100f, 0f)
                        },
                    )
                }
            }
        val b = projectSingle(doc).bounds
        assertEquals(Rect(0f, -40f, 100f, 40f), b)
    }

    @Test
    fun `arc bounds cover the swept ellipse`() {
        // Unit semicircle: M 0 0 A 10 10 0 0 1 20 0 sweeps through y=-10
        // (center (10,0), sweep-positive in SVG's y-down frame draws the
        // upper half). Bounds must cover x 0..20, y -10..0 at minimum;
        // the documented covering box is the FULL ellipse box, i.e.
        // y -10..10.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    add(
                        Build.path {
                            moveTo(0f, 0f)
                            arcTo(rx = 10f, ry = 10f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 20f, y = 0f)
                        },
                    )
                }
            }
        val b = projectSingle(doc).bounds
        assertTrue(b.x <= 0f && b.x + b.width >= 20f, "bounds must span the endpoints; got $b")
        assertTrue(b.y <= -10f, "bounds must cover the arc apex at y=-10; got $b")
        assertTrue(b.y + b.height >= 10f, "full-ellipse covering box; got $b")
    }

    @Test
    fun `arc with degenerate radii bounds like a line`() {
        // rx=0 → the arc renders as a straight line per spec; bounds are
        // the endpoint box.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    add(
                        Build.path {
                            moveTo(0f, 0f)
                            arcTo(rx = 0f, ry = 10f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 20f, y = 5f)
                        },
                    )
                }
            }
        assertEquals(Rect(0f, 0f, 20f, 5f), projectSingle(doc).bounds)
    }

    @Test
    fun `empty path projects to nothing`() {
        val doc =
            Build.document {
                svg(viewBox = null) { add(Build.path { }) }
            }
        val root = assertIs<Container>(pg(doc, { false }, NoopIssueSink).single())
        assertEquals(0, root.children.size)
    }

    @Test
    fun `stroked path bounds gain the half-width outset`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    add(
                        Build.path(
                            style = Style(stroke = Paint.Solid(TestColors.RED), strokeWidth = 4f),
                        ) {
                            moveTo(0f, 0f)
                            lineTo(10f, 0f)
                        },
                    )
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
                    val p =
                        Build.path {
                            moveTo(0f, 0f)
                            lineTo(1f, 1f)
                        }
                    add(p)
                    pathId = p.nodeId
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
