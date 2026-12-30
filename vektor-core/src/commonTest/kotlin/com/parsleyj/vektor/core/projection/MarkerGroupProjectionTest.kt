package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.MarkerUnits
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.OriginComponent
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TransformOrigin
import com.parsleyj.vektor.core.style.Visibility
import com.parsleyj.vektor.testsupport.IssueRecorder
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.node
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * How a shape and its markers project together: one group under the shape's own
 * node id, whose box covers the markers, whose parts follow `paint-order`, and
 * whose markers stay out of the element's bounding box.
 *
 * The fixture is the square (100, 20)-(120, 40), drawn from (100, 20), with a
 * marker at its last vertex (100, 40) that covers (100, 35)-(160, 45).
 */
class MarkerGroupProjectionTest {
    @Test
    fun `explicit none suppresses inherited markers for every placement`() {
        val inherited = Style(markerStart = "k", markerMid = "k", markerEnd = "k")
        val overrides =
            listOf(
                Style(markerStart = ""),
                Style(markerMid = ""),
                Style(markerEnd = ""),
                Style(markerStart = "", markerMid = "", markerEnd = ""),
            )
        val counts = listOf(3, 2, 3, 0)
        for (case in overrides.zip(counts)) {
            val style = case.first
            val count = case.second
            val doc = markedDoc(style = style, groupStyle = inherited)
            assertEquals(count, markerLeaves(doc).size, "$style")
            val issues = IssueRecorder()
            VektorPipeline.renderTree(doc, onIssue = issues::report)
            issues.assertNone()
        }
        assertEquals(0, markerLeaves(markedDoc(style = Style(markerEnd = ""))).size)
        val issues = IssueRecorder()
        VektorPipeline.renderTree(markedDoc(style = Style(markerEnd = "")), onIssue = issues::report)
        issues.assertNone()
    }

    @Test
    fun `descendants inherit none and can set a marker again`() {
        val leaf = Build.path(openSquare, id = EDITED_ID)
        for (case in listOf(Style() to 0, Style(markerEnd = "k") to 1)) {
            val style = case.first
            val count = case.second
            val doc =
                svgDocOf(
                    marker(),
                    Build.g(
                        persistentListOf(
                            Build.g(persistentListOf(leaf.copy(style = style)), style = Style(markerEnd = "")),
                        ),
                        style = Style(markerEnd = "k"),
                    ),
                )
            assertEquals(count, markerLeaves(doc).size)
            val issues = IssueRecorder()
            VektorPipeline.renderTree(doc, onIssue = issues::report)
            issues.assertNone()
        }
    }

    // ---- the box of the group --------------------------------------------------

    @Test
    fun `the box covers the shape and its markers where they are drawn`() {
        val doc = markedDoc()

        val box = groupContainer(render(doc)).bounds

        assertEquals(Rect(98f, 18f, 62f, 27f), box, "stroke-outset square joined with the marker at its last vertex")
    }

    @Test
    fun `the markers follow the transform of their shape`() {
        val doc = markedDoc(transform = Affine.scale(2f, 2f))

        val box = groupContainer(render(doc)).bounds

        assertEquals(Rect(196f, 36f, 124f, 54f), box, "shape and marker both scaled by 2")
    }

    @Test
    fun `a shape out of view whose marker is in view is not culled`() {
        val farMarker = marker(width = 500f)
        val doc = markedDoc(marker = farMarker, viewBox = Rect(0f, 0f, 1000f, 1000f))

        val tree = VektorPipeline.renderTree(doc, viewport = Rect(500f, 30f, 20f, 20f))

        assertTrue(paintedSlots(tree, doc.id(EDITED_ID)).contains(PaintOrderSlot.MARKERS), "the marker spans x = 100..600")
    }

    @Test
    fun `marked shapes out of view are culled with their markers`() {
        val viewport = Rect(0f, 0f, 300f, 100f)

        val inView = nodesWhere(VektorPipeline.renderTree(rowOfMarkedShapes(3), viewport)) { true }
        val farBeyond = nodesWhere(VektorPipeline.renderTree(rowOfMarkedShapes(40), viewport)) { true }

        assertEquals(inView.size, farBeyond.size)
    }

