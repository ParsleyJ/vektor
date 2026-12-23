package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.FillRule
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [spliceSlots] is a pure rewrite of a projected canvas tree: envelopes for element slots, runtime
 * markers at the anchors, clip lifting for unclipped slots, and the geometry and paint-order
 * tables the compose layer reads. Test names carry the requirement they pin.
 */
class SlotSpliceTest {
    private val square = Rect(0f, 0f, 10f, 10f)
    private val slotA = NodeId.mint()
    private val slotB = NodeId.mint()
    private val slotC = NodeId.mint()

    /** R1 */
    @Test
    fun `replace_wraps_leaf_in_envelope`() {
        val clip = clipDefinition()
        val leaf = leaf(ctm = Affine.translate(5f, 0f), clip = clip, opacity = 0.5f, blendMode = BlendMode.Multiply)

        val result = listOf<Renderable>(leaf).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(leaf.nodeId))))

        val envelope = assertIs<Container>(result.tree.single())
        assertEquals(leaf.nodeId, envelope.nodeId)
        assertEquals(leaf.ctm, envelope.ctm)
        assertEquals(clip, envelope.clip)
        assertEquals(0.5f, envelope.opacity)
        assertEquals(BlendMode.Multiply, envelope.blendMode)
        val marker = assertIs<SlotMarker>(envelope.children.single())
        assertEquals(slotA, marker.nodeId)
        assertEquals(SlotUnderlyingKind.Geometry, marker.underlyingKind)
        assertNull(marker.node)
        assertEquals(leaf.bounds, marker.bounds)
        assertEquals(leaf.bounds, result.elementBoxes[slotA])
        assertTrue(result.missingAnchors.isEmpty())
    }

    /** R1: a stroked path's slot box is its geometry box, not the stroke-outset paint bounds. */
    @Test
    fun `replace_uses_geometry_box_without_stroke`() {
        val stroked = leaf().copy(bounds = Rect(-1f, -1f, 12f, 12f))

        val result = listOf<Renderable>(stroked).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(stroked.nodeId))))

        val envelope = assertIs<Container>(result.tree.single())
        assertEquals(square, assertIs<SlotMarker>(envelope.children.single()).bounds)
        assertEquals(square, envelope.bounds)
        assertEquals(square, result.elementBoxes[slotA])
    }

    /** R1: a group's slot box is the union of its children's geometry boxes, not their stroke-outset bounds. */
    @Test
    fun `replace_group_uses_children_geometry_box_without_stroke`() {
        val stroked = leaf(ctm = Affine.translate(5f, 0f)).copy(bounds = Rect(-1f, -1f, 12f, 12f))
        val group = group(listOf(stroked)).copy(bounds = Rect(4f, -1f, 13f, 13f))
        val geometry = Rect(5f, 0f, 10f, 10f)

        val result = listOf<Renderable>(group).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(group.nodeId))))

        val envelope = assertIs<Container>(result.tree.single())
        assertEquals(geometry, assertIs<SlotMarker>(envelope.children.single()).bounds)
        assertEquals(geometry, result.elementBoxes[slotA])
    }

    /** R1 */
    @Test
    fun `replace_keeps_group_effect_and_replaces_children`() {
        val child = leaf()
        val group = group(listOf(child), ctm = Affine.translate(3f, 0f), opacity = 0.25f, effect = filterGraph())

        val result = listOf<Renderable>(group).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(group.nodeId))))

        val kept = assertIs<Container>(result.tree.single())
        assertEquals(group.effect, kept.effect)
        assertEquals(0.25f, kept.opacity)
        assertEquals(slotA, assertIs<SlotMarker>(kept.children.single()).nodeId)
    }

    /** R1 */
    @Test
    fun `replace_inside_filter_wrapper_keeps_the_wrapper`() {
        val inner = leaf(ctm = Affine.identity())
        val wrapper = group(listOf(inner), effect = filterGraph()).copy(nodeId = inner.nodeId)

        val result = listOf<Renderable>(wrapper).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(inner.nodeId))))

        val kept = assertIs<Container>(result.tree.single())
        assertEquals(wrapper.effect, kept.effect)
        val envelope = assertIs<Container>(kept.children.single())
        assertEquals(slotA, assertIs<SlotMarker>(envelope.children.single()).nodeId)
    }

    /** R6 */
    @Test
    fun `below_above_topof_positions`() {
        val a = leaf()
        val b = leaf()
        val c = leaf()
        val g = group(listOf(b, c))
        val d = leaf()
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Below(a.nodeId)),
                splice(slotB, SpliceAnchor.Above(b.nodeId)),
                splice(slotC, SpliceAnchor.TopOf(g.nodeId)),
            )

        val result = listOf<Renderable>(a, g, d).spliceSlots(slots)

        assertEquals(listOf(slotA, a.nodeId, g.nodeId, d.nodeId), result.tree.map { it.nodeId })
        val kept = assertIs<Container>(result.tree[2])
        assertEquals(listOf(b.nodeId, slotB, c.nodeId, slotC), kept.children.map { it.nodeId })
    }

    /** R8 */
    @Test
    fun `runtime_anchor_variants`() {
        val a = leaf()
        val g = group(listOf(leaf()), ctm = Affine.translate(4f, 0f))
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Top),
                splice(slotB, SpliceAnchor.TopOf(g.nodeId)),
                splice(slotC, SpliceAnchor.Above(a.nodeId)),
            )

        val result = listOf<Renderable>(a, g).spliceSlots(slots)

        assertEquals(listOf(a.nodeId, slotC, g.nodeId, slotA), result.tree.map { it.nodeId })
        result.tree
            .filterIsInstance<SlotMarker>()
            .forEach { assertEquals(SlotUnderlyingKind.Runtime, it.underlyingKind) }
        assertEquals(Affine.identity(), result.frames[slotA])
        assertEquals(Affine.translate(4f, 0f), result.frames[slotB])
        assertEquals(Affine.identity(), result.frames[slotC])
        assertTrue(result.elementBoxes.isEmpty())
    }

    /** R10 */
    @Test
    fun `ties_by_order_then_declaration`() {
        val a = leaf()
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Above(a.nodeId), order = 1, declarationIndex = 0),
                splice(slotB, SpliceAnchor.Above(a.nodeId), order = 0, declarationIndex = 2),
                splice(slotC, SpliceAnchor.Above(a.nodeId), order = 0, declarationIndex = 1),
            )

        val result = listOf<Renderable>(a).spliceSlots(slots)

        assertEquals(listOf(a.nodeId, slotC, slotB, slotA), result.tree.map { it.nodeId })
    }

    /** R18 */
    @Test
    fun `unclipped_lifts_clips_to_siblings`() {
        val clip = clipDefinition()
        val target = leaf(clip = clipDefinition(width = 3f))
        val sibling = leaf()
        val g = group(listOf(target, sibling), clip = clip)

        val result =
            listOf<Renderable>(g).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(target.nodeId), unclipped = true)))

        val kept = assertIs<Container>(result.tree.single())
        assertNull(kept.clip)
        val envelope = assertIs<Container>(kept.children[0])
        assertNull(envelope.clip)
        val liftedSibling = assertIs<Container>(kept.children[1])
        assertEquals(clip, liftedSibling.clip)
        assertEquals(sibling.nodeId, assertIs<PathLike>(liftedSibling.children.single()).nodeId)
        assertNull(result.clipChains[slotA])
        assertTrue(result.unliftableClips.isEmpty())
    }

    /** R18 */
    @Test
    fun `clipped_slot_keeps_clip_chain_outermost_first`() {
        val outer = clipDefinition()
        val inner = clipDefinition(width = 4f)
        val target = leaf(clip = inner)
        val g = group(listOf(target), clip = outer, ctm = Affine.translate(2f, 0f))

        val result = listOf<Renderable>(g).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(target.nodeId))))

        val chain = result.clipChains.getValue(slotA)
        assertEquals(listOf(outer, inner), chain.map { it.clip })
        assertEquals(listOf(Affine.translate(2f, 0f), Affine.translate(2f, 0f)), chain.map { it.frame })
    }

    /** R18 */
    @Test
    fun `filter_ancestor_reports_unliftable`() {
        val clip = clipDefinition()
        val target = leaf()
        val sibling = leaf()
        val g = group(listOf(target, sibling), clip = clip, effect = filterGraph())

        val result =
            listOf<Renderable>(g).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(target.nodeId), unclipped = true)))

        val kept = assertIs<Container>(result.tree.single())
        assertEquals(clip, kept.clip)
        assertEquals(listOf(slotA), result.unliftableClips)
        assertEquals(listOf(clip), result.clipChains.getValue(slotA).map { it.clip })
    }

    @Test
    fun `missing_anchor_is_reported_and_not_inserted`() {
        val a = leaf()

        val result = listOf<Renderable>(a).spliceSlots(listOf(splice(slotA, SpliceAnchor.Below(NodeId.mint()))))

        assertEquals(listOf(slotA), result.missingAnchors)
        assertTrue(result.consumedAnchors.isEmpty())
        assertEquals(listOf<Renderable>(a), result.tree)
        assertTrue(result.frames.isEmpty())
    }

    @Test
    fun `replaced_child_of_replaced_group_is_consumed_not_missing`() {
        val child = leaf()
        val g = group(listOf(child, leaf()))
        // The filter encloses a sibling, so the clip stays on the unclipped slot.
        val root = group(listOf(g, leaf()), clip = clipDefinition(), effect = filterGraph())
        val parent = splice(slotA, SpliceAnchor.Replace(g.nodeId), unclipped = true)
        val parentOnly = listOf<Renderable>(root).spliceSlots(listOf(parent))
        assertEquals(setOf(slotA), parentOnly.clipChains.keys)
        assertEquals(listOf(slotA), parentOnly.unliftableClips)

        val result =
            listOf<Renderable>(root).spliceSlots(
                listOf(parent, splice(slotB, SpliceAnchor.Replace(child.nodeId), declarationIndex = 1, unclipped = true)),
            )

        assertEquals(mapOf(slotB to g.nodeId), result.consumedAnchors)
        assertTrue(result.missingAnchors.isEmpty())
        assertEquals(parentOnly.tree, result.tree)
        assertEquals(parentOnly.frames, result.frames)
        assertEquals(parentOnly.elementBoxes, result.elementBoxes)
        assertEquals(parentOnly.paintIndex, result.paintIndex)
        assertEquals(parentOnly.clipChains, result.clipChains)
        assertEquals(parentOnly.unliftableClips, result.unliftableClips)
    }

    @Test
    fun `consumed_anchors_keep_declaration_order`() {
        val first = leaf()
        val second = leaf()
        val g = group(listOf(first, second))
        // Declared against paint order, tie-break order and marker id order.
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(g.nodeId)),
                splice(slotC, SpliceAnchor.Above(second.nodeId), order = 1, declarationIndex = 1),
                splice(slotB, SpliceAnchor.Below(first.nodeId), order = 0, declarationIndex = 2),
            )

        val result = listOf<Renderable>(g).spliceSlots(slots)

        assertEquals(listOf(slotC, slotB), result.consumedAnchors.keys.toList())
    }

    @Test
    fun `below_and_above_a_descendant_of_a_replaced_group_are_consumed`() {
        val first = leaf()
        val second = leaf()
        val g = group(listOf(first, second))
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(g.nodeId)),
                splice(slotB, SpliceAnchor.Below(first.nodeId)),
                splice(slotC, SpliceAnchor.Above(second.nodeId)),
            )

        val result = listOf<Renderable>(g).spliceSlots(slots)

        assertEquals(mapOf(slotB to g.nodeId, slotC to g.nodeId), result.consumedAnchors)
        assertTrue(result.missingAnchors.isEmpty())
        assertEquals(listOf(slotA), assertIs<Container>(result.tree.single()).children.map { it.nodeId })
    }

    @Test
    fun `grandchild_under_nested_replaced_groups_maps_to_the_outermost`() {
        val grandchild = leaf()
        val inner = group(listOf(grandchild))
        val outer = group(listOf(inner))
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(outer.nodeId)),
                splice(slotB, SpliceAnchor.Replace(inner.nodeId)),
                splice(slotC, SpliceAnchor.Above(grandchild.nodeId)),
            )

        val result = listOf<Renderable>(outer).spliceSlots(slots)

        assertEquals(mapOf(slotB to outer.nodeId, slotC to outer.nodeId), result.consumedAnchors)
        assertTrue(result.missingAnchors.isEmpty())
    }

    @Test
    fun `child_behind_a_same_id_wrapper_in_a_replaced_group_is_consumed`() {
        val inner = leaf()
        val wrapper = group(listOf(inner), effect = filterGraph()).copy(nodeId = inner.nodeId)
        val g = group(listOf(wrapper))
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(g.nodeId)),
                splice(slotB, SpliceAnchor.Replace(inner.nodeId)),
            )

        val result = listOf<Renderable>(g).spliceSlots(slots)

        assertEquals(mapOf(slotB to g.nodeId), result.consumedAnchors)
        assertTrue(result.missingAnchors.isEmpty())
    }

    @Test
    fun `anchors_inside_a_replaced_group_behind_its_same_id_wrapper_map_to_the_group`() {
        val child = leaf()
        val g = group(listOf(child))
        val wrapper = group(listOf(g), effect = filterGraph()).copy(nodeId = g.nodeId)
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(g.nodeId)),
                splice(slotB, SpliceAnchor.Above(child.nodeId)),
                splice(slotC, SpliceAnchor.TopOf(g.nodeId)),
            )

        val result = listOf<Renderable>(wrapper).spliceSlots(slots)

        assertEquals(mapOf(slotB to g.nodeId, slotC to g.nodeId), result.consumedAnchors)
        assertTrue(result.missingAnchors.isEmpty())
        val kept = assertIs<Container>(result.tree.single())
        assertEquals(wrapper.effect, kept.effect)
        assertEquals(listOf(slotA), assertIs<Container>(kept.children.single()).children.map { it.nodeId })
    }

    @Test
    fun `top_of_a_replaced_group_is_consumed_by_the_group_itself`() {
        val g = group(listOf(leaf()))
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(g.nodeId)),
                splice(slotB, SpliceAnchor.TopOf(g.nodeId)),
            )

        val result = listOf<Renderable>(g).spliceSlots(slots)

        assertEquals(mapOf(slotB to g.nodeId), result.consumedAnchors)
        assertTrue(result.missingAnchors.isEmpty())
        assertEquals(listOf(slotA), assertIs<Container>(result.tree.single()).children.map { it.nodeId })
    }

    @Test
    fun `below_and_above_a_replaced_group_resolve_around_its_envelope`() {
        val g = group(listOf(leaf()))
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(g.nodeId)),
                splice(slotB, SpliceAnchor.Below(g.nodeId)),
                splice(slotC, SpliceAnchor.Above(g.nodeId)),
            )

        val result = listOf<Renderable>(g).spliceSlots(slots)

        assertTrue(result.consumedAnchors.isEmpty())
        assertTrue(result.missingAnchors.isEmpty())
        assertEquals(listOf(slotB, g.nodeId, slotC), result.tree.map { it.nodeId })
    }

    @Test
    fun `anchor_under_a_group_two_slots_replace_maps_to_the_group`() {
        val child = leaf()
        val g = group(listOf(child))
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(g.nodeId)),
                splice(slotB, SpliceAnchor.Replace(g.nodeId), declarationIndex = 1),
                splice(slotC, SpliceAnchor.Below(child.nodeId), declarationIndex = 2),
            )

        val result = listOf<Renderable>(g).spliceSlots(slots)

        assertEquals(mapOf(slotC to g.nodeId), result.consumedAnchors)
        assertEquals(listOf(slotA, slotB), assertIs<Container>(result.tree.single()).children.map { it.nodeId })
    }

    @Test
    fun `missing_anchor_beside_a_replaced_group_stays_missing`() {
        val g = group(listOf(leaf()))
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(g.nodeId)),
                splice(slotB, SpliceAnchor.Below(NodeId.mint())),
            )

        val result = listOf<Renderable>(g).spliceSlots(slots)

        assertEquals(listOf(slotB), result.missingAnchors)
        assertTrue(result.consumedAnchors.isEmpty())
    }

    @Test
    fun `no_overlap_consumes_nothing`() {
        val child = leaf()
        val g = group(listOf(child))
        val other = leaf()
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(child.nodeId)),
                splice(slotB, SpliceAnchor.Replace(other.nodeId)),
                splice(slotC, SpliceAnchor.TopOf(g.nodeId)),
            )

        val result = listOf<Renderable>(g, other).spliceSlots(slots)

        assertTrue(result.consumedAnchors.isEmpty())
        assertTrue(result.missingAnchors.isEmpty())
    }

    @Test
    fun `fit_is_carried_by_root_markers_and_excluded_from_frames`() {
        val fit = Affine.translate(10f, 0f)
        val a = leaf(ctm = fit * Affine.translate(2f, 0f))
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(a.nodeId)),
                splice(slotB, SpliceAnchor.Top),
            )

        val result = listOf<Renderable>(a).spliceSlots(slots, fit = fit)

        assertEquals(Affine.translate(2f, 0f), result.frames[slotA])
        assertEquals(Affine.identity(), result.frames[slotB])
        assertEquals(fit, assertIs<SlotMarker>(result.tree.last()).ctm)
    }

    @Test
    fun `paint_index_orders_markers_and_input_targets`() {
        val a = leaf()
        val b = leaf()
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Above(b.nodeId)),
                splice(slotB, SpliceAnchor.Below(a.nodeId)),
            )

        val result = listOf<Renderable>(a, b).spliceSlots(slots, inputTargets = setOf(a.nodeId, b.nodeId))

        val index = result.paintIndex
        assertEquals(0, index[slotB])
        assertTrue(index.getValue(slotB) < index.getValue(a.nodeId))
        assertTrue(index.getValue(a.nodeId) < index.getValue(b.nodeId))
        assertTrue(index.getValue(b.nodeId) < index.getValue(slotA))
    }

    private fun splice(
        id: NodeId,
        anchor: SpliceAnchor,
        order: Int = 0,
        declarationIndex: Int = 0,
        unclipped: Boolean = false,
    ): SlotSplice = SlotSplice(id, anchor, order, declarationIndex, unclipped)

    private fun leaf(
        ctm: Affine = Affine.identity(),
        clip: ClipDefinition? = null,
        opacity: Float = 1f,
        blendMode: BlendMode = BlendMode.Normal,
    ): PathLike =
        PathLike(
            nodeId = NodeId.mint(),
            ctm = ctm,
            path = squarePath(10f),
            fill = ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f)),
            fillRule = FillRule.NonZero,
            stroke = null,
            bounds = square,
            opacity = opacity,
            clip = clip,
            blendMode = blendMode,
        )

    private fun group(
        children: List<Renderable>,
        ctm: Affine = Affine.identity(),
        clip: ClipDefinition? = null,
        opacity: Float = 1f,
        effect: FilterGraphSpec? = null,
    ): Container =
        Container(
            nodeId = NodeId.mint(),
            ctm = ctm,
            children = children.toPersistentList(),
            bounds = square,
            opacity = opacity,
            clip = clip,
            effect = effect,
        )

    private fun clipDefinition(width: Float = 5f): ClipDefinition =
        ClipDefinition(persistentListOf(ClipChild(squarePath(width), Affine.identity(), FillRule.NonZero)))

    private fun filterGraph(): FilterGraphSpec =
        FilterGraphSpec(
            persistentListOf(
                FilterNodeSpec(
                    op = RenderEffectSpec.Blur(1f),
                    inputs = persistentListOf(FilterInputSpec.SourceGraphic),
                ),
            ),
        )

    private fun squarePath(size: Float): PathData =
        PathData(
            persistentListOf(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(size, 0f),
                PathCommand.LineTo(size, size),
                PathCommand.LineTo(0f, size),
                PathCommand.Close,
            ),
        )
}
