package com.parsleyj.vektor.scene.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.TextAnchor
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [List.walk], [List.anyNode] and [List.forEachNode] are the reusable
 * traversal seam over the projected [Renderable] tree, next to [withCtm].
 * These tests pin the seam's contract: depth-first document-order
 * visitation with absolute-CTM composition across nested containers, no
 * descent into mask content (only [List.forEachNode] can opt in), and short-circuiting
 * [List.anyNode] — across the five [Renderable] variants (PathLike,
 * Container, ImageLike, TextLike, SlotMarker).
 */
class RenderableWalkTest {
    private val emptyPath = PathData(commands = persistentListOf())
    private val anyFill: ResolvedPaint = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f))

    @Test
    fun `walk visits depth-first in document order with parent before its own children`() {
        val pathLeaf = leafPath()
        val imageLeaf = leafImage()
        val textLeaf = leafText()
        val slotLeaf = leafSlot()
        val nested = container(children = persistentListOf(textLeaf, slotLeaf))
        val root: List<Renderable> = listOf(pathLeaf, imageLeaf, nested)

        val visited = mutableListOf<Renderable>()
        root.walk(parentCtm = Affine.identity()) { node, _ -> visited += node }

        assertEquals(
            expected = listOf(pathLeaf, imageLeaf, nested, textLeaf, slotLeaf),
            actual = visited,
            message = "walk must visit depth-first, in document order, with a Container visited before its own children",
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
        root.walk(parentCtm = Affine.identity()) { node, _ -> visited += node }

        assertEquals(
            expected = setOf("PathLike", "Container", "ImageLike", "TextLike", "SlotMarker"),
            actual = visited.map(transform = ::variantName).toSet(),
            message = "the visitor must be invoked for each of the five Renderable variants",
        )
    }

    @Test
    fun `walk composes absolute ctm across nested containers starting from the given parentCtm`() {
        val leaf = leafPath(ctm = Affine.translate(tx = 1f, ty = 1f))
        val inner = container(ctm = Affine.translate(tx = 2f, ty = 3f), children = persistentListOf(leaf))
        val outer = container(ctm = Affine.translate(tx = 100f, ty = 0f), children = persistentListOf(inner))
        val root: List<Renderable> = listOf(element = outer)
        val callerParentCtm = Affine.translate(tx = 5f, ty = 7f)

        val absByNode = mutableMapOf<NodeId, Affine>()
        root.walk(parentCtm = callerParentCtm) { node, abs -> absByNode[node.nodeId] = abs }

        val expectedOuterAbs = callerParentCtm * outer.ctm
        val expectedInnerAbs = expectedOuterAbs * inner.ctm
        val expectedLeafAbs = expectedInnerAbs * leaf.ctm

        assertEquals(
            expected = expectedOuterAbs,
            actual = absByNode[outer.nodeId],
            message = "a root's abs must be parentCtm * its own ctm",
        )
        assertEquals(
            expected = expectedInnerAbs,
            actual = absByNode[inner.nodeId],
            message = "a nested container's abs must compose through its ancestor's abs",
        )
        assertEquals(
            expected = expectedLeafAbs,
            actual = absByNode[leaf.nodeId],
            message = "abs = parent0 * ... * node.ctm all the way down",
        )
    }

    @Test
    fun `walk does not descend into mask content`() {
        val maskChild = leafSlot()
        val mask =
            MaskSpec(
                content = persistentListOf(maskChild),
                region = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                maskType = MaskType.LUMINANCE,
            )
        val ordinaryChild = leafPath()
        val masked = container(children = persistentListOf(ordinaryChild), mask = mask)
        val root: List<Renderable> = listOf(element = masked)

        val visited = mutableListOf<Renderable>()
        root.walk(parentCtm = Affine.identity()) { node, _ -> visited += node }

        assertTrue(
            actual = ordinaryChild in visited,
            message = "walk must still visit the container's ordinary children",
        )
        assertFalse(actual = maskChild in visited, message = "walk must never descend into Container.mask.content")
    }

    @Test
    fun `anyNode returns true on the first matching node`() {
        val n0 = leafPath()
        val n1 = leafPath()
        val n2 = leafPath()
        val root: List<Renderable> = listOf(n0, n1, n2)

        val found = root.anyNode { node -> node === n1 }

        assertTrue(actual = found, message = "anyNode must return true when some node matches the predicate")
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

        assertEquals(
            expected = listOf<Renderable>(n0, n1),
            actual = tested,
            message = "anyNode must short-circuit: n2 (after the match) must never be tested",
        )
    }

    @Test
    fun `anyNode finds a match nested inside a container`() {
        val target = leafPath()
        val nested = container(children = persistentListOf(leafImage(), target))
        val root: List<Renderable> = listOf(leafText(), nested)

        assertTrue(
            actual =
                root.anyNode {
                    it.nodeId == target.nodeId
                },
            message = "anyNode must descend into Container.children to find a nested match",
        )
    }

    // ---- T1: depth-first, document order, parent before children, all five variants ----

    @Test
    fun `anyNode tests every node in an all-leaf tree and returns false when none match`() {
        val root: List<Renderable> = listOf(leafPath(), leafImage(), leafText(), leafSlot())
        val tested = mutableListOf<Renderable>()

        val found =
            root.anyNode { node ->
                tested += node
                node is Container
            }

        assertEquals(
            expected = root,
            actual = tested,
            message = "anyNode must test every node of an all-leaf tree before concluding there is no match",
        )
        assertFalse(actual = found, message = "anyNode must return false when no node satisfies the predicate")
    }

    @Test
    fun `anyNode does not descend into mask content`() {
        val hidden = leafPath()
        val mask =
            MaskSpec(
                content = persistentListOf(hidden),
                region = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                maskType = MaskType.LUMINANCE,
            )
        val visibleChild = leafImage()
        val masked = container(children = persistentListOf(visibleChild), mask = mask)
        val root: List<Renderable> = listOf(element = masked)
        val tested = mutableListOf<Renderable>()

        val found =
            root.anyNode { node ->
                tested += node
                node.nodeId == hidden.nodeId
            }

        assertTrue(
            actual =
                visibleChild.nodeId in
                    tested.map {
                        it.nodeId
                    },
            message = "anyNode must still test the container's ordinary children",
        )
        assertFalse(
            actual = found,
            message = "anyNode must never search inside Container.mask.content, so it cannot match the hidden node",
        )
    }

    // ---- T2: absolute ctm composition across nested containers, roots seed from parentCtm ----

    @Test
    fun `forEachNode does not visit mask content by default but always visits ordinary children`() {
        val maskChild = leafSlot()
        val mask =
            MaskSpec(
                content = persistentListOf(maskChild),
                region = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                maskType = MaskType.LUMINANCE,
            )
        val ordinaryChild = leafPath()
        val masked = container(children = persistentListOf(ordinaryChild), mask = mask)
        val root: List<Renderable> = listOf(element = masked)

        val visited = mutableListOf<Renderable>()
        root.forEachNode { visited += it }

        assertFalse(
            actual = maskChild in visited,
            message = "forEachNode(descendMaskContent = false) must not visit mask content",
        )
        assertTrue(
            actual = ordinaryChild in visited,
            message = "forEachNode must always visit ordinary Container.children",
        )
    }

    // ---- T3: walk never descends into mask content ----

    @Test
    fun `forEachNode visits mask content when descendMaskContent is true`() {
        val maskChild = leafSlot()
        val mask =
            MaskSpec(
                content = persistentListOf(maskChild),
                region = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                maskType = MaskType.LUMINANCE,
            )
        val ordinaryChild = leafPath()
        val masked = container(children = persistentListOf(ordinaryChild), mask = mask)
        val root: List<Renderable> = listOf(element = masked)

        val visited = mutableListOf<Renderable>()
        root.forEachNode(descendMaskContent = true) { visited += it }

        assertTrue(
            actual = maskChild in visited,
            message = "forEachNode(descendMaskContent = true) must visit mask content",
        )
        assertTrue(
            actual = ordinaryChild in visited,
            message = "children must always be visited regardless of descendMaskContent",
        )
    }

    // ---- T4: anyNode short-circuits on first match ----

    private fun leafPath(ctm: Affine = Affine.identity()): PathLike =
        PathLike(
            nodeId = NodeId.mint(),
            ctm = ctm,
            path = emptyPath,
            fill = anyFill,
            fillRule = FillRule.NonZero,
            stroke = null,
            bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
        )

    private fun leafImage(ctm: Affine = Affine.identity()): ImageLike =
        ImageLike(
            nodeId = NodeId.mint(),
            ctm = ctm,
            source = ImageRef.Unresolved(href = "about:blank"),
            dst = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
        )

    // ---- T5: anyNode finds nested matches; false with no match ----

    private fun textStyle(): ResolvedTextStyle =
        ResolvedTextStyle(
            fontFamily = null,
            fontSize = 12f,
            fontWeight = 400,
            fontStyle = FontStyle.NORMAL,
            textAnchor = TextAnchor.START,
            fill = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
        )

    private fun leafText(ctm: Affine = Affine.identity()): TextLike =
        TextLike(
            nodeId = NodeId.mint(),
            ctm = ctm,
            anchor = Point(x = 0f, y = 0f),
            runs = persistentListOf(ResolvedTextRun(content = "x", style = textStyle())),
            textAnchor = TextAnchor.START,
            localBounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
        )

    // ---- T6: anyNode never descends into mask content ----

    private fun leafSlot(ctm: Affine = Affine.identity()): SlotMarker =
        SlotMarker(
            nodeId = NodeId.mint(),
            ctm = ctm,
            bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
            node = Build.circle(cx = 0f, cy = 0f, r = 1f),
            underlyingKind = SlotUnderlyingKind.Geometry,
        )

    // ---- T7: forEachNode descends mask content only when opted in ----

    private fun container(
        children: ImmutableList<Renderable>,
        ctm: Affine = Affine.identity(),
        mask: MaskSpec? = null,
    ): Container =
        Container(
            nodeId = NodeId.mint(),
            ctm = ctm,
            children = children,
            bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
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
}