    @Test
    fun `a marker that reaches into the view keeps its shape and so does one with text`() {
        val words = Build.text(x = 0f, y = 0f, runs = persistentListOf(SvgTextRun.Text("AB")))
        val longMarker = marker(width = 900f)
        val textMarker = marker().copy(children = persistentListOf(words))
        val rightOfShape = Rect(900f, 0f, 50f, 50f)

        assertEquals(emptyList(), VektorPipeline.renderTree(markedDoc(), viewport = rightOfShape))
        for (marker in listOf(longMarker, textMarker)) {
            val doc = markedDoc(marker = marker)

            assertEquals(render(doc).withoutIds(), VektorPipeline.renderTree(doc, viewport = rightOfShape).withoutIds())
        }
    }

    @Test
    fun `culling follows the transform-origin of a shape and of a group around it`() {
        val centreOfSquare = TransformOrigin(OriginComponent.Percent(0.55f), OriginComponent.Percent(0.3f))
        val enlarged = Affine.scale(20f, 20f)
        for (style in listOf(markedStyle, markedStyle.copy(markerEnd = null))) {
            val square = Build.path(openSquare, style = style)
            val ownOrigin = square.copy(style = style.copy(transformOrigin = centreOfSquare), transform = enlarged)
            val groupOrigin = Build.g(persistentListOf(square), style = Style(transformOrigin = centreOfSquare), transform = enlarged)
            for (child in listOf(ownOrigin, groupOrigin)) {
                val viewBox = Rect(0f, 0f, 200f, 100f)
                val doc = svgDocOf(marker(), child, viewBox = viewBox)

                val leaves = nodesWhere(VektorPipeline.renderTree(doc, viewport = viewBox)) { node -> node !is Container }
                assertEquals(1, leaves.size, "the square covers the view, its marker is outside")
            }
        }
    }

    // ---- hidden shapes ---------------------------------------------------------

    @Test
    fun `a hidden shape draws no markers`() {
        val hidden = Style(visibility = Visibility.Hidden)

        val own = markedDoc(style = markedStyle.copy(visibility = Visibility.Hidden))
        val inherited = markedDoc(groupStyle = hidden)
        val shownAgain = markedDoc(style = markedStyle.copy(visibility = Visibility.Visible), groupStyle = hidden)

        assertEquals(emptyList(), markerLeaves(own), "own")
        assertEquals(emptyList(), markerLeaves(inherited), "inherited")
        assertEquals(1, markerLeaves(shownAgain).size, "visible inside a hidden group")
    }

    // ---- nested markers --------------------------------------------------------

    @Test
    fun `a marker on the content of a marker is drawn and covered by the box`() {
        val stem = Build.path(openSquare, style = Style(fill = Paint.None, markerEnd = "inner"))
        val outer = marker().copy(children = persistentListOf(stem))
        val doc = markedDoc(marker = outer, extra = marker(width = 500f).copy(id = "inner"))

        val tree = render(doc)

        assertEquals(2, markerLeaves(doc).size, "the stem and the marker at its end")
        assertEquals(Rect(98f, 18f, 602f, 62f), groupContainer(tree).bounds, "square, stem at (100, 35), inner marker at (200, 75)")
    }

    // ---- paint-order -----------------------------------------------------------

    @Test
    fun `all six paint orders paint fill and stroke and markers in that order`() {
        for (order in SIX_ORDERS) {
            val doc = markedDoc(style = markedStyle.copy(paintOrder = order.toPersistentList()))

            assertEquals(order, paintedSlots(render(doc), doc.id(EDITED_ID)), "paint-order $order")
        }
    }

