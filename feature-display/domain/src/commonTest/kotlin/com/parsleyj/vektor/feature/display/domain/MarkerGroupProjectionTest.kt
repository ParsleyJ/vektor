package com.parsleyj.vektor.feature.display.domain

import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.ClipPathUnits
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.MarkerUnits
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.internal.domain.withChildrenOf
import com.parsleyj.vektor.document.model.internal.domain.withId
import com.parsleyj.vektor.document.model.internal.domain.withStyleOf
import com.parsleyj.vektor.document.model.internal.domain.withTransform
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.OriginComponent
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TransformOrigin
import com.parsleyj.vektor.document.style.Visibility
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.walk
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
private const val EDITED_ID: String = "edited"
private const val GROUP_ID: String = "group"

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
        for (case in overrides.zip(other = counts)) {
            val style = case.first
            val count = case.second
            val doc = markedDoc(style = style, groupStyle = inherited)
            assertEquals(expected = count, actual = markerLeaves(doc = doc).size, message = "$style")
            val issues = IssueRecorder()
            ProjectAssembly.pipeline().renderTree(document = doc, onIssue = issues::report)
            issues.assertNone()
        }
        assertEquals(expected = 0, actual = markerLeaves(doc = markedDoc(style = Style(markerEnd = ""))).size)
        val issues = IssueRecorder()
        ProjectAssembly.pipeline().renderTree(document = markedDoc(style = Style(markerEnd = "")), onIssue = issues::report)
        issues.assertNone()
    }

    @Test
    fun `descendants inherit none and can set a marker again`() {
        val leaf = Build.path(d = openSquare, id = EDITED_ID)
        for (case in listOf(Style() to 0, Style(markerEnd = "k") to 1)) {
            val style = case.first
            val count = case.second
            val doc =
                svgDocOf(
                    marker(),
                    Build.g(
                        children =
                            persistentListOf(
                                Build.g(
                                    children = persistentListOf(leaf.withStyleOf(style = style)),
                                    style = Style(markerEnd = ""),
                                ),
                            ),
                        style = Style(markerEnd = "k"),
                    ),
                )
            assertEquals(expected = count, actual = markerLeaves(doc = doc).size)
            val issues = IssueRecorder()
            ProjectAssembly.pipeline().renderTree(document = doc, onIssue = issues::report)
            issues.assertNone()
        }
    }

    // ---- the box of the group --------------------------------------------------

    @Test
    fun `the box covers the shape and its markers where they are drawn`() {
        val doc = markedDoc()

        val box = groupContainer(tree = render(doc = doc)).bounds

        assertEquals(
            expected = Rect(x = 98f, y = 18f, width = 62f, height = 27f),
            actual = box,
            message = "stroke-outset square joined with the marker at its last vertex",
        )
    }

    @Test
    fun `the markers follow the transform of their shape`() {
        val doc = markedDoc(transform = Affine.scale(sx = 2f, sy = 2f))

        val box = groupContainer(tree = render(doc = doc)).bounds

        assertEquals(
            expected = Rect(x = 196f, y = 36f, width = 124f, height = 54f),
            actual = box,
            message = "shape and marker both scaled by 2",
        )
    }

    @Test
    fun `a shape out of view whose marker is in view is not culled`() {
        val farMarker = marker(width = 500f)
        val doc = markedDoc(marker = farMarker, viewBox = Rect(x = 0f, y = 0f, width = 1000f, height = 1000f))

        val tree =
            ProjectAssembly.pipeline().renderTree(
                document = doc,
                viewport = Rect(x = 500f, y = 30f, width = 20f, height = 20f),
            )

        assertTrue(
            actual =
                paintedSlots(
                    tree = tree,
                    shapeId = doc.id(svgId = EDITED_ID),
                ).contains(element = PaintOrderSlot.MARKERS),
            message = "the marker spans x = 100..600",
        )
    }

    @Test
    fun `marked shapes out of view are culled with their markers`() {
        val viewport = Rect(x = 0f, y = 0f, width = 300f, height = 100f)

        val inView =
            nodesWhere(
                tree = ProjectAssembly.pipeline().renderTree(document = rowOfMarkedShapes(count = 3), viewport = viewport),
            ) { true }
        val farBeyond =
            nodesWhere(
                tree = ProjectAssembly.pipeline().renderTree(document = rowOfMarkedShapes(count = 40), viewport = viewport),
            ) { true }

        assertEquals(expected = inView.size, actual = farBeyond.size)
    }

    @Test
    fun `a marker that reaches into the view keeps its shape and so does one with text`() {
        val words = Build.text(x = 0f, y = 0f, runs = persistentListOf(SvgTextRun.Text(content = "AB")))
        val longMarker = marker(width = 900f)
        val textMarker = marker().withChildrenOf(newChildren = persistentListOf(words))
        val rightOfShape = Rect(x = 900f, y = 0f, width = 50f, height = 50f)

        assertEquals(
            expected = emptyList(),
            actual = ProjectAssembly.pipeline().renderTree(document = markedDoc(), viewport = rightOfShape),
        )
        for (marker in listOf(longMarker, textMarker)) {
            val doc = markedDoc(marker = marker)

            assertEquals(
                expected = render(doc = doc).withoutIds(),
                actual = ProjectAssembly.pipeline().renderTree(document = doc, viewport = rightOfShape).withoutIds(),
            )
        }
    }

    @Test
    fun `culling follows the transform-origin of a shape and of a group around it`() {
        val centreOfSquare =
            TransformOrigin(x = OriginComponent.Percent(fraction = 0.55f), y = OriginComponent.Percent(fraction = 0.3f))
        val enlarged = Affine.scale(sx = 20f, sy = 20f)
        for (style in listOf(markedStyle, markedStyle.copy(markerEnd = null))) {
            val square = Build.path(d = openSquare, style = style)
            val ownOrigin =
                square
                    .withStyleOf(
                        style = style.copy(transformOrigin = centreOfSquare),
                    ).withTransform(transform = enlarged)
            val groupOrigin =
                Build.g(
                    children = persistentListOf(square),
                    style = Style(transformOrigin = centreOfSquare),
                    transform = enlarged,
                )
            for (child in listOf(ownOrigin, groupOrigin)) {
                val viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)
                val doc = svgDocOf(marker(), child, viewBox = viewBox)

                val leaves =
                    nodesWhere(
                        tree = ProjectAssembly.pipeline().renderTree(document = doc, viewport = viewBox),
                    ) { node -> node !is Container }
                assertEquals(
                    expected = 1,
                    actual = leaves.size,
                    message = "the square covers the view, its marker is outside",
                )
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

        assertEquals(expected = emptyList(), actual = markerLeaves(doc = own), message = "own")
        assertEquals(expected = emptyList(), actual = markerLeaves(doc = inherited), message = "inherited")
        assertEquals(
            expected = 1,
            actual = markerLeaves(doc = shownAgain).size,
            message = "visible inside a hidden group",
        )
    }

    // ---- nested markers --------------------------------------------------------

    @Test
    fun `a marker on the content of a marker is drawn and covered by the box`() {
        val stem = Build.path(d = openSquare, style = Style(fill = Paint.None, markerEnd = "inner"))
        val outer = marker().withChildrenOf(newChildren = persistentListOf(stem))
        val doc = markedDoc(marker = outer, extra = marker(width = 500f).withId(id = "inner"))

        val tree = render(doc = doc)

        assertEquals(
            expected = 2,
            actual = markerLeaves(doc = doc).size,
            message = "the stem and the marker at its end",
        )
        assertEquals(
            expected = Rect(x = 98f, y = 18f, width = 602f, height = 62f),
            actual = groupContainer(tree = tree).bounds,
            message = "square, stem at (100, 35), inner marker at (200, 75)",
        )
    }

    // ---- paint-order -----------------------------------------------------------

    @Test
    fun `all six paint orders paint fill and stroke and markers in that order`() {
        for (order in SIX_ORDERS) {
            val doc = markedDoc(style = markedStyle.copy(paintOrder = order.toPersistentList()))

            assertEquals(
                expected = order,
                actual = paintedSlots(tree = render(doc = doc), shapeId = doc.id(svgId = EDITED_ID)),
                message = "paint-order $order",
            )
        }
    }

    @Test
    fun `opacity applies once to fill and stroke and markers together`() {
        for (order in SIX_ORDERS) {
            val doc = markedDoc(style = markedStyle.copy(opacity = 0.5f, paintOrder = order.toPersistentList()))

            val faded = nodesWhere(tree = render(doc = doc)) { node -> opacityOf(node = node) < 1f }

            val group = faded.single()
            assertEquals(
                expected = order,
                actual = paintedSlots(tree = listOf(element = group), shapeId = doc.id(svgId = EDITED_ID)),
                message = "the faded group holds every part",
            )
        }
    }

    @Test
    fun `opacity of a shape without a stroke covers its markers too`() {
        val doc = markedDoc(style = markedStyle.copy(opacity = 0.5f, stroke = Paint.None))

        val group = nodesWhere(tree = render(doc = doc)) { node -> opacityOf(node = node) < 1f }.single()

        assertEquals(
            expected = listOf(PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
            actual = paintedSlots(tree = listOf(element = group), shapeId = doc.id(svgId = EDITED_ID)),
        )
        val fill =
            nodesWhere(tree = listOf(element = group)) { node ->
                node is PathLike &&
                    node.nodeId == doc.id(svgId = EDITED_ID)
            }.single()
        assertEquals(
            expected = 1f,
            actual = assertNotNull(actual = solidAlphaOf(node = fill)),
            message = "the fill alpha must not carry the opacity a second time",
        )
    }

    @Test
    fun `a mask on the shape covers fill and stroke and markers in one group`() {
        for (order in SIX_ORDERS) {
            val doc =
                markedDoc(
                    style = markedStyle.copy(mask = MaskValue.Ref(id = "m"), paintOrder = order.toPersistentList()),
                )

            val masked = nodesWhere(tree = render(doc = doc)) { node -> node is Container && node.mask != null }

            assertEquals(
                expected = order,
                actual = paintedSlots(tree = masked, shapeId = doc.id(svgId = EDITED_ID)),
                message = "one masked group with every part, for $order",
            )
            assertEquals(expected = 1, actual = masked.size)
        }
    }

    @Test
    fun `clip and filter on the shape cover its markers`() {
        val clipped = markedDoc(style = markedStyle.copy(clipPath = ClipPathValue.Ref(id = "c")))
        val filtered =
            markedDoc(style = markedStyle.copy(filter = FilterValue.Inline(primitives = persistentListOf(NO_SHIFT))))

        val clipGroup =
            nodesWhere(tree = render(doc = clipped)) { node ->
                node.nodeId == clipped.id(svgId = EDITED_ID) &&
                    clipOf(node = node) != null
            }.single()
        val filterGroup =
            nodesWhere(
                tree = render(doc = filtered),
            ) { node -> node is Container && node.effect != null }.single()

        assertEquals(
            expected = PaintOrderSlot.entries.toList(),
            actual = paintedSlots(tree = listOf(element = clipGroup), shapeId = clipped.id(svgId = EDITED_ID)),
        )
        assertEquals(
            expected = PaintOrderSlot.entries.toList(),
            actual = paintedSlots(tree = listOf(element = filterGroup), shapeId = filtered.id(svgId = EDITED_ID)),
        )
    }

    @Test
    fun `the blend mode of the shape is on the group and not on its parts`() {
        val doc = markedDoc(style = markedStyle.copy(mixBlendMode = BlendMode.Multiply))

        val blended = nodesWhere(tree = render(doc = doc)) { node -> blendModeOf(node = node) != BlendMode.Normal }

        val group = blended.single()
        assertEquals(expected = BlendMode.Multiply, actual = blendModeOf(node = group))
        assertEquals(
            expected = PaintOrderSlot.entries.toList(),
            actual = paintedSlots(tree = listOf(element = group), shapeId = doc.id(svgId = EDITED_ID)),
        )
    }

    // ---- the element is one element --------------------------------------------

    @Test
    fun `a shape split around its markers is hit once`() {
        val doc =
            markedDoc(
                style =
                    markedStyle.copy(
                        paintOrder =
                            persistentListOf(
                                PaintOrderSlot.FILL,
                                PaintOrderSlot.MARKERS,
                                PaintOrderSlot.STROKE,
                            ),
                    ),
            )

        val hits = render(doc = doc).hitTestAll(point = Point(x = 110f, y = 21f))

        assertEquals(
            expected = listOf(element = doc.id(svgId = EDITED_ID)),
            actual = hits,
            message = "the point lies on the fill and on the stroke",
        )
    }

    @Test
    fun `a slot box leaves markers out`() {
        val doc = markedDoc()

        for (target in listOf(EDITED_ID, GROUP_ID)) {
            val slot = NodeId.mint()
            val spliced =
                render(
                    doc = doc,
                ).spliceSlots(
                    slots =
                        listOf(
                            element =
                                slotAt(
                                    markerId = slot,
                                    anchor = SpliceAnchor.Replace(target = doc.id(svgId = target)),
                                ),
                        ),
                )

            assertEquals(
                expected = SQUARE,
                actual = spliced.elementBoxes[slot],
                message = "box of the slot on \"$target\"",
            )
        }
    }

    @Test
    fun `a slot box leaves markers and stroke out of a marked line`() {
        val doc =
            svgDocOf(marker(), Build.line(x1 = 100f, y1 = 20f, x2 = 120f, y2 = 20f, style = markedStyle, id = "line"))
        val slot = NodeId.mint()

        val spliced =
            render(
                doc = doc,
            ).spliceSlots(
                slots =
                    listOf(
                        element =
                            slotAt(
                                markerId = slot,
                                anchor = SpliceAnchor.Replace(target = doc.id(svgId = "line")),
                            ),
                    ),
            )

        assertEquals(expected = Rect(x = 100f, y = 20f, width = 20f, height = 0f), actual = spliced.elementBoxes[slot])
    }

    @Test
    fun `replacing a marked shape takes its markers away`() {
        val doc = markedDoc()
        val slot = NodeId.mint()

        val spliced =
            render(
                doc = doc,
            ).spliceSlots(
                slots =
                    listOf(
                        element =
                            slotAt(
                                markerId = slot,
                                anchor = SpliceAnchor.Replace(target = doc.id(svgId = EDITED_ID)),
                            ),
                    ),
            )

        val leaves = nodesWhere(tree = spliced.tree) { node -> node !is Container }.map { leaf -> leaf.nodeId }
        assertEquals(expected = listOf(element = slot), actual = leaves)
    }

    @Test
    fun `a slot on top of a marked shape lands above all of its parts`() {
        val masked = Style(mask = MaskValue.Ref(id = "m")).over(base = markedStyle)
        for (style in listOf(markedStyle, markedStyle.copy(markerEnd = null), masked)) {
            val doc = markedDoc(style = style, transform = Affine.translate(tx = 5f, ty = 0f))
            val slot = NodeId.mint()

            val spliced =
                render(
                    doc = doc,
                ).spliceSlots(
                    slots =
                        listOf(
                            element =
                                slotAt(
                                    markerId = slot,
                                    anchor = SpliceAnchor.TopOf(group = doc.id(svgId = EDITED_ID)),
                                ),
                        ),
                )

            val siblings = groupContainer(tree = spliced.tree).children
            assertEquals(
                expected = listOf(doc.id(svgId = EDITED_ID), slot),
                actual =
                    siblings.map { node ->
                        node.nodeId
                    },
                message = "$style",
            )
            assertEquals(
                expected = groupContainer(tree = render(doc = doc)).children.withoutIds(),
                actual = siblings.dropLast(n = 1).withoutIds(),
            )
            assertEquals(expected = Affine.identity(), actual = spliced.frames[slot])
        }
    }

    @Test
    fun `slots below and above a shape enclose all of its parts`() {
        val doc =
            markedDoc(
                style =
                    markedStyle.copy(
                        paintOrder =
                            persistentListOf(
                                PaintOrderSlot.FILL,
                                PaintOrderSlot.MARKERS,
                                PaintOrderSlot.STROKE,
                            ),
                    ),
            )
        val below = NodeId.mint()
        val above = NodeId.mint()

        val spliced =
            render(doc = doc).spliceSlots(
                slots =
                    listOf(
                        slotAt(markerId = below, anchor = SpliceAnchor.Below(target = doc.id(svgId = EDITED_ID))),
                        slotAt(markerId = above, anchor = SpliceAnchor.Above(target = doc.id(svgId = EDITED_ID))),
                    ),
            )

        val leaves = nodesWhere(tree = spliced.tree) { node -> node !is Container }.map { leaf -> leaf.nodeId }
        assertEquals(expected = below, actual = leaves.first())
        assertEquals(expected = above, actual = leaves.last())
        assertEquals(expected = 1, actual = leaves.count { id -> id == below })
    }

    @Test
    fun `bounding-box units leave markers out on the shape and on its group`() {
        val plain = markedStyle.copy(markerEnd = null)
        for (effect in listOf(
            Style(mask = MaskValue.Ref(id = "box")),
            Style(filter = FilterValue.Ref(id = "f")),
            Style(clipPath = ClipPathValue.Ref(id = "half")),
        )) {
            assertEquals(
                expected = regions(tree = render(doc = markedDoc(style = effect.over(base = plain)))),
                actual = regions(tree = render(doc = markedDoc(style = effect.over(base = markedStyle)))),
                message = "on the shape: $effect",
            )
            assertEquals(
                expected = regions(tree = render(doc = markedDoc(style = plain, groupStyle = effect))),
                actual = regions(tree = render(doc = markedDoc(groupStyle = effect))),
                message = "on the group: $effect",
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
                before.restyle(svgId = EDITED_ID) { style -> style.copy(paintOrder = split) },
                before.restyle(svgId = EDITED_ID) { style -> style.copy(opacity = 0.5f) },
                before.restyle(svgId = EDITED_ID) { style -> style.copy(strokeWidth = 8f) },
                before.restyle(svgId = EDITED_ID) { style -> style.copy(markerEnd = null) },
                before.restyle(svgId = "dot") { style -> style.copy(fill = Paint.Solid(color = TestColors.BLACK)) },
                before.restyle(svgId = GROUP_ID) { style -> style.copy(opacity = 0.5f) },
            )
        for (after in edits) {
            val projector =
                RenderAssembly.treeProjector(
                    pipeline = ProjectAssembly.pipeline(),
                    holder = RenderAssembly.projectionCache(),
                )
            projector.project(document = before, budget = CreationBudget(), onIssue = {})
            val cachedAfter = projector.project(document = after, budget = CreationBudget(), onIssue = {})
            val freshAfter = ProjectAssembly.pipeline().renderTree(document = after)
            assertEquals(expected = freshAfter.withoutIds(), actual = cachedAfter.withoutIds())
        }
    }
}

private val SQUARE = Rect(x = 100f, y = 20f, width = 20f, height = 20f)

private val NO_SHIFT = FilterPrimitive.Offset(dx = 0f, dy = 0f)

private val SIX_ORDERS: List<List<PaintOrderSlot>> =
    PaintOrderSlot.entries.flatMap { first ->
        val rest = PaintOrderSlot.entries - first
        listOf(listOf(element = first) + rest, listOf(element = first) + rest.reversed())
    }

private val markedStyle =
    Style(
        fill = Paint.Solid(color = TestColors.GREEN),
        stroke = Paint.Solid(color = TestColors.BLUE),
        strokeWidth = 4f,
        markerEnd = "k",
    )

private fun marker(width: Float = 60f): SvgMarker =
    Build.marker(
        children =
            persistentListOf(
                Build.rect(
                    x = 0f,
                    y = 0f,
                    width = width,
                    height = 10f,
                    style = Style(fill = Paint.Solid(color = TestColors.RED)),
                    id = "dot",
                ),
            ),
        id = "k",
        refY = Length(value = 5f, unit = LengthUnit.USER),
        markerWidth = Length(value = width, unit = LengthUnit.USER),
        markerHeight = Length(value = 10f, unit = LengthUnit.USER),
        markerUnits = MarkerUnits.USER_SPACE_ON_USE,
        style = Style(overflow = Overflow.VISIBLE),
    )

private fun markedDoc(
    style: Style = markedStyle,
    groupStyle: Style = Style(),
    transform: Affine = Affine.identity(),
    marker: SvgMarker = marker(),
    viewBox: Rect = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
    extra: SvgNode = Build.defs(children = persistentListOf()),
): SvgDocument =
    Build.document(
        root =
            Build.svg(
                viewBox = viewBox,
                children =
                    persistentListOf(
                        marker,
                        extra,
                        Build.mask(
                            children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 200f, height = 100f)),
                            id = "m",
                        ),
                        Build.mask(
                            children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 200f, height = 100f)),
                            id = "box",
                        ),
                        Build.clipPath(
                            children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 200f, height = 100f)),
                            id = "c",
                        ),
                        Build.clipPath(
                            children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 0.5f, height = 1f)),
                            id = "half",
                            units = ClipPathUnits.OBJECT_BOUNDING_BOX,
                        ),
                        Build.filter(
                            id = "f",
                            primitives = persistentListOf(NO_SHIFT),
                            width = Length(value = 1f, unit = LengthUnit.USER),
                            height = Length(value = 1f, unit = LengthUnit.USER),
                        ),
                        Build.g(
                            children =
                                persistentListOf(
                                    Build.path(d = openSquare, style = style, transform = transform, id = EDITED_ID),
                                ),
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
        *Array(size = count) { index ->
            Build.path(
                d = openSquare,
                style = markedStyle,
                transform =
                    Affine.translate(
                        tx =
                            100f * index,
                        ty = 0f,
                    ),
            )
        },
        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
    )

