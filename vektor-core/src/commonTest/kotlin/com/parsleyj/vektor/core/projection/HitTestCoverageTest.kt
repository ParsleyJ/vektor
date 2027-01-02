package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.projection.internal.domain.clipChildContains
import com.parsleyj.vektor.core.projection.internal.domain.clipContains
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.ClipChild
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.SlotUnderlyingKind
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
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
    private val solid = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))

    // A 10x10 square at the origin of its own space.
    private val square =
        PathData(
            commands =
                persistentListOf(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = 10f, y = 0f),
                    PathCommand.LineTo(x = 10f, y = 10f),
                    PathCommand.LineTo(x = 0f, y = 10f),
                    PathCommand.Close,
                ),
        )

    // A 30x10 strip, wide enough to be narrowed by the square clip.
    private val strip =
        PathData(
            commands =
                persistentListOf(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = 30f, y = 0f),
                    PathCommand.LineTo(x = 30f, y = 10f),
                    PathCommand.LineTo(x = 0f, y = 10f),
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
                    style = Style(fill = solid, clipPath = ClipPathValue.Ref(id = "c")),
                )
            }
        val leaf =
            doc.root.children
                .last()
                .nodeId
        assertEquals(expected = leaf, actual = hitAt(doc = doc, x = 5f, y = 5f))
        assertEquals(expected = leaf, actual = hitAt(doc = doc, x = 25f, y = 5f))
        assertNull(actual = hitAt(doc = doc, x = 15f, y = 5f))
    }

    @Test
    fun `a clip child's own ctm maps the point into the child's space`() {
        val child = ClipChild(path = square, ctm = Affine.translate(tx = 50f, ty = 0f), fillRule = FillRule.NonZero)
        assertTrue(actual = clipChildContains(child = child, point = Point(x = 55f, y = 5f)))
        assertFalse(actual = clipChildContains(child = child, point = Point(x = 5f, y = 5f)))
    }

    @Test
    fun `a clip-level intersect narrows the union of its children`() {
        val outer =
            ClipDefinition(
                children =
                    persistentListOf(
                        ClipChild(path = square, ctm = Affine.identity(), fillRule = FillRule.NonZero),
                    ),
            )
        val clip =
            ClipDefinition(
                children =
                    persistentListOf(
                        ClipChild(path = strip, ctm = Affine.identity(), fillRule = FillRule.NonZero),
                    ),
                intersect = outer,
            )
        assertTrue(actual = clipContains(clip = clip, point = Point(x = 5f, y = 5f)))
        assertFalse(actual = clipContains(clip = clip, point = Point(x = 20f, y = 5f)))
    }

    @Test
    fun `a child-level intersect narrows that child and leaves its sibling unclipped`() {
        val inner =
            ClipDefinition(
                children =
                    persistentListOf(
                        ClipChild(path = square, ctm = Affine.identity(), fillRule = FillRule.NonZero),
                    ),
            )
        val narrowed = ClipChild(path = strip, ctm = Affine.identity(), fillRule = FillRule.NonZero, intersect = inner)
        val sibling =
            ClipChild(
                path = square,
                ctm = Affine(a = 1f, b = 0f, c = 0f, d = 1f, e = 20f, f = 0f),
                fillRule = FillRule.NonZero,
            )
        val clip = ClipDefinition(children = persistentListOf(narrowed, sibling))
        assertTrue(actual = clipChildContains(child = narrowed, point = Point(x = 5f, y = 5f)))
        assertFalse(actual = clipChildContains(child = narrowed, point = Point(x = 20f, y = 5f)))
        assertTrue(
            actual = clipContains(clip = clip, point = Point(x = 20f, y = 5f)),
            message = "the sibling must not be narrowed by the other child's intersect",
        )
    }

    @Test
    fun `a clip with no children admits nothing`() {
        assertFalse(
            actual = clipContains(clip = ClipDefinition(children = persistentListOf()), point = Point(x = 5f, y = 5f)),
        )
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
        assertEquals(expected = use, actual = hitAt(doc = doc, x = 55f, y = 5f))
    }

    @Test
    fun `an image is hit inside its destination rectangle`() {
        var imageId: NodeId? = null
        val doc =
            svgDoc(viewBox = null) {
                imageId =
                    image(href = ImageRef.Unresolved(href = "data:x"), x = 8f, y = 8f, width = 64f, height = 64f).nodeId
            }
        assertEquals(expected = checkNotNull(value = imageId), actual = hitAt(doc = doc, x = 10f, y = 10f))
        assertNull(actual = hitAt(doc = doc, x = 2f, y = 2f))
    }

    @Test
    fun `a text element is hit inside the glyph-less box of its letters`() {
        val doc = svgDocOf(Build.text(x = 0f, y = 0f, runs = persistentListOf(SvgTextRun.Text(content = "link"))))
        val text =
            asTextLike(
                node =
                    asContainer(
                        node = ProjectAssembly.pipeline().renderTree(document = doc).single(),
                    ).children.single(),
            )
        assertEquals(expected = text.nodeId, actual = hitAt(doc = doc, x = 20f, y = -5f))
        assertNull(actual = hitAt(doc = doc, x = -20f, y = -5f))
    }

    @Test
    fun `a slot marker is hit inside its bounds`() {
        val slot =
            SlotMarker(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                node = Build.rect(x = 0f, y = 0f, width = 10f, height = 10f),
                underlyingKind = SlotUnderlyingKind.Geometry,
            )
        assertEquals(
            expected = slot.nodeId,
            actual = listOf<Renderable>(element = slot).hitTest(point = Point(x = 5f, y = 5f)),
        )
        assertNull(actual = listOf<Renderable>(element = slot).hitTest(point = Point(x = 20f, y = 20f)))
    }

    @Test
    fun `a singular transform hides its whole subtree`() {
        val doc =
            svgDoc(viewBox = null) {
                g(transform = Affine(a = 0f, b = 0f, c = 0f, d = 0f, e = 0f, f = 0f)) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid))
                }
            }
        assertNull(actual = hitAt(doc = doc, x = 5f, y = 5f))
    }

    @Test
    fun `a container with a singular ctm hides a child that is hittable on its own`() {
        val doc =
            svgDoc(viewBox = null) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid))
            }
        val root = asContainer(node = ProjectAssembly.pipeline().renderTree(document = doc).single())
        val leaf = root.children.single()
        assertEquals(expected = leaf.nodeId, actual = listOf(element = leaf).hitTest(point = Point(x = 5f, y = 5f)))
        val singular =
            Container(
                nodeId = root.nodeId,
                ctm = Affine(a = 0f, b = 0f, c = 0f, d = 0f, e = 0f, f = 0f),
                children = root.children,
                bounds = root.bounds,
            )
        assertNull(actual = listOf<Renderable>(element = singular).hitTest(point = Point(x = 5f, y = 5f)))
    }

    @Test
    fun `a root viewport does not gate hits because the painter never clips to it`() {
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f)) {
                rect(x = 0f, y = 0f, width = 50f, height = 50f, style = Style(fill = solid))
            }
        val leaf =
            doc.root.children
                .single()
                .nodeId
        assertEquals(expected = leaf, actual = hitAt(doc = doc, x = 30f, y = 30f))
    }

    private fun hitAt(
        doc: SvgDocument,
        x: Float,
        y: Float,
    ): NodeId? = ProjectAssembly.pipeline().renderTree(document = doc).hitTest(point = Point(x = x, y = y))
}
