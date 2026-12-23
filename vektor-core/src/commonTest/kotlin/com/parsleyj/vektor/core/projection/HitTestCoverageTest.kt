package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.internal.domain.clipChildContains
import com.parsleyj.vektor.core.projection.internal.domain.clipContains
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.asContainer
import com.parsleyj.vektor.testsupport.asTextLike
import com.parsleyj.vektor.testsupport.svgDoc
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Hit-testing coverage (ADR-0032) that complements [HitTestTest]: clip composition, `<use>`
 * attribution, the non-path leaves, singular transforms, and the viewport rule.
 */
class HitTestCoverageTest {
    private val solid = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f))

    // A 10x10 square at the origin of its own space.
    private val square =
        PathData(
            persistentListOf(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.LineTo(10f, 10f),
                PathCommand.LineTo(0f, 10f),
                PathCommand.Close,
            ),
        )

    // A 30x10 strip, wide enough to be narrowed by the square clip.
    private val strip =
        PathData(
            persistentListOf(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(30f, 0f),
                PathCommand.LineTo(30f, 10f),
                PathCommand.LineTo(0f, 10f),
                PathCommand.Close,
            ),
        )

    @Test
    fun `a clip made of several children admits a point inside any one of them`() {
        val doc =
            svgDoc(viewBox = null) {
                clipPath(id = "c") {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    rect(x = 20f, y = 0f, width = 10f, height = 10f)
                }
                rect(
                    x = 0f,
                    y = 0f,
                    width = 30f,
                    height = 10f,
                    style = Style(fill = solid, clipPath = ClipPathValue.Ref("c")),
                )
            }
        val leaf =
            doc.root.children
                .last()
                .nodeId
        assertEquals(leaf, hitAt(doc, 5f, 5f))
        assertEquals(leaf, hitAt(doc, 25f, 5f))
        assertNull(hitAt(doc, 15f, 5f))
    }

    @Test
    fun `a clip child's own ctm maps the point into the child's space`() {
        val child = ClipChild(path = square, ctm = Affine.translate(50f, 0f), fillRule = FillRule.NonZero)
        assertTrue(clipChildContains(child, Point(55f, 5f)))
        assertFalse(clipChildContains(child, Point(5f, 5f)))
    }

    @Test
    fun `a clip-level intersect narrows the union of its children`() {
        val outer = ClipDefinition(children = persistentListOf(ClipChild(square, Affine.identity(), FillRule.NonZero)))
        val clip =
            ClipDefinition(
                children = persistentListOf(ClipChild(strip, Affine.identity(), FillRule.NonZero)),
                intersect = outer,
            )
        assertTrue(clipContains(clip, Point(5f, 5f)))
        assertFalse(clipContains(clip, Point(20f, 5f)))
    }

    @Test
    fun `a child-level intersect narrows that child and leaves its sibling unclipped`() {
        val inner = ClipDefinition(children = persistentListOf(ClipChild(square, Affine.identity(), FillRule.NonZero)))
        val narrowed = ClipChild(strip, Affine.identity(), FillRule.NonZero, intersect = inner)
        val sibling = ClipChild(square, Affine(a = 1f, b = 0f, c = 0f, d = 1f, e = 20f, f = 0f), FillRule.NonZero)
        val clip = ClipDefinition(children = persistentListOf(narrowed, sibling))
        assertTrue(clipChildContains(narrowed, Point(5f, 5f)))
        assertFalse(clipChildContains(narrowed, Point(20f, 5f)))
        assertTrue(clipContains(clip, Point(20f, 5f)), "the sibling must not be narrowed by the other child's intersect")
    }

    @Test
    fun `a clip with no children admits nothing`() {
        assertFalse(clipContains(ClipDefinition(children = persistentListOf()), Point(5f, 5f)))
    }

    @Test
    fun `a use element is reported as the hit and not the element it references`() {
        val doc =
            svgDoc(viewBox = null) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid), id = "src")
                use(href = "src", x = 50f, y = 0f)
            }
        val use =
            doc.root.children
                .last()
                .nodeId
        assertEquals(use, hitAt(doc, 55f, 5f))
    }

    @Test
    fun `an image is hit inside its destination rectangle`() {
        var imageId: NodeId? = null
        val doc =
            svgDoc(viewBox = null) {
                imageId = image(href = ImageRef.Unresolved("data:x"), x = 8f, y = 8f, width = 64f, height = 64f).nodeId
            }
        assertEquals(checkNotNull(imageId), hitAt(doc, 10f, 10f))
        assertNull(hitAt(doc, 2f, 2f))
    }

    @Test
    fun `a text element is hit inside its glyph-less local bounds`() {
        val doc = svgDocOf(Build.text(x = 0f, y = 0f, runs = persistentListOf(SvgTextRun.Text("link"))))
        val text = asTextLike(asContainer(VektorPipeline.renderTree(doc).single()).children.single())
        val bounds = text.localBounds
        assertEquals(text.nodeId, hitAt(doc, bounds.x + bounds.width / 2f, bounds.y + bounds.height / 2f))
        assertNull(hitAt(doc, 10000f, 10000f))
    }

    @Test
    fun `a slot marker is hit inside its bounds`() {
        val slot =
            SlotMarker(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                bounds = Rect(0f, 0f, 10f, 10f),
                node = Build.rect(x = 0f, y = 0f, width = 10f, height = 10f),
                underlyingKind = SlotUnderlyingKind.Geometry,
            )
        assertEquals(slot.nodeId, listOf<Renderable>(slot).hitTest(Point(5f, 5f)))
        assertNull(listOf<Renderable>(slot).hitTest(Point(20f, 20f)))
    }

    @Test
    fun `a singular transform hides its whole subtree`() {
        val doc =
            svgDoc(viewBox = null) {
                g(transform = Affine(a = 0f, b = 0f, c = 0f, d = 0f, e = 0f, f = 0f)) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid))
                }
            }
        assertNull(hitAt(doc, 5f, 5f))
    }

    @Test
    fun `a container with a singular ctm hides a child that is hittable on its own`() {
        val doc =
            svgDoc(viewBox = null) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid))
            }
        val root = asContainer(VektorPipeline.renderTree(doc).single())
        val leaf = root.children.single()
        assertEquals(leaf.nodeId, listOf(leaf).hitTest(Point(5f, 5f)))
        val singular =
            Container(
                nodeId = root.nodeId,
                ctm = Affine(a = 0f, b = 0f, c = 0f, d = 0f, e = 0f, f = 0f),
                children = root.children,
                bounds = root.bounds,
            )
        assertNull(listOf<Renderable>(singular).hitTest(Point(5f, 5f)))
    }

    @Test
    fun `a root viewport does not gate hits because the painter never clips to it`() {
        val doc =
            svgDoc(viewBox = Rect(0f, 0f, 10f, 10f)) {
                rect(x = 0f, y = 0f, width = 50f, height = 50f, style = Style(fill = solid))
            }
        val leaf =
            doc.root.children
                .single()
                .nodeId
        assertEquals(leaf, hitAt(doc, 30f, 30f))
    }

    private fun hitAt(
        doc: SvgDocument,
        x: Float,
        y: Float,
    ): NodeId? = VektorPipeline.renderTree(doc).hitTest(Point(x, y))
}