/** [SQUARE] as four corners without a closing segment, so the last vertex is (100, 40). */
private val openSquare: PathData =
    PathData(
        commands =
            persistentListOf(
                PathCommand.MoveTo(x = 100f, y = 20f),
                PathCommand.LineTo(x = 120f, y = 20f),
                PathCommand.LineTo(x = 120f, y = 40f),
                PathCommand.LineTo(x = 100f, y = 40f),
            ),
    )

private fun slotAt(
    markerId: NodeId,
    anchor: SpliceAnchor,
): SlotSplice = SlotSplice(markerId = markerId, anchor = anchor, order = 0, declarationIndex = 0, unclipped = false)

private fun SvgDocument.id(svgId: String): NodeId = node(svgId = svgId).nodeId

private fun Style.over(base: Style): Style = base.copy(mask = mask, filter = filter, clipPath = clipPath)

private fun render(doc: SvgDocument): List<Renderable> = ProjectAssembly.pipeline().renderTree(document = doc)

/** The projected `<g>` around the shape: the last child of the root. */
private fun groupContainer(tree: List<Renderable>): Container =
    nodesWhere(tree = tree) { node -> node is Container }.map { node -> node as Container }[1]

/** What markers draw in [doc]: every leaf but the shape itself. */
private fun markerLeaves(doc: SvgDocument): List<Renderable> =
    nodesWhere(tree = render(doc = doc)) { node -> node !is Container && node.nodeId != doc.id(svgId = EDITED_ID) }

