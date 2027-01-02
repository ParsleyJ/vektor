package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.ClipPathUnits
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.GeometryBox
import com.parsleyj.vektor.document.style.ShapeRadius
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.Visibility
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.testsupport.svgDoc
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Projection contracts for clip-path resolution: reference
 * lookup through [SvgDocument.getElementById], per-child
 * (path, ctm, fillRule, intersect) harvesting, clipPathUnits math,
 * intersection chaining with the cycle guard, and the hidden/lenient
 * outcomes for degenerate references.
 */
class ClipResolutionTest {
    private val pg = BasicShapesProjectGeometry()

    @Test
    fun `clipPath children emit no direct renderables`() {
        val doc =
            svgDoc {
                clipPath(id = "c") { circle(cx = 0f, cy = 0f, r = 5f) }
                rect(x = 0f, y = 0f, width = 1f, height = 1f)
            }
        val children = roots(doc = doc)
        assertEquals(
            expected = 1,
            actual = children.size,
            message = "only the rect renders; the clipPath is definitional",
        )
        assertIs<PathLike>(value = children.single())
    }

    // ---- definitional skip ---------------------------------------------------

    /** @covers SVG11.14.3.07, SVG11.14.3.11 */
    @Test
    fun `leaf with clip-path carries the resolved definition`() {
        val doc =
            svgDoc {
                clipPath(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref(id = "c")))
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        val clip = assertNotNull(actual = leaf.clip, message = "clip-path=url(#c) must resolve")
        assertNull(actual = clip.intersect)
        val child = clip.children.single()
        assertEquals(expected = Affine.identity(), actual = child.ctm)
        assertEquals(expected = FillRule.NonZero, actual = child.fillRule)
        assertNull(actual = child.intersect)
        assertTrue(
            actual = child.path.commands.isNotEmpty(),
            message = "clip geometry must be the lowered circle path",
        )
    }

    // ---- leaf resolution -------------------------------------------------------