    @Test
    fun `opacity applies once to fill and stroke and markers together`() {
        for (order in SIX_ORDERS) {
            val doc = markedDoc(style = markedStyle.copy(opacity = 0.5f, paintOrder = order.toPersistentList()))

            val faded = nodesWhere(render(doc)) { node -> opacityOf(node) < 1f }

            val group = faded.single()
            assertEquals(order, paintedSlots(listOf(group), doc.id(EDITED_ID)), "the faded group holds every part")
        }
    }

    @Test
    fun `opacity of a shape without a stroke covers its markers too`() {
        val doc = markedDoc(style = markedStyle.copy(opacity = 0.5f, stroke = Paint.None))

        val group = nodesWhere(render(doc)) { node -> opacityOf(node) < 1f }.single()

        assertEquals(listOf(PaintOrderSlot.FILL, PaintOrderSlot.MARKERS), paintedSlots(listOf(group), doc.id(EDITED_ID)))
        val fill = nodesWhere(listOf(group)) { node -> node is PathLike && node.nodeId == doc.id(EDITED_ID) }.single()
        assertEquals(1f, assertNotNull(solidAlphaOf(fill)), "the fill alpha must not carry the opacity a second time")
    }

    @Test
    fun `a mask on the shape covers fill and stroke and markers in one group`() {
        for (order in SIX_ORDERS) {
            val doc = markedDoc(style = markedStyle.copy(mask = MaskValue.Ref("m"), paintOrder = order.toPersistentList()))

            val masked = nodesWhere(render(doc)) { node -> node is Container && node.mask != null }

            assertEquals(order, paintedSlots(masked, doc.id(EDITED_ID)), "one masked group with every part, for $order")
            assertEquals(1, masked.size)
        }
    }

    @Test
    fun `clip and filter on the shape cover its markers`() {
        val clipped = markedDoc(style = markedStyle.copy(clipPath = ClipPathValue.Ref("c")))
        val filtered = markedDoc(style = markedStyle.copy(filter = FilterValue.Inline(persistentListOf(NO_SHIFT))))

        val clipGroup = nodesWhere(render(clipped)) { node -> node.nodeId == clipped.id(EDITED_ID) && clipOf(node) != null }.single()
        val filterGroup = nodesWhere(render(filtered)) { node -> node is Container && node.effect != null }.single()

        assertEquals(PaintOrderSlot.entries.toList(), paintedSlots(listOf(clipGroup), clipped.id(EDITED_ID)))
        assertEquals(PaintOrderSlot.entries.toList(), paintedSlots(listOf(filterGroup), filtered.id(EDITED_ID)))
    }

    @Test
    fun `the blend mode of the shape is on the group and not on its parts`() {
        val doc = markedDoc(style = markedStyle.copy(mixBlendMode = BlendMode.Multiply))

        val blended = nodesWhere(render(doc)) { node -> blendModeOf(node) != BlendMode.Normal }

        val group = blended.single()
        assertEquals(BlendMode.Multiply, blendModeOf(group))
        assertEquals(PaintOrderSlot.entries.toList(), paintedSlots(listOf(group), doc.id(EDITED_ID)))
    }

    // ---- the element is one element --------------------------------------------

    @Test
    fun `a shape split around its markers is hit once`() {
        val doc =
            markedDoc(
                style =
                    markedStyle.copy(
                        paintOrder = persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.MARKERS, PaintOrderSlot.STROKE),
                    ),
            )

        val hits = render(doc).hitTestAll(Point(110f, 21f))

