package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.TextAnchor
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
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

    /** A stroked path's slot box is its geometry box, not the stroke-outset paint bounds. */
    @Test
    fun `replace_uses_geometry_box_without_stroke`() {
        val stroked = leaf().copy(bounds = Rect(-1f, -1f, 12f, 12f))

        val result = listOf<Renderable>(stroked).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(stroked.nodeId))))

        val envelope = assertIs<Container>(result.tree.single())
        assertEquals(square, assertIs<SlotMarker>(envelope.children.single()).bounds)
        assertEquals(square, envelope.bounds)
        assertEquals(square, result.elementBoxes[slotA])
    }

    /** A group's slot box is the union of its children's geometry boxes, not their stroke-outset bounds. */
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

    /** An element with its own mask keeps the same-id mask wrapper around its envelope. */
    @Test
    fun `replace_inside_mask_wrapper_keeps_the_wrapper`() {
        val inner = leaf(ctm = Affine.translate(5f, 0f), opacity = 0.5f)
        val wrapper = maskWrapper(inner)

        val result = listOf<Renderable>(wrapper).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(inner.nodeId))))

        val kept = assertIs<Container>(result.tree.single())
        assertEquals(inner.nodeId, kept.nodeId)
        assertEquals(wrapper.mask, kept.mask)
        assertEquals(Affine.translate(5f, 0f), kept.ctm)
        val envelope = assertIs<Container>(kept.children.single())
        assertEquals(inner.nodeId, envelope.nodeId)
        assertEquals(Affine.identity(), envelope.ctm)
        assertEquals(0.5f, envelope.opacity)
        assertNull(envelope.mask)
        assertEquals(square, envelope.bounds)
        val marker = assertIs<SlotMarker>(envelope.children.single())
        assertEquals(slotA, marker.nodeId)
        assertEquals(Affine.identity(), marker.ctm)
        assertEquals(SlotUnderlyingKind.Geometry, marker.underlyingKind)
        assertEquals(square, marker.bounds)
        assertEquals(square, result.elementBoxes[slotA])
        assertEquals(Affine.translate(5f, 0f), result.frames[slotA])
        assertNull(result.clipChains[slotA])
        assertTrue(result.missingAnchors.isEmpty())
    }

    /** A mask wrapper around a filter wrapper (projection order) keeps both, mask outermost. */
    @Test
    fun `replace_inside_mask_and_filter_wrappers_keeps_both`() {
        val inner = leaf(ctm = Affine.translate(5f, 0f))
        val masked = maskWrapper(filterWrapper(inner))

        val result = listOf<Renderable>(masked).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(inner.nodeId))))

        val outer = assertIs<Container>(result.tree.single())
        assertEquals(masked.mask, outer.mask)
        assertNull(outer.effect)
        assertEquals(Affine.translate(5f, 0f), outer.ctm)
        val filtered = assertIs<Container>(outer.children.single())
        assertEquals(inner.nodeId, filtered.nodeId)
        assertEquals(filterGraph(), filtered.effect)
        assertNull(filtered.mask)
        assertEquals(Affine.identity(), filtered.ctm)
        val envelope = assertIs<Container>(filtered.children.single())
        assertNull(envelope.effect)
        assertNull(envelope.mask)
        assertEquals(slotA, assertIs<SlotMarker>(envelope.children.single()).nodeId)
        assertEquals(square, result.elementBoxes[slotA])
        assertEquals(Affine.translate(5f, 0f), result.frames[slotA])
    }

    /** A group behind a same-id wrapper keeps the wrapper and its children become the markers. */
    @Test
    fun `replace_group_inside_filter_wrapper_keeps_the_wrapper`() {
        val group = group(listOf(leaf(), leaf(ctm = Affine.translate(20f, 0f))), ctm = Affine.translate(3f, 0f))
        val wrapper = filterWrapper(group)
        val box = Rect(0f, 0f, 30f, 10f)

        val result = listOf<Renderable>(wrapper).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(group.nodeId))))

        val kept = assertIs<Container>(result.tree.single())
        assertEquals(filterGraph(), kept.effect)
        assertEquals(Affine.translate(3f, 0f), kept.ctm)
        val replaced = assertIs<Container>(kept.children.single())
        assertEquals(group.nodeId, replaced.nodeId)
        assertEquals(Affine.identity(), replaced.ctm)
        val marker = assertIs<SlotMarker>(replaced.children.single())
        assertEquals(slotA, marker.nodeId)
        assertEquals(SlotUnderlyingKind.Geometry, marker.underlyingKind)
        assertEquals(box, marker.bounds)
        assertEquals(box, result.elementBoxes[slotA])
        assertEquals(Affine.translate(3f, 0f), result.frames[slotA])
    }

    /** Several element slots on one element share its envelope, in order, then declaration. */
    @Test
    fun `replace_slots_on_one_element_order_then_declaration`() {
        val a = leaf()
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(a.nodeId), order = 1, declarationIndex = 0),
                splice(slotB, SpliceAnchor.Replace(a.nodeId), order = 0, declarationIndex = 2),
                splice(slotC, SpliceAnchor.Replace(a.nodeId), order = 0, declarationIndex = 1),
            )

        val result = listOf<Renderable>(a).spliceSlots(slots)

        val envelope = assertIs<Container>(result.tree.single())
        assertEquals(listOf(slotC, slotB, slotA), envelope.children.map { it.nodeId })
        assertEquals(mapOf(slotA to square, slotB to square, slotC to square), result.elementBoxes)
        assertEquals(mapOf(slotC to 0, slotB to 1, slotA to 2), result.paintIndex)
    }

    /** A group with no geometry falls back to its own bounds. */
    @Test
    fun `replace_empty_group_falls_back_to_group_bounds`() {
        val bounds = Rect(1f, 2f, 3f, 4f)
        val empty = group(emptyList()).copy(bounds = bounds)

        val result = listOf<Renderable>(empty).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(empty.nodeId))))

        val envelope = assertIs<Container>(result.tree.single())
        assertEquals(bounds, assertIs<SlotMarker>(envelope.children.single()).bounds)
        assertEquals(bounds, result.elementBoxes[slotA])
    }

    /** Zero-area children do not widen a group's box. */
    @Test
    fun `replace_group_drops_zero_area_children`() {
        val line = line(ctm = Affine.translate(20f, 0f))
        val group = group(listOf(leaf(), line))

        assertEquals(square, replacedBox(group, group.nodeId))
    }

    /** A group of only zero-area children keeps their geometry box, the same as the line replaced alone. */
    @Test
    fun `replace_zero_area_line_box_agrees_alone_and_in_group`() {
        val line = line()
        val group = group(listOf(line)).copy(bounds = Rect(-1f, -1f, 12f, 2f))

        assertEquals(Rect(0f, 0f, 10f, 0f), replacedBox(group, group.nodeId))
        assertEquals(Rect(0f, 0f, 10f, 0f), replacedBox(line, line.nodeId))
    }

    /** The union of a horizontal and a vertical line covers their spans and has area, without stroke. */
    @Test
    fun `replace_group_of_crossed_lines_box_is_their_union`() {
        val group = group(listOf(line(), verticalLine())).copy(bounds = Rect(-1f, -1f, 12f, 12f))

        assertEquals(Rect(0f, 0f, 10f, 10f), replacedBox(group, group.nodeId))
    }

    /** Two collinear horizontal lines union to the zero-height box of one line spanning both. */
    @Test
    fun `replace_group_of_collinear_lines_keeps_zero_height_union`() {
        val group = group(listOf(line(), line(ctm = Affine.translate(10f, 0f)))).copy(bounds = Rect(-1f, -1f, 22f, 2f))
        val spanning =
            line().copy(
                path = PathData(persistentListOf(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(20f, 0f))),
                bounds = Rect(-1f, -1f, 22f, 2f),
            )

        assertEquals(Rect(0f, 0f, 20f, 0f), replacedBox(group, group.nodeId))
        assertEquals(replacedBox(spanning, spanning.nodeId), replacedBox(group, group.nodeId))
    }

    /** An inner group of crossed lines does not widen a group that has area, the same as the lines ungrouped. */
    @Test
    fun `replace_nested_group_of_crossed_lines_does_not_widen_box`() {
        val shift = Affine.translate(20f, 0f)
        val nested = group(listOf(leaf(), group(listOf(line(), verticalLine()), ctm = shift)))
        val flat = group(listOf(leaf(), line(ctm = shift), verticalLine().withCtm(shift)))

        assertEquals(square, replacedBox(nested, nested.nodeId))
        assertEquals(replacedBox(flat, flat.nodeId), replacedBox(nested, nested.nodeId))
    }

    /** A group holding only an inner group with one line gives the same box as the line alone. */
    @Test
    fun `replace_group_of_group_with_one_line_matches_line_alone`() {
        val line = line()
        val outer = group(listOf(group(listOf(line)))).copy(bounds = Rect(-1f, -1f, 12f, 2f))

        assertEquals(Rect(0f, 0f, 10f, 0f), replacedBox(outer, outer.nodeId))
        assertEquals(replacedBox(line, line.nodeId), replacedBox(outer, outer.nodeId))
    }

    /** A rotated child contributes the box of its rotated corners. */
    @Test
    fun `replace_group_box_of_rotated_child_corners`() {
        val quarterTurn = Affine(0f, 1f, -1f, 0f, 0f, 0f)
        val group = group(listOf(leaf(ctm = quarterTurn)))

        assertEquals(Rect(-10f, 0f, 10f, 10f), replacedBox(group, group.nodeId))
    }

    /** Each nested ctm is applied once; the replaced group's own ctm stays on the envelope. */
    @Test
    fun `replace_nested_group_applies_each_ctm_once`() {
        val inner = group(listOf(leaf(ctm = Affine.translate(0f, 3f))), ctm = Affine.translate(5f, 0f))
        val outer = group(listOf(inner), ctm = Affine.translate(100f, 0f))

        val result = listOf<Renderable>(outer).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(outer.nodeId))))

        val envelope = assertIs<Container>(result.tree.single())
        assertEquals(Affine.translate(100f, 0f), envelope.ctm)
        assertEquals(Rect(5f, 3f, 10f, 10f), result.elementBoxes[slotA])
        assertEquals(Affine.translate(100f, 0f), result.frames[slotA])
    }

    /** Image children contribute `dst` and text children the em boxes of their letters to a group's box. */
    @Test
    fun `replace_group_unions_image_and_text_children`() {
        val group = group(listOf(image(Rect(20f, 0f, 5f, 5f)), text(Point(0f, 20f))))

        assertEquals(Rect(0f, 0f, 25f, 23f), replacedBox(group, group.nodeId))
    }

    /** A leaf replaced alone and the same leaf as a group's only child give the same box. */
    @Test
    fun `replace_box_agrees_between_leaf_and_single_child_group`() {
        val stroked = leaf().copy(bounds = Rect(-1f, -1f, 12f, 12f))
        val picture = image(Rect(2f, 3f, 4f, 5f))
        val label = text(Point(1f, 1f))

        for (node in listOf<Renderable>(stroked, picture, label)) {
            val group = group(listOf(node))
            assertEquals(replacedBox(node, node.nodeId), replacedBox(group, group.nodeId))
        }
        assertEquals(square, replacedBox(stroked, stroked.nodeId))
        assertEquals(picture.dst, replacedBox(picture, picture.nodeId))
        assertEquals(Rect(1f, -9f, 10f, 13f), replacedBox(label, label.nodeId))
        val textResult = listOf<Renderable>(label).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(label.nodeId))))
        val textEnvelope = assertIs<Container>(textResult.tree.single())
        assertEquals(SlotUnderlyingKind.Text, assertIs<SlotMarker>(textEnvelope.children.single()).underlyingKind)
    }

    /**
     * The parent's envelope consumes its subtree, so the child's element slot places
     * nothing and is reported in [SplicedTree.consumedAnchors].
     */
    @Test
    fun `replace_parent_and_child_reports_child_consumed`() {
        val child = leaf()
        val sibling = leaf(ctm = Affine.translate(20f, 0f))
        val parent = group(listOf(child, sibling))
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(parent.nodeId), declarationIndex = 0),
                splice(slotB, SpliceAnchor.Replace(child.nodeId), declarationIndex = 1),
            )

        val result = listOf<Renderable>(parent).spliceSlots(slots, inputTargets = setOf(parent.nodeId, child.nodeId))

        assertEquals(mapOf(slotB to parent.nodeId), result.consumedAnchors)
        assertTrue(result.missingAnchors.isEmpty())
        assertEquals(mapOf(slotA to Rect(0f, 0f, 30f, 10f)), result.elementBoxes)
        assertEquals(mapOf(parent.nodeId to 0, slotA to 1), result.paintIndex)
        assertEquals(setOf(slotA), result.frames.keys)
        val envelope = assertIs<Container>(result.tree.single())
        assertEquals(parent.nodeId, envelope.nodeId)
        assertEquals(listOf(slotA), envelope.children.map { it.nodeId })
    }

    /** Below and above a descendant of a replaced group are reported as consumed. */
    @Test
    fun `below_above_on_descendant_of_replaced_group_are_consumed`() {
        val child = leaf()
        val parent = group(listOf(child, leaf()))
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(parent.nodeId), declarationIndex = 0),
                splice(slotB, SpliceAnchor.Below(child.nodeId), declarationIndex = 1),
                splice(slotC, SpliceAnchor.Above(child.nodeId), declarationIndex = 2),
            )

        val result = listOf<Renderable>(parent).spliceSlots(slots, inputTargets = setOf(child.nodeId))

        assertEquals(mapOf(slotB to parent.nodeId, slotC to parent.nodeId), result.consumedAnchors)
        assertTrue(result.missingAnchors.isEmpty())
        assertEquals(setOf(slotA), result.elementBoxes.keys)
        assertEquals(mapOf(slotA to 0), result.paintIndex)
        assertEquals(setOf(slotA), result.frames.keys)
        val envelope = assertIs<Container>(result.tree.single())
        assertEquals(listOf(slotA), envelope.children.map { it.nodeId })
    }

    /** A single element holds no slot, so top-of lands just above it, outside its own mask, filter, clip and opacity. */
    @Test
    fun `topof_on_a_single_element_lands_just_above_it`() {
        val shift = Affine.translate(5f, 0f)
        val inner = leaf(ctm = shift)
        val elements =
            listOf(
                leaf(ctm = shift, clip = clipDefinition(), opacity = 0.5f),
                maskWrapper(inner),
                filterWrapper(inner),
                image(square),
                text(Point(0f, 0f)),
            )
        for (element in elements) {
            val next = leaf()
            val parentClip = clipDefinition(width = 8f)
            val parent = group(listOf(element, next), ctm = Affine.translate(3f, 0f), clip = parentClip)

            val result = listOf<Renderable>(parent).spliceSlots(listOf(splice(slotA, SpliceAnchor.TopOf(element.nodeId))))

            val kept = assertIs<Container>(result.tree.single())
            assertEquals(listOf(element.nodeId, slotA, next.nodeId), kept.children.map { it.nodeId })
            assertEquals(element, kept.children.first())
            assertEquals(SlotUnderlyingKind.Runtime, assertIs<SlotMarker>(kept.children[1]).underlyingKind)
            assertEquals(Affine.translate(3f, 0f), result.frames[slotA])
            assertEquals(listOf(parentClip), result.clipChains.getValue(slotA).map { it.clip })
            assertTrue(result.missingAnchors.isEmpty())
        }
    }

    /** Top-of and above a single element are one place, so order and declaration decide between them. */
    @Test
    fun `topof_and_above_a_single_element_share_one_order`() {
        val a = leaf()
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.TopOf(a.nodeId), order = 1, declarationIndex = 0),
                splice(slotB, SpliceAnchor.Above(a.nodeId), order = 0, declarationIndex = 1),
                splice(slotC, SpliceAnchor.TopOf(a.nodeId), order = 0, declarationIndex = 2),
            )

        val result = listOf<Renderable>(a).spliceSlots(slots)

        assertEquals(listOf(a.nodeId, slotB, slotC, slotA), result.tree.map { it.nodeId })
    }

    /** The slot that replaces a single element takes its place, and top-of stays just above it. */
    @Test
    fun `topof_on_a_replaced_single_element_lands_above_its_envelope`() {
        val a = leaf()
        val slots =
            listOf(
                splice(slotA, SpliceAnchor.Replace(a.nodeId)),
                splice(slotB, SpliceAnchor.TopOf(a.nodeId), declarationIndex = 1),
            )

        val result = listOf<Renderable>(a).spliceSlots(slots)

        assertEquals(listOf(a.nodeId, slotB), result.tree.map { it.nodeId })
        assertTrue(result.consumedAnchors.isEmpty())
        assertTrue(result.missingAnchors.isEmpty())
    }

    /** An empty group is a group, so the slot goes into it. */
    @Test
    fun `topof_on_an_empty_group_lands_inside_it`() {
        val g = group(emptyList(), ctm = Affine.translate(4f, 0f))

        val result = listOf<Renderable>(g).spliceSlots(listOf(splice(slotA, SpliceAnchor.TopOf(g.nodeId))))

        assertEquals(listOf(slotA), assertIs<Container>(result.tree.single()).children.map { it.nodeId })
        assertEquals(Affine.translate(4f, 0f), result.frames[slotA])
    }

    /** A slot under a transform without an inverse has no frame, whatever its anchor; the slot beside the group keeps its own. */
    @Test
    fun `a_transform_without_an_inverse_leaves_no_frame`() {
        val flat = Affine.scale(1f, 0f)
        val collapsing =
            listOf(
                Affine.scale(0f, 0f),
                flat,
                Affine.rotate(0.5f) * flat * Affine.rotate(0.3f),
                Affine(1f, 2f, 2f, 4f, 0f, 0f),
            )
        for (ctm in collapsing) {
            val child = leaf()
            val g = group(listOf(group(listOf(child), ctm = Affine.rotate(0.7f))), ctm = ctm)
            for (anchor in listOf(SpliceAnchor.Replace(child.nodeId), SpliceAnchor.Above(child.nodeId), SpliceAnchor.TopOf(g.nodeId))) {
                val slots = listOf(splice(slotA, anchor), splice(slotB, SpliceAnchor.Above(g.nodeId)))

                val result = listOf<Renderable>(g).spliceSlots(slots, fit = Affine.scale(2f, 2f))

                assertEquals(setOf(slotB), result.frames.keys, "$anchor under $ctm")
                assertTrue(result.missingAnchors.isEmpty())
                assertTrue(result.consumedAnchors.isEmpty())
            }
        }
    }

    /** A very small scale still has an inverse, so content in large units keeps its slot. */
    @Test
    fun `a_very_small_scale_keeps_the_frame`() {
        val tiny = Affine.scale(0.0001f, 0.0001f)
        val g = group(listOf(leaf()), ctm = tiny)

        val result = listOf<Renderable>(g).spliceSlots(listOf(splice(slotA, SpliceAnchor.TopOf(g.nodeId))))

        assertEquals(tiny, result.frames[slotA])
    }

    @Test
    fun `a_very_small_fit_does_not_move_the_frames`() {
        val fit = Affine.scale(0.0001f, 0.0001f)
        val g = group(listOf(leaf()), ctm = fit * Affine.translate(1000f, 0f))

        val result = listOf<Renderable>(g).spliceSlots(listOf(splice(slotA, SpliceAnchor.TopOf(g.nodeId))), fit = fit)

        assertEquals(1000f, assertNotNull(result.frames[slotA]).e, absoluteTolerance = 0.01f)
    }

    /** A canvas with no size collapses the fit, which says nothing about the groups: no slot loses its frame. */
    @Test
    fun `a_fit_without_an_inverse_keeps_the_frames`() {
        val nothing = Affine.scale(0f, 0f)
        val a = leaf(ctm = nothing)

        val result = listOf<Renderable>(a).spliceSlots(listOf(splice(slotA, SpliceAnchor.Above(a.nodeId))), fit = nothing)

        assertEquals(setOf(slotA), result.frames.keys)
    }

    private fun replacedBox(
        root: Renderable,
        target: NodeId,
    ): Rect? = listOf(root).spliceSlots(listOf(splice(slotA, SpliceAnchor.Replace(target)))).elementBoxes[slotA]

    /** The same-id mask wrapper projection builds around a masked element. */
    private fun maskWrapper(child: Renderable): Container =
        Container(
            nodeId = child.nodeId,
            ctm = child.ctm,
            children = persistentListOf(child.withCtm(Affine.identity())),
            bounds = child.localBounds,
            mask = MaskSpec(persistentListOf(leaf()), square, MaskType.LUMINANCE),
        )

    /** The same-id filter wrapper projection builds around a filtered element. */
    private fun filterWrapper(child: Renderable): Container =
        Container(
            nodeId = child.nodeId,
            ctm = child.ctm,
            children = persistentListOf(child.withCtm(Affine.identity())),
            bounds = child.localBounds,
            effect = filterGraph(),
        )

    private fun line(ctm: Affine = Affine.identity()): PathLike =
        leaf(ctm = ctm).copy(
            path = PathData(persistentListOf(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f))),
            bounds = Rect(-1f, -1f, 12f, 2f),
        )

    private fun verticalLine(): PathLike =
        leaf().copy(
            path = PathData(persistentListOf(PathCommand.MoveTo(5f, 0f), PathCommand.LineTo(5f, 10f))),
            bounds = Rect(4f, -1f, 2f, 12f),
        )

    private fun image(dst: Rect): ImageLike =
        ImageLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            source = ImageRef.Unresolved("about:blank"),
            dst = dst,
        )

    /** An "x" at [anchor]. */
    private fun text(anchor: Point): TextLike =
        TextLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            anchor = anchor,
            runs =
                persistentListOf(
                    ResolvedTextRun(
                        content = "x",
                        style =
                            ResolvedTextStyle(
                                fontFamily = null,
                                fontSize = 10f,
                                fontWeight = 400,
                                fontStyle = FontStyle.NORMAL,
                                textAnchor = TextAnchor.START,
                                fill = ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f)),
                            ),
                    ),
                ),
            textAnchor = TextAnchor.START,
            localBounds = Rect(-100f, -100f, 200f, 200f),
        )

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
