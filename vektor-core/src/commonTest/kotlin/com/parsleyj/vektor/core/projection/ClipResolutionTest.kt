package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.ShapeGeometry
import com.parsleyj.vektor.core.projection.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.GeometryBox
import com.parsleyj.vektor.core.style.InheritingCascadeStyle
import com.parsleyj.vektor.core.style.ShapeRadius
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.Visibility
import com.parsleyj.vektor.set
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

    private fun roots(doc: SvgDocument): List<Renderable> {
        val root = assertIs<Container>(pg(doc, { false }, null, NoopIssueSink).single())
        return root.children
    }

    // ---- definitional skip ---------------------------------------------------

    @Test
    fun `clipPath children emit no direct renderables`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c") { circle(cx = 0f, cy = 0f, r = 5f) }
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
            }
        val children = roots(doc)
        assertEquals(1, children.size, "only the rect renders; the clipPath is definitional")
        assertIs<PathLike>(children.single())
    }

    // ---- leaf resolution -------------------------------------------------------

    /** @covers SVG11.14.3.07, SVG11.14.3.11 */
    @Test
    fun `leaf with clip-path carries the resolved definition`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("c")))
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        val clip = assertNotNull(leaf.clip, "clip-path=url(#c) must resolve")
        assertNull(clip.intersect)
        val child = clip.children.single()
        assertEquals(Affine.identity(), child.ctm)
        assertEquals(FillRule.NonZero, child.fillRule)
        assertNull(child.intersect)
        assertTrue(
            child.path.commands.isNotEmpty(),
            "clip geometry must be the lowered circle path",
        )
    }

    @Test
    fun `clipPath and child transforms compose into the clip child ctm`() {
        val tClip = Affine.translate(10f, 0f)
        val tChild = Affine.scale(2f, 2f)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c", transform = tClip) {
                        circle(cx = 0f, cy = 0f, r = 5f, transform = tChild)
                    }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("c")))
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        val child = assertNotNull(leaf.clip).children.single()
        assertEquals(tClip * tChild, child.ctm)
    }

    /** @covers SVG11.14.3.13 */
    @Test
    fun `clip child fillRule comes from cascaded clip-rule`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(clipRule = FillRule.EvenOdd)) {
                    clipPath(id = "c") { circle(cx = 0f, cy = 0f, r = 5f) }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("c")))
                }
            }
        // The cascade must run for clip-rule to land on the clip child.
        val cascaded = InheritingCascadeStyle()(doc, NoopIssueSink)
        val leaf = assertIs<PathLike>(roots(cascaded).single())
        val child = assertNotNull(leaf.clip).children.single()
        assertEquals(FillRule.EvenOdd, child.fillRule)
    }

    @Test
    fun `clip-rule evenodd on an ancestor g is inherited into the clipPath child fillRule`() {
        // Mirrors the resvg clip-rule-from-parent-node fixture:
        // <g clip-rule="evenodd"> <clipPath id="c"><path/></clipPath> </g>
        // The cascade must flow the ancestor's clip-rule down to the shape child
        // so the harvested ClipChild carries FillRule.EvenOdd.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(clipRule = FillRule.EvenOdd)) {
                        clipPath(id = "c") {
                            // clip-rule intentionally absent on this child
                            circle(cx = 5f, cy = 5f, r = 5f)
                        }
                        rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("c")))
                    }
                }
            }
        val cascaded = InheritingCascadeStyle()(doc, NoopIssueSink)
        // roots() returns the <g> container; the rect leaf is inside it
        val group = assertIs<Container>(roots(cascaded).single())
        val leaf = assertIs<PathLike>(group.children.single())
        val child = assertNotNull(leaf.clip).children.single()
        assertEquals(FillRule.EvenOdd, child.fillRule)
    }

    @Test
    fun `a visibility hidden clip child still contributes its geometry to the silhouette`() {
        // The inverse of display:none (which prunes the child and shrinks the
        // clip region): visibility:hidden on a <clipPath> child must NOT remove
        // it from the clip silhouette. The clip mask is built from child
        // geometry and ignores the visible flag, so the hidden child is retained.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c") {
                        circle(cx = 5f, cy = 5f, r = 5f, style = Style(visibility = Visibility.Hidden))
                    }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("c")))
                }
            }
        // Run the cascade so visibility:hidden is resolved on the clip child.
        val cascaded = InheritingCascadeStyle()(doc, NoopIssueSink)
        val leaf = assertIs<PathLike>(roots(cascaded).single())
        val clip = assertNotNull(leaf.clip, "clip-path=url(#c) must resolve to a non-empty silhouette")
        val child = clip.children.single()
        assertTrue(
            child.path.commands.isNotEmpty(),
            "a visibility:hidden clip child must STILL contribute its path geometry " +
                "(unlike display:none, which removes it)",
        )
    }

    @Test
    fun `two clip children both contribute`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c") {
                        circle(cx = 2f, cy = 2f, r = 2f)
                        rect(x = 6f, y = 6f, width = 3f, height = 3f)
                    }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("c")))
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        assertEquals(2, assertNotNull(leaf.clip).children.size)
    }

    // ---- clipPathUnits ----------------------------------------------------------

    /** @covers SVG11.14.3.12 */
    @Test
    fun `objectBoundingBox prepends the target bbox mapping`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c", units = ClipPathUnits.OBJECT_BOUNDING_BOX) {
                        circle(cx = 0.5f, cy = 0.5f, r = 0.5f)
                    }
                    rect(x = 10f, y = 20f, width = 40f, height = 30f, style = Style(clipPath = ClipPathValue.Ref("c")))
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        val child = assertNotNull(leaf.clip).children.single()
        assertEquals(Affine.translate(10f, 20f) * Affine.scale(40f, 30f), child.ctm)
    }

    @Test
    fun `objectBoundingBox uses geometry bounds not the stroke outset`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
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
                                clipPath = ClipPathValue.Ref("c"),
                                stroke = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)),
                                strokeWidth = 8f,
                            ),
                    )
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        val child = assertNotNull(leaf.clip).children.single()
        assertEquals(
            Affine.translate(10f, 20f) * Affine.scale(40f, 30f),
            child.ctm,
            "object bounding box is the GEOMETRY box — no half-stroke outset",
        )
    }

    // ---- containers ----------------------------------------------------------------

    @Test
    fun `group with clip-path carries the definition on its container`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c") { circle(cx = 0f, cy = 0f, r = 5f) }
                    g(style = Style(clipPath = ClipPathValue.Ref("c"))) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    }
                }
            }
        val g = assertIs<Container>(roots(doc).single())
        assertNotNull(g.clip, "group clipping rides the Container renderable")
        val inner = assertIs<PathLike>(g.children.single())
        assertNull(inner.clip, "the child itself is unclipped — the group's output is")
    }

    // ---- chaining --------------------------------------------------------------------

    @Test
    fun `clip-path on the clipPath element chains as intersect`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "outer") { rect(x = 0f, y = 0f, width = 4f, height = 4f) }
                    clipPath(id = "c", style = Style(clipPath = ClipPathValue.Ref("outer"))) {
                        circle(cx = 5f, cy = 5f, r = 5f)
                    }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("c")))
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        val clip = assertNotNull(leaf.clip)
        val intersect = assertNotNull(clip.intersect, "chained clipPath must intersect")
        assertEquals(1, intersect.children.size)
    }

    @Test
    fun `clip-path on a clip child chains on that child`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "limit") { rect(x = 0f, y = 0f, width = 4f, height = 4f) }
                    clipPath(id = "c") {
                        circle(cx = 5f, cy = 5f, r = 5f, style = Style(clipPath = ClipPathValue.Ref("limit")))
                    }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("c")))
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        val child = assertNotNull(leaf.clip).children.single()
        assertNotNull(child.intersect, "the child's own clip-path intersects its contribution")
    }

    // SEMANTIC MIGRATION: originally pinned the spec's
    // render-nothing error semantics for cycles. The resvg oracle
    // (masking/clipPath/recursive*, scores 75–86 under hide vs ~100 under
    // ignore) leniently IGNORES the repeating reference edge instead; the
    // visited set still guarantees termination.
    @Test
    fun `reference cycle is ignored at the repeating edge`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "a", style = Style(clipPath = ClipPathValue.Ref("b"))) {
                        rect(x = 0f, y = 0f, width = 4f, height = 4f)
                    }
                    clipPath(id = "b", style = Style(clipPath = ClipPathValue.Ref("a"))) {
                        rect(x = 0f, y = 0f, width = 4f, height = 4f)
                    }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("a")))
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        val clip = assertNotNull(leaf.clip, "the element still clips")
        val viaB = assertNotNull(clip.intersect, "a chains into b")
        assertNull(viaB.intersect, "b's reference back to a is the ignored cycle edge")
    }

    @Test
    fun `self-referencing clipPath ignores its own chain`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "a", style = Style(clipPath = ClipPathValue.Ref("a"))) {
                        rect(x = 0f, y = 0f, width = 4f, height = 4f)
                    }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("a")))
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        val clip = assertNotNull(leaf.clip)
        assertNull(clip.intersect, "the self-reference is ignored; children still clip")
    }

    @Test
    fun `clipPath transform applies in user space outside the obb mapping`() {
        val t = Affine.translate(100f, -40f)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c", units = ClipPathUnits.OBJECT_BOUNDING_BOX, transform = t) {
                        rect(x = 0.2f, y = 0.2f, width = 0.6f, height = 0.6f)
                    }
                    rect(x = 0f, y = 0f, width = 200f, height = 200f, style = Style(clipPath = ClipPathValue.Ref("c")))
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        val child = assertNotNull(leaf.clip).children.single()
        assertEquals(
            t * (Affine.translate(0f, 0f) * Affine.scale(200f, 200f)),
            child.ctm,
            "transform ∘ units, NOT units ∘ transform — translate(100) is user units, not bbox widths",
        )
    }

    // ---- degenerate references -----------------------------------------------------------

    /** @covers SVG11.14.3.15 */
    @Test
    fun `empty clipPath hides the element`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "empty") { }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("empty")))
                }
            }
        assertEquals(0, roots(doc).size, "an empty clip region clips everything away")
    }

    @Test
    fun `missing clip id is lenient — element renders unclipped`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("nope")))
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        assertNull(leaf.clip)
    }

    @Test
    fun `invalid container child inside clipPath is skipped`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c") {
                        g { rect(x = 0f, y = 0f, width = 1f, height = 1f) }
                        circle(cx = 5f, cy = 5f, r = 5f)
                    }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("c")))
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        assertEquals(
            1,
            assertNotNull(leaf.clip).children.size,
            "spec restricts clipPath children to shapes; the <g> is skipped",
        )
    }

    @Test
    fun `clip path data is shared by reference with the source lowering`() {
        val pathData =
            PathData(
                persistentListOf(
                    PathCommand.MoveTo(0f, 0f),
                    PathCommand.LineTo(8f, 0f),
                    PathCommand.LineTo(8f, 8f),
                    PathCommand.Close,
                ),
            )
        var clipPathChild: SvgPath? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c") {
                        clipPathChild = path { } // placeholder, replaced below
                    }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("c")))
                }
            }
        val withData =
            doc.set(
                assertNotNull(clipPathChild).nodeId,
                SvgPath.D,
                pathData,
            )
        val leaf = assertIs<PathLike>(roots(withData).single())
        val child = assertNotNull(leaf.clip).children.single()
        assertSame(pathData, child.path, "renderer caches key on PathData — no copies")
    }

    // ---- stroke-box plumbing integration (MSK-2 #168) --------------------------------

    /**
     * Integration regression for the stroke-box plumbing fix: verifies that the
     * FULL projection path ([BasicShapesProjectGeometry] → [ClipProjection]) threads
     * the element's stroke width into [ClipProjection.resolve] so `StrokeBox`
     * correctly outsets the reference box by half the stroke width.
     *
     * Scenario: `<rect x=20 y=20 width=160 height=160>` with `stroke-width=20` and
     * `clip-path="circle() stroke-box"`. Geometry bounds = `Rect(20,20,160,160)`.
     * Stroke-box outset by hw=10 → `Rect(10,10,180,180)`. Circle closest-side from
     * centre (100,100) in the outset box = min(90,90,90,90) = 90.
     * Expected clip: `ellipsePath(cx=100, cy=100, rx=90, ry=90)`.
     *
     * If [ProjectGeometry] passes `strokeWidth=0` (the old default), closest-side
     * is computed against the un-outset `Rect(20,20,160,160)` → r=80 (WRONG).
     */
    @Test
    fun `stroke-box clip circle is outset by half the element stroke width through the full pipeline`() {
        val strokeBoxClip =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(50f, LengthUnit.PERCENT),
                        cy = Length(50f, LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.StrokeBox,
            )
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(
                        x = 20f,
                        y = 20f,
                        width = 160f,
                        height = 160f,
                        style =
                            Style(
                                clipPath = strokeBoxClip,
                                stroke = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)),
                                strokeWidth = 20f,
                            ),
                    )
                }
            }
        val leaf = assertIs<PathLike>(roots(doc).single())
        val clipDef = assertNotNull(leaf.clip, "stroke-box circle() clip-path must resolve to a Clipped definition")
        val clipChild = clipDef.children.let(::assertNotNull).single()
        // Geometry bounds: Rect(20,20,160,160). Stroke-box outset by hw=10: Rect(10,10,180,180).
        // Circle closest-side at (100,100) in Rect(10,10,180,180): min(90,90,90,90)=90.
        val expected = ShapeGeometry.ellipsePath(cx = 100f, cy = 100f, rx = 90f, ry = 90f)
        assertEquals(
            expected,
            clipChild.path,
            "stroke-box must outset the reference box by half-stroke (hw=10) before computing the radius; " +
                "r=90 from outset box Rect(10,10,180,180); if r=80, the strokeWidth was not threaded through",
        )
    }
}