        assertEquals(listOf(doc.id(EDITED_ID)), hits, "the point lies on the fill and on the stroke")
    }

    @Test
    fun `a slot box leaves markers out`() {
        val doc = markedDoc()

        for (target in listOf(EDITED_ID, GROUP_ID)) {
            val slot = NodeId.mint()
            val spliced = render(doc).spliceSlots(listOf(slotAt(slot, SpliceAnchor.Replace(doc.id(target)))))

            assertEquals(SQUARE, spliced.elementBoxes[slot], "box of the slot on \"$target\"")
        }
    }

    @Test
    fun `a slot box leaves markers and stroke out of a marked line`() {
        val doc = svgDocOf(marker(), Build.line(100f, 20f, 120f, 20f, style = markedStyle, id = "line"))
        val slot = NodeId.mint()

        val spliced = render(doc).spliceSlots(listOf(slotAt(slot, SpliceAnchor.Replace(doc.id("line")))))

        assertEquals(Rect(100f, 20f, 20f, 0f), spliced.elementBoxes[slot])
    }

    @Test
    fun `replacing a marked shape takes its markers away`() {
        val doc = markedDoc()
        val slot = NodeId.mint()

        val spliced = render(doc).spliceSlots(listOf(slotAt(slot, SpliceAnchor.Replace(doc.id(EDITED_ID)))))

        val leaves = nodesWhere(spliced.tree) { node -> node !is Container }.map { leaf -> leaf.nodeId }
        assertEquals(listOf(slot), leaves)
    }

    @Test
    fun `a slot on top of a marked shape lands above all of its parts`() {
        val masked = Style(mask = MaskValue.Ref("m")).over(markedStyle)
        for (style in listOf(markedStyle, markedStyle.copy(markerEnd = null), masked)) {
            val doc = markedDoc(style = style, transform = Affine.translate(5f, 0f))
            val slot = NodeId.mint()

            val spliced = render(doc).spliceSlots(listOf(slotAt(slot, SpliceAnchor.TopOf(doc.id(EDITED_ID)))))

            val siblings = groupContainer(spliced.tree).children
            assertEquals(listOf(doc.id(EDITED_ID), slot), siblings.map { node -> node.nodeId }, "$style")
            assertEquals(groupContainer(render(doc)).children.withoutIds(), siblings.dropLast(1).withoutIds())
            assertEquals(Affine.identity(), spliced.frames[slot])
        }
    }

    @Test
    fun `slots below and above a shape enclose all of its parts`() {
        val doc =
            markedDoc(
                style =
                    markedStyle.copy(
                        paintOrder = persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.MARKERS, PaintOrderSlot.STROKE),
                    ),
            )
        val below = NodeId.mint()
        val above = NodeId.mint()

        val spliced =
            render(doc).spliceSlots(
                listOf(
                    slotAt(below, SpliceAnchor.Below(doc.id(EDITED_ID))),
                    slotAt(above, SpliceAnchor.Above(doc.id(EDITED_ID))),
                ),
            )

        val leaves = nodesWhere(spliced.tree) { node -> node !is Container }.map { leaf -> leaf.nodeId }
        assertEquals(below, leaves.first())
        assertEquals(above, leaves.last())
        assertEquals(1, leaves.count { id -> id == below })
    }

    @Test
    fun `bounding-box units leave markers out on the shape and on its group`() {
        val plain = markedStyle.copy(markerEnd = null)
        for (effect in listOf(
            Style(mask = MaskValue.Ref("box")),
            Style(filter = FilterValue.Ref("f")),
            Style(clipPath = ClipPathValue.Ref("half")),
        )) {
            assertEquals(
                regions(render(markedDoc(style = effect.over(plain)))),
                regions(render(markedDoc(style = effect.over(markedStyle)))),
                "on the shape: $effect",
            )
            assertEquals(
                regions(render(markedDoc(style = plain, groupStyle = effect))),
                regions(render(markedDoc(groupStyle = effect))),
                "on the group: $effect",
            )
        }
    }

    // ---- incremental projection ------------------------------------------------

    @Test
    fun `an edit projects through the cache like a fresh projection`() {
        val before = markedDoc()
        val split = persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS, PaintOrderSlot.FILL)
        val edits =
            listOf(
                before.restyle(EDITED_ID) { style -> style.copy(paintOrder = split) },
                before.restyle(EDITED_ID) { style -> style.copy(opacity = 0.5f) },
                before.restyle(EDITED_ID) { style -> style.copy(strokeWidth = 8f) },
                before.restyle(EDITED_ID) { style -> style.copy(markerEnd = null) },
                before.restyle("dot") { style -> style.copy(fill = Paint.Solid(TestColors.BLACK)) },
                before.restyle(GROUP_ID) { style -> style.copy(opacity = 0.5f) },
            )
        for (after in edits) {
            val projection = projectEdit(ProjectionEdit(before, after))

            assertEquals(projection.reference.withoutIds(), projection.after.withoutIds())
        }
    }
}