private fun nodesWhere(
    tree: List<Renderable>,
    predicate: (Renderable) -> Boolean,
): List<Renderable> {
    val found = mutableListOf<Renderable>()
    tree.walk(parentCtm = Affine.identity()) { node, _ ->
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
    tree.walk(parentCtm = Affine.identity()) { node, _ ->
        when (node) {
            is PathLike -> {
                if (node.nodeId == shapeId) {
                    slots += node.paintOrder.filter { slot -> node.paints(slot = slot) }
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
    tree.walk(parentCtm = Affine.identity()) { node, _ ->
        found.addAll(elements = listOfNotNull(element = clipOf(node = node)))
        when (node) {
            is Container -> {
                found.addAll(elements = listOfNotNull(node.mask?.region, node.effect))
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
            is Container ->
                node.copy(
                    nodeId = NodeId(raw = 0L),
                    children = node.children.withoutIds().toPersistentList(),
                )

            is PathLike -> node.copy(nodeId = NodeId(raw = 0L))

            is ImageLike -> node.copy(nodeId = NodeId(raw = 0L))

            is TextLike -> node.copy(nodeId = NodeId(raw = 0L))

            is SlotMarker -> node.copy(nodeId = NodeId(raw = 0L))
        }
    }

private fun SvgDocument.restyle(
    svgId: String,
    restyled: (Style) -> Style,
): SvgDocument =
    set(svgId = svgId, attr = Attributes.Style, value = restyled(get(svgId = svgId, attr = Attributes.Style)))
