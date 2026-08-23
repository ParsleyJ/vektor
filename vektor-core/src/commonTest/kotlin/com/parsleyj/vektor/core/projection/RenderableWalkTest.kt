package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.TextAnchor
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * RED — issue #arch-review-3: [List.walk], [List.anyNode] and
 * [List.forEachNode] are the new reusable traversal seam over the
 * projected [Renderable] tree, next to [withCtm]. The scaffold's
 * exhaustive `when` skeletons visit NOTHING (`walk`/`forEachNode`) and
 * always return `false` (`anyNode`); every test below fails against
 * that scaffold today and must pass once the seam threads visitation
 * and CTM composition through the five [Renderable] variants
 * (PathLike, Container, ImageLike, TextLike, SlotMarker).
 */
class RenderableWalkTest {
    private val emptyPath = PathData(persistentListOf())
    private val anyFill: ResolvedPaint = ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f))

    private fun leafPath(ctm: Affine = Affine.identity()): PathLike =
        PathLike(
            nodeId = NodeId.mint(),
            ctm = ctm,
            path = emptyPath,
            fill = anyFill,
            fillRule = FillRule.NonZero,
            stroke = null,
            bounds = Rect(0f, 0f, 10f, 10f),
        )

    private fun leafImage(ctm: Affine = Affine.identity()): ImageLike =
        ImageLike(
            nodeId = NodeId.mint(),
            ctm = ctm,
            source = ImageRef.Unresolved("about:blank"),
            dst = Rect(0f, 0f, 10f, 10f),
        )

    private fun textStyle(): ResolvedTextStyle =
        ResolvedTextStyle(
            fontFamily = null,
            fontSize = 12f,
            fontWeight = 400,
            fontStyle = FontStyle.NORMAL,
            textAnchor = TextAnchor.START,
            fill = Color.Resolved(0f, 0f, 0f, 1f),
        )

    private fun leafText(ctm: Affine = Affine.identity()): TextLike =
        TextLike(
            nodeId = NodeId.mint(),
            ctm = ctm,
            anchor = Point(0f, 0f),
            runs = persistentListOf(ResolvedTextRun(content = "x", style = textStyle())),
            textAnchor = TextAnchor.START,
            localBounds = Rect(0f, 0f, 10f, 10f),
        )

    private fun leafSlot(ctm: Affine = Affine.identity()): SlotMarker =
        SlotMarker(
            nodeId = NodeId.mint(),
            ctm = ctm,
            bounds = Rect(0f, 0f, 10f, 10f),
            node = SvgCircle(nodeId = NodeId.mint(), cx = 0f, cy = 0f, r = 1f),
            underlyingKind = SlotUnderlyingKind.Geometry,
        )

    private fun container(
        children: ImmutableList<Renderable>,
        ctm: Affine = Affine.identity(),
        mask: MaskSpec? = null,
    ): Container =
        Container(
            nodeId = NodeId.mint(),
            ctm = ctm,
            children = children,
            bounds = Rect(0f, 0f, 10f, 10f),
            mask = mask,
        )

    private fun variantName(node: Renderable): String =
        when (node) {
            is PathLike -> "PathLike"
            is Container -> "Container"
            is ImageLike -> "ImageLike"
            is TextLike -> "TextLike"
            is SlotMarker -> "SlotMarker"
        }

    // ---- T1: depth-first, document order, parent before children, all five variants ----

    @Test
    fun `walk visits depth-first in document order with parent before its own children`() {
        val pathLeaf = leafPath()
        val imageLeaf = leafImage()
        val textLeaf = leafText()
        val slotLeaf = leafSlot()
        val nested = container(children = persistentListOf(textLeaf, slotLeaf))
        val root: List<Renderable> = listOf(pathLeaf, imageLeaf, nested)

        val visited = mutableListOf<Renderable>()
        root.walk(Affine.identity()) { node, _ -> visited += node }

        assertEquals(
            listOf(pathLeaf, imageLeaf, nested, textLeaf, slotLeaf),
            visited,
            "walk must visit depth-first, in document order, with a Container visited before its own children",
        )
    }

    @Test
    fun `walk invokes the visitor once for each of the five Renderable variants`() {
        val pathLeaf = leafPath()
        val imageLeaf = leafImage()
        val textLeaf = leafText()
        val slotLeaf = leafSlot()
        val nested = container(children = persistentListOf(textLeaf, slotLeaf))
        val root: List<Renderable> = listOf(pathLeaf, imageLeaf, nested)

        val visited = mutableListOf<Renderable>()
        root.walk(Affine.identity()) { node, _ -> visited += node }

        assertEquals(
            setOf("PathLike", "Container", "ImageLike", "TextLike", "SlotMarker"),
            visited.map(::variantName).toSet(),
            "the visitor must be invoked for each of the five Renderable variants",
        )
    }

    // ---- T2: absolute ctm composition across nested containers, roots seed from parentCtm ----

    @Test
    fun `walk composes absolute ctm across nested containers, seeding roots from the given parentCtm`() {
        val leaf = leafPath(ctm = Affine.translate(1f, 1f))
        val inner = container(ctm = Affine.translate(2f, 3f), children = persistentListOf(leaf))
        val outer = container(ctm = Affine.translate(100f, 0f), children = persistentListOf(inner))
        val root: List<Renderable> = listOf(outer)
        val callerParentCtm = Affine.translate(5f, 7f)

        val absByNode = mutableMapOf<NodeId, Affine>()
        root.walk(callerParentCtm) { node, abs -> absByNode[node.nodeId] = abs }

        val expectedOuterAbs = callerParentCtm * outer.ctm
        val expectedInnerAbs = expectedOuterAbs * inner.ctm
        val expectedLeafAbs = expectedInnerAbs * leaf.ctm

        assertEquals(expectedOuterAbs, absByNode[outer.nodeId], "a root's abs must be parentCtm * its own ctm")
        assertEquals(expectedInnerAbs, absByNode[inner.nodeId], "a nested container's abs must compose through its ancestor's abs")
        assertEquals(expectedLeafAbs, absByNode[leaf.nodeId], "abs = parent0 * ... * node.ctm all the way down")
    }

    // ---- T3: walk never descends into mask content ----

    @Test
    fun `walk does not descend into mask content`() {
        val maskChild = leafSlot()
        val mask = MaskSpec(content = persistentListOf(maskChild), region = Rect(0f, 0f, 10f, 10f), maskType = MaskType.LUMINANCE)
        val ordinaryChild = leafPath()
        val masked = container(children = persistentListOf(ordinaryChild), mask = mask)
        val root: List<Renderable> = listOf(masked)

        val visited = mutableListOf<Renderable>()
        root.walk(Affine.identity()) { node, _ -> visited += node }

        assertTrue(ordinaryChild in visited, "walk must still visit the container's ordinary children")
        assertFalse(maskChild in visited, "walk must never descend into Container.mask.content")
    }

    // ---- T4: anyNode short-circuits on first match ----

    @Test
    fun `anyNode returns true on the first matching node`() {
        val n0 = leafPath()
        val n1 = leafPath()
        val n2 = leafPath()
        val root: List<Renderable> = listOf(n0, n1, n2)

        val found = root.anyNode { node -> node === n1 }

        assertTrue(found, "anyNode must return true when some node matches the predicate")
    }

    @Test
    fun `anyNode never tests a node after the first match`() {
        val n0 = leafPath()
        val n1 = leafPath()
        val n2 = leafPath()
        val root: List<Renderable> = listOf(n0, n1, n2)
        val tested = mutableListOf<Renderable>()

        root.anyNode { node ->
            tested += node
            node === n1
        }

        assertEquals(listOf<Renderable>(n0, n1), tested, "anyNode must short-circuit: n2 (after the match) must never be tested")
    }

    // ---- T5: anyNode finds nested matches; false with no match ----

    @Test
    fun `anyNode finds a match nested inside a container`() {
        val target = leafPath()
        val nested = container(children = persistentListOf(leafImage(), target))
        val root: List<Renderable> = listOf(leafText(), nested)

        assertTrue(root.anyNode { it.nodeId == target.nodeId }, "anyNode must descend into Container.children to find a nested match")
    }

    @Test
    fun `anyNode returns false when no node in an all-leaf tree matches, having tested every node`() {
        val root: List<Renderable> = listOf(leafPath(), leafImage(), leafText(), leafSlot())
        val tested = mutableListOf<Renderable>()

        val found =
            root.anyNode { node ->
                tested += node
                node is Container
            }

        assertEquals(root, tested, "anyNode must test every node of an all-leaf tree before concluding there is no match")
        assertFalse(found, "anyNode must return false when no node satisfies the predicate")
    }

    // ---- T6: anyNode never descends into mask content ----

    @Test
    fun `anyNode does not descend into mask content`() {
        val hidden = leafPath()
        val mask = MaskSpec(content = persistentListOf(hidden), region = Rect(0f, 0f, 10f, 10f), maskType = MaskType.LUMINANCE)
        val visibleChild = leafImage()
        val masked = container(children = persistentListOf(visibleChild), mask = mask)
        val root: List<Renderable> = listOf(masked)
        val tested = mutableListOf<Renderable>()

        val found =
            root.anyNode { node ->
                tested += node
                node.nodeId == hidden.nodeId
            }

        assertTrue(visibleChild.nodeId in tested.map { it.nodeId }, "anyNode must still test the container's ordinary children")
        assertFalse(found, "anyNode must never search inside Container.mask.content, so it cannot match the hidden node")
    }

    // ---- T7: forEachNode descends mask content only when opted in ----

    @Test
    fun `forEachNode does not visit mask content by default but always visits ordinary children`() {
        val maskChild = leafSlot()
        val mask = MaskSpec(content = persistentListOf(maskChild), region = Rect(0f, 0f, 10f, 10f), maskType = MaskType.LUMINANCE)
        val ordinaryChild = leafPath()
        val masked = container(children = persistentListOf(ordinaryChild), mask = mask)
        val root: List<Renderable> = listOf(masked)

        val visited = mutableListOf<Renderable>()
        root.forEachNode { visited += it }

        assertFalse(maskChild in visited, "forEachNode(descendMaskContent = false) must not visit mask content")
        assertTrue(ordinaryChild in visited, "forEachNode must always visit ordinary Container.children")
    }

    @Test
    fun `forEachNode visits mask content when descendMaskContent is true`() {
        val maskChild = leafSlot()
        val mask = MaskSpec(content = persistentListOf(maskChild), region = Rect(0f, 0f, 10f, 10f), maskType = MaskType.LUMINANCE)
        val ordinaryChild = leafPath()
        val masked = container(children = persistentListOf(ordinaryChild), mask = mask)
        val root: List<Renderable> = listOf(masked)

        val visited = mutableListOf<Renderable>()
        root.forEachNode(descendMaskContent = true) { visited += it }

        assertTrue(maskChild in visited, "forEachNode(descendMaskContent = true) must visit mask content")
        assertTrue(ordinaryChild in visited, "children must always be visited regardless of descendMaskContent")
    }
}