private val SQUARE = Rect(100f, 20f, 20f, 20f)

private val NO_SHIFT = FilterPrimitive.Offset(dx = 0f, dy = 0f)

private val SIX_ORDERS: List<List<PaintOrderSlot>> =
    PaintOrderSlot.entries.flatMap { first ->
        val rest = PaintOrderSlot.entries - first
        listOf(listOf(first) + rest, listOf(first) + rest.reversed())
    }

private val markedStyle =
    Style(
        fill = Paint.Solid(TestColors.GREEN),
        stroke = Paint.Solid(TestColors.BLUE),
        strokeWidth = 4f,
        markerEnd = "k",
    )

private fun marker(width: Float = 60f): SvgMarker =
    Build.marker(
        children = persistentListOf(Build.rect(0f, 0f, width, 10f, style = Style(fill = Paint.Solid(TestColors.RED)), id = "dot")),
        id = "k",
        refY = Length(5f, LengthUnit.USER),
        markerWidth = Length(width, LengthUnit.USER),
        markerHeight = Length(10f, LengthUnit.USER),
        markerUnits = MarkerUnits.USER_SPACE_ON_USE,
        style = Style(overflow = Overflow.VISIBLE),
    )

private fun markedDoc(
    style: Style = markedStyle,
    groupStyle: Style = Style(),
    transform: Affine = Affine.identity(),
    marker: SvgMarker = marker(),
    viewBox: Rect = Rect(0f, 0f, 200f, 100f),
    extra: SvgNode = Build.defs(persistentListOf()),
): SvgDocument =
    Build.document(
        Build.svg(
            viewBox = viewBox,
            children =
                persistentListOf(
                    marker,
                    extra,
                    Build.mask(persistentListOf(Build.rect(0f, 0f, 200f, 100f)), id = "m"),
                    Build.mask(persistentListOf(Build.rect(0f, 0f, 200f, 100f)), id = "box"),
                    Build.clipPath(persistentListOf(Build.rect(0f, 0f, 200f, 100f)), id = "c"),
                    Build.clipPath(
                        persistentListOf(Build.rect(0f, 0f, 0.5f, 1f)),
                        id = "half",
                        units = ClipPathUnits.OBJECT_BOUNDING_BOX,
                    ),
                    Build.filter(
                        id = "f",
                        primitives = persistentListOf(NO_SHIFT),
                        width = Length(1f, LengthUnit.USER),
                        height = Length(1f, LengthUnit.USER),
                    ),
                    Build.g(
                        persistentListOf(Build.path(openSquare, style = style, transform = transform, id = EDITED_ID)),
                        style = groupStyle,
                        id = GROUP_ID,
                    ),
                ),
        ),
    )

/** [count] marked shapes, each 100 units to the right of the one before. */
private fun rowOfMarkedShapes(count: Int): SvgDocument =
    svgDocOf(
        marker(),
        *Array(count) { index -> Build.path(openSquare, style = markedStyle, transform = Affine.translate(100f * index, 0f)) },
        viewBox = Rect(0f, 0f, 200f, 100f),
    )

/** [SQUARE] as four corners without a closing segment, so the last vertex is (100, 40). */
private val openSquare: PathData =
    PathData(
        persistentListOf(
            PathCommand.MoveTo(100f, 20f),
            PathCommand.LineTo(120f, 20f),
            PathCommand.LineTo(120f, 40f),
            PathCommand.LineTo(100f, 40f),
        ),
    )

private fun slotAt(
    markerId: NodeId,
    anchor: SpliceAnchor,
): SlotSplice = SlotSplice(markerId, anchor, order = 0, declarationIndex = 0, unclipped = false)