    @Test
    fun `clipPath and child transforms compose into the clip child ctm`() {
        val tClip = Affine.translate(tx = 10f, ty = 0f)
        val tChild = Affine.scale(sx = 2f, sy = 2f)
        val doc =
            svgDoc {
                clipPath(id = "c", transform = tClip) {
                    circle(cx = 0f, cy = 0f, r = 5f, transform = tChild)
                }
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref(id = "c")))
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        val child = assertNotNull(actual = leaf.clip).children.single()
        assertEquals(expected = tClip * tChild, actual = child.ctm)
    }

    /** @covers SVG11.14.3.13 */
    @Test
    fun `clip child fillRule comes from cascaded clip-rule`() {
        val doc =
            svgDoc(style = Style(clipRule = FillRule.EvenOdd)) {
                clipPath(id = "c") { circle(cx = 0f, cy = 0f, r = 5f) }
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref(id = "c")))
            }
        // The cascade must run for clip-rule to land on the clip child.
        val cascaded = InheritingCascadeStyle()(doc = doc, onIssue = NoopIssueSink)
        val leaf = assertIs<PathLike>(value = roots(doc = cascaded).single())
        val child = assertNotNull(actual = leaf.clip).children.single()
        assertEquals(expected = FillRule.EvenOdd, actual = child.fillRule)
    }

    @Test
    fun `clip-rule evenodd on an ancestor g is inherited into the clipPath child fillRule`() {
        // Mirrors the resvg clip-rule-from-parent-node fixture:
        // <g clip-rule="evenodd"> <clipPath id="c"><path/></clipPath> </g>
        // The cascade must flow the ancestor's clip-rule down to the shape child
        // so the harvested ClipChild carries FillRule.EvenOdd.
        val doc =
            svgDoc {
                g(style = Style(clipRule = FillRule.EvenOdd)) {
                    clipPath(id = "c") {
                        // clip-rule intentionally absent on this child
                        circle(cx = 5f, cy = 5f, r = 5f)
                    }
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 10f,
                        height = 10f,
                        style = Style(clipPath = ClipPathValue.Ref(id = "c")),
                    )
                }
            }
        val cascaded = InheritingCascadeStyle()(doc = doc, onIssue = NoopIssueSink)
        // roots() returns the <g> container; the rect leaf is inside it
        val group = assertIs<Container>(value = roots(doc = cascaded).single())
        val leaf = assertIs<PathLike>(value = group.children.single())
        val child = assertNotNull(actual = leaf.clip).children.single()
        assertEquals(expected = FillRule.EvenOdd, actual = child.fillRule)
    }

    @Test
    fun `a visibility hidden clip child still contributes its geometry to the silhouette`() {
        // The inverse of display:none (which prunes the child and shrinks the
        // clip region): visibility:hidden on a <clipPath> child must NOT remove
        // it from the clip silhouette. The clip mask is built from child
        // geometry and ignores the visible flag, so the hidden child is retained.
        val doc =
            svgDoc {
                clipPath(id = "c") {
                    circle(cx = 5f, cy = 5f, r = 5f, style = Style(visibility = Visibility.Hidden))
                }
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref(id = "c")))
            }
        // Run the cascade so visibility:hidden is resolved on the clip child.
        val cascaded = InheritingCascadeStyle()(doc = doc, onIssue = NoopIssueSink)
        val leaf = assertIs<PathLike>(value = roots(doc = cascaded).single())
        val clip =
            assertNotNull(actual = leaf.clip, message = "clip-path=url(#c) must resolve to a non-empty silhouette")
        val child = clip.children.single()
        assertTrue(
            actual = child.path.commands.isNotEmpty(),
            message =
                "a visibility:hidden clip child must STILL contribute its path geometry " +
                    "(unlike display:none, which removes it)",
        )
    }

    @Test
    fun `two clip children both contribute`() {
        val doc =
            svgDoc {
                clipPath(id = "c") {
                    circle(cx = 2f, cy = 2f, r = 2f)
                    rect(x = 6f, y = 6f, width = 3f, height = 3f)
                }
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref(id = "c")))
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        assertEquals(expected = 2, actual = assertNotNull(actual = leaf.clip).children.size)
    }

    /** @covers SVG11.14.3.12 */
    @Test
    fun `objectBoundingBox prepends the target bbox mapping`() {
        val doc =
            svgDoc {
                clipPath(id = "c", units = ClipPathUnits.OBJECT_BOUNDING_BOX) {
                    circle(cx = 0.5f, cy = 0.5f, r = 0.5f)
                }
                rect(x = 10f, y = 20f, width = 40f, height = 30f, style = Style(clipPath = ClipPathValue.Ref(id = "c")))
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        val child = assertNotNull(actual = leaf.clip).children.single()
        assertEquals(
            expected = Affine.translate(tx = 10f, ty = 20f) * Affine.scale(sx = 40f, sy = 30f),
            actual = child.ctm,
        )
    }

    // ---- clipPathUnits ----------------------------------------------------------

    @Test
    fun `objectBoundingBox uses geometry bounds not the stroke outset`() {
        val doc =
            svgDoc {
                clipPath(id = "c", units = ClipPathUnits.OBJECT_BOUNDING_BOX) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
                rect(
                    x = 10f,
                    y = 20f,
                    width = 40f,
                    height = 30f,
                    style =
                        Style(
                            clipPath = ClipPathValue.Ref(id = "c"),
                            stroke = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                            strokeWidth = 8f,
                        ),
                )
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        val child = assertNotNull(actual = leaf.clip).children.single()
        assertEquals(
            expected = Affine.translate(tx = 10f, ty = 20f) * Affine.scale(sx = 40f, sy = 30f),
            actual = child.ctm,
            message = "object bounding box is the GEOMETRY box — no half-stroke outset",
        )
    }

    @Test
    fun `group with clip-path carries the definition on its container`() {
        val doc =
            svgDoc {
                clipPath(id = "c") { circle(cx = 0f, cy = 0f, r = 5f) }
                g(style = Style(clipPath = ClipPathValue.Ref(id = "c"))) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                }
            }
        val g = assertIs<Container>(value = roots(doc = doc).single())
        assertNotNull(actual = g.clip, message = "group clipping rides the Container renderable")
        val inner = assertIs<PathLike>(value = g.children.single())
        assertNull(actual = inner.clip, message = "the child itself is unclipped — the group's output is")
    }

    // ---- containers ----------------------------------------------------------------

    @Test
    fun `clip-path on the clipPath element chains as intersect`() {
        val doc =
            svgDoc {
                clipPath(id = "outer") { rect(x = 0f, y = 0f, width = 4f, height = 4f) }
                clipPath(id = "c", style = Style(clipPath = ClipPathValue.Ref(id = "outer"))) {
                    circle(cx = 5f, cy = 5f, r = 5f)
                }
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref(id = "c")))
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        val clip = assertNotNull(actual = leaf.clip)
        val intersect = assertNotNull(actual = clip.intersect, message = "chained clipPath must intersect")
        assertEquals(expected = 1, actual = intersect.children.size)
    }

    // ---- chaining --------------------------------------------------------------------

    @Test
    fun `clip-path on a clip child chains on that child`() {
        val doc =
            svgDoc {
                clipPath(id = "limit") { rect(x = 0f, y = 0f, width = 4f, height = 4f) }
                clipPath(id = "c") {
                    circle(cx = 5f, cy = 5f, r = 5f, style = Style(clipPath = ClipPathValue.Ref(id = "limit")))
                }
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref(id = "c")))
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        val child = assertNotNull(actual = leaf.clip).children.single()
        assertNotNull(actual = child.intersect, message = "the child's own clip-path intersects its contribution")
    }

    // SEMANTIC MIGRATION: originally pinned the spec's
    // render-nothing error semantics for cycles. The resvg oracle
    // (masking/clipPath/recursive*, scores 75–86 under hide vs ~100 under
    // ignore) leniently IGNORES the repeating reference edge instead; the
    // visited set still guarantees termination.
    @Test
    fun `reference cycle is ignored at the repeating edge`() {
        val doc =
            svgDoc {
                clipPath(id = "a", style = Style(clipPath = ClipPathValue.Ref(id = "b"))) {
                    rect(x = 0f, y = 0f, width = 4f, height = 4f)
                }
                clipPath(id = "b", style = Style(clipPath = ClipPathValue.Ref(id = "a"))) {
                    rect(x = 0f, y = 0f, width = 4f, height = 4f)
                }
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref(id = "a")))
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        val clip = assertNotNull(actual = leaf.clip, message = "the element still clips")
        val viaB = assertNotNull(actual = clip.intersect, message = "a chains into b")
        assertNull(actual = viaB.intersect, message = "b's reference back to a is the ignored cycle edge")
    }

    @Test
    fun `self-referencing clipPath ignores its own chain`() {
        val doc =
            svgDoc {
                clipPath(id = "a", style = Style(clipPath = ClipPathValue.Ref(id = "a"))) {
                    rect(x = 0f, y = 0f, width = 4f, height = 4f)
                }
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref(id = "a")))
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        val clip = assertNotNull(actual = leaf.clip)
        assertNull(actual = clip.intersect, message = "the self-reference is ignored; children still clip")
    }

    @Test
    fun `clipPath transform applies in user space outside the obb mapping`() {
        val t = Affine.translate(tx = 100f, ty = -40f)
        val doc =
            svgDoc {
                clipPath(id = "c", units = ClipPathUnits.OBJECT_BOUNDING_BOX, transform = t) {
                    rect(x = 0.2f, y = 0.2f, width = 0.6f, height = 0.6f)
                }
                rect(x = 0f, y = 0f, width = 200f, height = 200f, style = Style(clipPath = ClipPathValue.Ref(id = "c")))
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        val child = assertNotNull(actual = leaf.clip).children.single()
        assertEquals(
            expected = t * (Affine.translate(tx = 0f, ty = 0f) * Affine.scale(sx = 200f, sy = 200f)),
            actual = child.ctm,
            message = "transform ∘ units, NOT units ∘ transform — translate(100) is user units, not bbox widths",
        )
    }

    /** @covers SVG11.14.3.15 */
    @Test
    fun `empty clipPath hides the element`() {
        val doc =
            svgDoc {
                clipPath(id = "empty") { }
                rect(
                    x = 0f,
                    y = 0f,
                    width = 10f,
                    height = 10f,
                    style = Style(clipPath = ClipPathValue.Ref(id = "empty")),
                )
            }
        assertEquals(
            expected = 0,
            actual = roots(doc = doc).size,
            message = "an empty clip region clips everything away",
        )
    }

    // ---- degenerate references -----------------------------------------------------------

    @Test
    fun `missing clip id is lenient — element renders unclipped`() {
        val doc =
            svgDoc {
                rect(
                    x = 0f,
                    y = 0f,
                    width = 10f,
                    height = 10f,
                    style = Style(clipPath = ClipPathValue.Ref(id = "nope")),
                )
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        assertNull(actual = leaf.clip)
    }

    @Test
    fun `invalid container child inside clipPath is skipped`() {
        val doc =
            svgDoc {
                clipPath(id = "c") {
                    g { rect(x = 0f, y = 0f, width = 1f, height = 1f) }
                    circle(cx = 5f, cy = 5f, r = 5f)
                }
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref(id = "c")))
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        assertEquals(
            expected = 1,
            actual = assertNotNull(actual = leaf.clip).children.size,
            message = "spec restricts clipPath children to shapes; the <g> is skipped",
        )
    }

    @Test
    fun `clip path data is shared by reference with the source lowering`() {
        val pathData =
            PathData(
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 0f, y = 0f),
                        PathCommand.LineTo(x = 8f, y = 0f),
                        PathCommand.LineTo(x = 8f, y = 8f),
                        PathCommand.Close,
                    ),
            )
        var clipPathChild: SvgPath? = null
        val doc =
            svgDoc {
                clipPath(id = "c") {
                    clipPathChild = path { } // placeholder, replaced below
                }
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref(id = "c")))
            }
        val withData =
            doc.set(
                id = assertNotNull(actual = clipPathChild).nodeId,
                attr = SvgPath.D,
                value = pathData,
            )
        val leaf = assertIs<PathLike>(value = roots(doc = withData).single())
        val child = assertNotNull(actual = leaf.clip).children.single()
        assertSame(expected = pathData, actual = child.path, message = "renderer caches key on PathData — no copies")
    }

    /**
     * Integration regression for the stroke-box plumbing fix: verifies that the
     * FULL projection path ([BasicShapesProjectGeometry] → [ClipProjection]) threads
     * the element's stroke width into [ClipProjection.project] so `StrokeBox`
     * correctly outsets the reference box by half the stroke width.
     *
     * Scenario: `<rect x=20 y=20 width=160 height=160>` with `stroke-width=20` and
     * `clip-path="circle() stroke-box"`. Geometry bounds = `Rect(20,20,160,160)`.
     * Stroke-box outset by hw=10 → `Rect(10,10,180,180)`. Circle closest-side from
     * centre (100,100) in the outset box = min(90,90,90,90) = 90.
     * Expected clip: `ellipsePath(cx=100, cy=100, rx=90, ry=90)`.
     *
     * If [com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry] passes `strokeWidth=0` (the old default), closest-side
     * is computed against the un-outset `Rect(20,20,160,160)` → r=80 (WRONG).
     */
    @Test
    fun `stroke-box clip circle is outset by half the element stroke width through the full pipeline`() {
        val strokeBoxClip =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(value = 50f, unit = LengthUnit.PERCENT),
                        cy = Length(value = 50f, unit = LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.StrokeBox,
            )
        val doc =
            svgDoc {
                rect(
                    x = 20f,
                    y = 20f,
                    width = 160f,
                    height = 160f,
                    style =
                        Style(
                            clipPath = strokeBoxClip,
                            stroke = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                            strokeWidth = 20f,
                        ),
                )
            }
        val leaf = assertIs<PathLike>(value = roots(doc = doc).single())
        val clipDef =
            assertNotNull(
                actual = leaf.clip,
                message = "stroke-box circle() clip-path must resolve to a Clipped definition",
            )
        val clipChild = clipDef.children.let(block = ::assertNotNull).single()
        // Geometry bounds: Rect(20,20,160,160). Stroke-box outset by hw=10: Rect(10,10,180,180).
        // Circle closest-side at (100,100) in Rect(10,10,180,180): min(90,90,90,90)=90.
        val expected = ShapeGeometry.ellipsePath(cx = 100f, cy = 100f, rx = 90f, ry = 90f)
        assertEquals(
            expected = expected,
            actual = clipChild.path,
            message =
                "stroke-box must outset the reference box by half-stroke (hw=10) before computing the radius; " +
                    "r=90 from outset box Rect(10,10,180,180); if r=80, the strokeWidth was not threaded through",
        )
    }

    // ---- stroke-box plumbing integration --------------------------------

    private fun roots(doc: SvgDocument): List<Renderable> {
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        return root.children
    }
}