private fun SvgDocument.id(svgId: String): NodeId = node(svgId).nodeId

private fun Style.over(base: Style): Style = base.copy(mask = mask, filter = filter, clipPath = clipPath)

private fun render(doc: SvgDocument): List<Renderable> = VektorPipeline.renderTree(doc)

/** The projected `<g>` around the shape: the last child of the root. */
private fun groupContainer(tree: List<Renderable>): Container =
    nodesWhere(tree) { node -> node is Container }.map { node -> node as Container }[1]

/** What markers draw in [doc]: every leaf but the shape itself. */
private fun markerLeaves(doc: SvgDocument): List<Renderable> =
    nodesWhere(render(doc)) { node -> node !is Container && node.nodeId != doc.id(EDITED_ID) }

private fun nodesWhere(
    tree: List<Renderable>,
    predicate: (Renderable) -> Boolean,
): List<Renderable> {
    val found = mutableListOf<Renderable>()
    tree.walk(Affine.identity()) { node, _ ->
        if (predicate(node)) {
            found += node
        }
    }
    return found
}

/** What [tree] paints, bottom first: the parts of [shapeId], and MARKERS for each marker leaf. */
private fun paintedSlots(
    tree: List<Renderable>,
    shapeId: NodeId,
): List<PaintOrderSlot> {
    val slots = mutableListOf<PaintOrderSlot>()
    tree.walk(Affine.identity()) { node, _ ->
        when (node) {
            is PathLike -> {
                if (node.nodeId == shapeId) {
                    slots += node.paintOrder.filter { slot -> node.paints(slot) }
                } else {
                    slots += PaintOrderSlot.MARKERS
                }
            }

            is Container,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> {
                Unit
            }
        }
    }
    return slots
}

private fun PathLike.paints(slot: PaintOrderSlot): Boolean =
    when (slot) {
        PaintOrderSlot.FILL -> fill != ResolvedPaint.None
        PaintOrderSlot.STROKE -> stroke != null
        PaintOrderSlot.MARKERS -> false
    }

private fun opacityOf(node: Renderable): Float =
    when (node) {
        is Container -> node.opacity
        is PathLike -> node.opacity
        is ImageLike -> node.opacity
        is TextLike -> node.opacity
        is SlotMarker -> 1f
    }

private fun blendModeOf(node: Renderable): BlendMode =
    when (node) {
        is Container -> node.blendMode

        is PathLike -> node.blendMode

        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> BlendMode.Normal
    }

private fun clipOf(node: Renderable): ClipDefinition? =
    when (node) {
        is Container -> node.clip
        is PathLike -> node.clip
        is ImageLike -> node.clip
        is TextLike -> node.clip
        is SlotMarker -> null
    }

private fun solidAlphaOf(node: Renderable): Float? =
    when (node) {
        is PathLike -> (node.fill as ResolvedPaint.Solid).color.a

        is Container,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> null
    }

/** Every clip, mask region and filter graph of [tree], outermost first. */
private fun regions(tree: List<Renderable>): List<Any> {
    val found = mutableListOf<Any>()
    tree.walk(Affine.identity()) { node, _ ->
        found.addAll(listOfNotNull(clipOf(node)))
        when (node) {
            is Container -> {
                found.addAll(listOfNotNull(node.mask?.region, node.effect))
            }

            is PathLike,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> {
                Unit
            }
        }
    }
    return found
}

/** This tree with every node id zeroed: marker content gets a new id on each projection. */
private fun List<Renderable>.withoutIds(): List<Renderable> =
    map { node ->
        when (node) {
            is Container -> node.copy(nodeId = NodeId(0L), children = node.children.withoutIds().toPersistentList())
            is PathLike -> node.copy(nodeId = NodeId(0L))
            is ImageLike -> node.copy(nodeId = NodeId(0L))
            is TextLike -> node.copy(nodeId = NodeId(0L))
            is SlotMarker -> node.copy(nodeId = NodeId(0L))
        }
    }
