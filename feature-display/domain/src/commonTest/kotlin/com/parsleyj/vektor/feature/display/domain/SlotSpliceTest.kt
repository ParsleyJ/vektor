package com.parsleyj.vektor.feature.display.domain

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.scene.projection.ClipChild
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.FilterInputSpec
import com.parsleyj.vektor.scene.projection.FilterNodeSpec
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.SlotUnderlyingKind
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.withCtm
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
    private val square = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
    private val slotA = NodeId.mint()
    private val slotB = NodeId.mint()
    private val slotC = NodeId.mint()

    @Test
    fun `replace_wraps_leaf_in_envelope`() {
        val clip = clipDefinition()
        val leaf =
            leaf(ctm = Affine.translate(tx = 5f, ty = 0f), clip = clip, opacity = 0.5f, blendMode = BlendMode.Multiply)

        val result =
            listOf<Renderable>(
                element = leaf,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = leaf.nodeId))),
            )

        val envelope = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = leaf.nodeId, actual = envelope.nodeId)
        assertEquals(expected = leaf.ctm, actual = envelope.ctm)
        assertEquals(expected = clip, actual = envelope.clip)
        assertEquals(expected = 0.5f, actual = envelope.opacity)
        assertEquals(expected = BlendMode.Multiply, actual = envelope.blendMode)
        val marker = assertIs<SlotMarker>(value = envelope.children.single())
        assertEquals(expected = slotA, actual = marker.nodeId)
        assertEquals(expected = SlotUnderlyingKind.Geometry, actual = marker.underlyingKind)
        assertNull(actual = marker.node)
        assertEquals(expected = leaf.bounds, actual = marker.bounds)
        assertEquals(expected = leaf.bounds, actual = result.elementBoxes[slotA])
        assertTrue(actual = result.missingAnchors.isEmpty())
    }

    /** A stroked path's slot box is its geometry box, not the stroke-outset paint bounds. */
    @Test
    fun `replace_uses_geometry_box_without_stroke`() {
        val stroked = leaf().copy(bounds = Rect(x = -1f, y = -1f, width = 12f, height = 12f))

        val result =
            listOf<Renderable>(
                element = stroked,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = stroked.nodeId))),
            )

        val envelope = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = square, actual = assertIs<SlotMarker>(value = envelope.children.single()).bounds)
        assertEquals(expected = square, actual = envelope.bounds)
        assertEquals(expected = square, actual = result.elementBoxes[slotA])
    }

    /** A group's slot box is the union of its children's geometry boxes, not their stroke-outset bounds. */
    @Test
    fun `replace_group_uses_children_geometry_box_without_stroke`() {
        val stroked =
            leaf(
                ctm = Affine.translate(tx = 5f, ty = 0f),
            ).copy(bounds = Rect(x = -1f, y = -1f, width = 12f, height = 12f))
        val group =
            group(
                children = listOf(element = stroked),
            ).copy(bounds = Rect(x = 4f, y = -1f, width = 13f, height = 13f))
        val geometry = Rect(x = 5f, y = 0f, width = 10f, height = 10f)

        val result =
            listOf<Renderable>(
                element = group,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = group.nodeId))),
            )

        val envelope = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = geometry, actual = assertIs<SlotMarker>(value = envelope.children.single()).bounds)
        assertEquals(expected = geometry, actual = result.elementBoxes[slotA])
    }

    @Test
    fun `replace_keeps_group_effect_and_replaces_children`() {
        val child = leaf()
        val group =
            group(
                children = listOf(element = child),
                ctm = Affine.translate(tx = 3f, ty = 0f),
                opacity = 0.25f,
                effect = filterGraph(),
            )

        val result =
            listOf<Renderable>(
                element = group,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = group.nodeId))),
            )

        val kept = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = group.effect, actual = kept.effect)
        assertEquals(expected = 0.25f, actual = kept.opacity)
        assertEquals(expected = slotA, actual = assertIs<SlotMarker>(value = kept.children.single()).nodeId)
    }

    @Test
    fun `replace_inside_filter_wrapper_keeps_the_wrapper`() {
        val inner = leaf(ctm = Affine.identity())
        val wrapper = group(children = listOf(element = inner), effect = filterGraph()).copy(nodeId = inner.nodeId)

        val result =
            listOf<Renderable>(
                element = wrapper,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = inner.nodeId))),
            )

        val kept = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = wrapper.effect, actual = kept.effect)
        val envelope = assertIs<Container>(value = kept.children.single())
        assertEquals(expected = slotA, actual = assertIs<SlotMarker>(value = envelope.children.single()).nodeId)
    }

    @Test
    fun `below_above_topof_positions`() {
        val a = leaf()
        val b = leaf()
        val c = leaf()
        val g = group(children = listOf(b, c))
        val d = leaf()
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Below(target = a.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.Above(target = b.nodeId)),
                splice(id = slotC, anchor = SpliceAnchor.TopOf(group = g.nodeId)),
            )

        val result = listOf<Renderable>(a, g, d).spliceSlots(slots = slots)

        assertEquals(expected = listOf(slotA, a.nodeId, g.nodeId, d.nodeId), actual = result.tree.map { it.nodeId })
        val kept = assertIs<Container>(value = result.tree[2])
        assertEquals(expected = listOf(b.nodeId, slotB, c.nodeId, slotC), actual = kept.children.map { it.nodeId })
    }

    @Test
    fun `runtime_anchor_variants`() {
        val a = leaf()
        val g = group(children = listOf(element = leaf()), ctm = Affine.translate(tx = 4f, ty = 0f))
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Top),
                splice(id = slotB, anchor = SpliceAnchor.TopOf(group = g.nodeId)),
                splice(id = slotC, anchor = SpliceAnchor.Above(target = a.nodeId)),
            )

        val result = listOf<Renderable>(a, g).spliceSlots(slots = slots)

        assertEquals(expected = listOf(a.nodeId, slotC, g.nodeId, slotA), actual = result.tree.map { it.nodeId })
        result.tree
            .filterIsInstance<SlotMarker>()
            .forEach { assertEquals(expected = SlotUnderlyingKind.Runtime, actual = it.underlyingKind) }
        assertEquals(expected = Affine.identity(), actual = result.frames[slotA])
        assertEquals(expected = Affine.translate(tx = 4f, ty = 0f), actual = result.frames[slotB])
        assertEquals(expected = Affine.identity(), actual = result.frames[slotC])
        assertTrue(actual = result.elementBoxes.isEmpty())
    }

    @Test
    fun `ties_by_order_then_declaration`() {
        val a = leaf()
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Above(target = a.nodeId), order = 1, declarationIndex = 0),
                splice(id = slotB, anchor = SpliceAnchor.Above(target = a.nodeId), order = 0, declarationIndex = 2),
                splice(id = slotC, anchor = SpliceAnchor.Above(target = a.nodeId), order = 0, declarationIndex = 1),
            )

        val result = listOf<Renderable>(element = a).spliceSlots(slots = slots)

        assertEquals(expected = listOf(a.nodeId, slotC, slotB, slotA), actual = result.tree.map { it.nodeId })
    }

    @Test
    fun `unclipped_lifts_clips_to_siblings`() {
        val clip = clipDefinition()
        val target = leaf(clip = clipDefinition(width = 3f))
        val sibling = leaf()
        val g = group(children = listOf(target, sibling), clip = clip)

        val result =
            listOf<Renderable>(
                element = g,
            ).spliceSlots(
                slots =
                    listOf(
                        element =
                            splice(
                                id = slotA,
                                anchor = SpliceAnchor.Replace(target = target.nodeId),
                                unclipped = true,
                            ),
                    ),
            )

        val kept = assertIs<Container>(value = result.tree.single())
        assertNull(actual = kept.clip)
        val envelope = assertIs<Container>(value = kept.children[0])
        assertNull(actual = envelope.clip)
        val liftedSibling = assertIs<Container>(value = kept.children[1])
        assertEquals(expected = clip, actual = liftedSibling.clip)
        assertEquals(
            expected = sibling.nodeId,
            actual = assertIs<PathLike>(value = liftedSibling.children.single()).nodeId,
        )
        assertNull(actual = result.clipChains[slotA])
        assertTrue(actual = result.unliftableClips.isEmpty())
    }

    @Test
    fun `clipped_slot_keeps_clip_chain_outermost_first`() {
        val outer = clipDefinition()
        val inner = clipDefinition(width = 4f)
        val target = leaf(clip = inner)
        val g = group(children = listOf(element = target), clip = outer, ctm = Affine.translate(tx = 2f, ty = 0f))

        val result =
            listOf<Renderable>(
                element = g,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = target.nodeId))),
            )

        val chain = result.clipChains.getValue(key = slotA)
        assertEquals(expected = listOf(outer, inner), actual = chain.map { it.clip })
        assertEquals(
            expected =
                listOf(
                    Affine.translate(tx = 2f, ty = 0f),
                    Affine.translate(tx = 2f, ty = 0f),
                ),
            actual =
                chain.map {
                    it.frame
                },
        )
    }

    @Test
    fun `filter_ancestor_reports_unliftable`() {
        val clip = clipDefinition()
        val target = leaf()
        val sibling = leaf()
        val g = group(children = listOf(target, sibling), clip = clip, effect = filterGraph())

        val result =
            listOf<Renderable>(
                element = g,
            ).spliceSlots(
                slots =
                    listOf(
                        element =
                            splice(
                                id = slotA,
                                anchor = SpliceAnchor.Replace(target = target.nodeId),
                                unclipped = true,
                            ),
                    ),
            )

        val kept = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = clip, actual = kept.clip)
        assertEquals(expected = listOf(element = slotA), actual = result.unliftableClips)
        assertEquals(
            expected = listOf(element = clip),
            actual = result.clipChains.getValue(key = slotA).map { it.clip },
        )
    }

    @Test
    fun `missing_anchor_is_reported_and_not_inserted`() {
        val a = leaf()

        val result =
            listOf<Renderable>(
                element = a,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Below(target = NodeId.mint()))),
            )

        assertEquals(expected = listOf(element = slotA), actual = result.missingAnchors)
        assertTrue(actual = result.consumedAnchors.isEmpty())
        assertEquals(expected = listOf<Renderable>(element = a), actual = result.tree)
        assertTrue(actual = result.frames.isEmpty())
    }

    @Test
    fun `replaced_child_of_replaced_group_is_consumed_not_missing`() {
        val child = leaf()
        val g = group(children = listOf(child, leaf()))
        // The filter encloses a sibling, so the clip stays on the unclipped slot.
        val root = group(children = listOf(g, leaf()), clip = clipDefinition(), effect = filterGraph())
        val parent = splice(id = slotA, anchor = SpliceAnchor.Replace(target = g.nodeId), unclipped = true)
        val parentOnly = listOf<Renderable>(element = root).spliceSlots(slots = listOf(element = parent))
        assertEquals(expected = setOf(element = slotA), actual = parentOnly.clipChains.keys)
        assertEquals(expected = listOf(element = slotA), actual = parentOnly.unliftableClips)

        val result =
            listOf<Renderable>(element = root).spliceSlots(
                slots =
                    listOf(
                        parent,
                        splice(
                            id = slotB,
                            anchor = SpliceAnchor.Replace(target = child.nodeId),
                            declarationIndex = 1,
                            unclipped = true,
                        ),
                    ),
            )

        assertEquals(expected = mapOf(pair = slotB to g.nodeId), actual = result.consumedAnchors)
        assertTrue(actual = result.missingAnchors.isEmpty())
        assertEquals(expected = parentOnly.tree, actual = result.tree)
        assertEquals(expected = parentOnly.frames, actual = result.frames)
        assertEquals(expected = parentOnly.elementBoxes, actual = result.elementBoxes)
        assertEquals(expected = parentOnly.paintIndex, actual = result.paintIndex)
        assertEquals(expected = parentOnly.clipChains, actual = result.clipChains)
        assertEquals(expected = parentOnly.unliftableClips, actual = result.unliftableClips)
    }

    @Test
    fun `consumed_anchors_keep_declaration_order`() {
        val first = leaf()
        val second = leaf()
        val g = group(children = listOf(first, second))
        // Declared against paint order, tie-break order and marker id order.
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = g.nodeId)),
                splice(
                    id = slotC,
                    anchor = SpliceAnchor.Above(target = second.nodeId),
                    order = 1,
                    declarationIndex = 1,
                ),
                splice(id = slotB, anchor = SpliceAnchor.Below(target = first.nodeId), order = 0, declarationIndex = 2),
            )

        val result = listOf<Renderable>(element = g).spliceSlots(slots = slots)

        assertEquals(expected = listOf(slotC, slotB), actual = result.consumedAnchors.keys.toList())
    }

    @Test
    fun `below_and_above_a_descendant_of_a_replaced_group_are_consumed`() {
        val first = leaf()
        val second = leaf()
        val g = group(children = listOf(first, second))
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = g.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.Below(target = first.nodeId)),
                splice(id = slotC, anchor = SpliceAnchor.Above(target = second.nodeId)),
            )

        val result = listOf<Renderable>(element = g).spliceSlots(slots = slots)

        assertEquals(expected = mapOf(slotB to g.nodeId, slotC to g.nodeId), actual = result.consumedAnchors)
        assertTrue(actual = result.missingAnchors.isEmpty())
        assertEquals(
            expected =
                listOf(
                    element = slotA,
                ),
            actual =
                assertIs<Container>(value = result.tree.single()).children.map {
                    it.nodeId
                },
        )
    }

    @Test
    fun `grandchild_under_nested_replaced_groups_maps_to_the_outermost`() {
        val grandchild = leaf()
        val inner = group(children = listOf(element = grandchild))
        val outer = group(children = listOf(element = inner))
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = outer.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.Replace(target = inner.nodeId)),
                splice(id = slotC, anchor = SpliceAnchor.Above(target = grandchild.nodeId)),
            )

        val result = listOf<Renderable>(element = outer).spliceSlots(slots = slots)

        assertEquals(expected = mapOf(slotB to outer.nodeId, slotC to outer.nodeId), actual = result.consumedAnchors)
        assertTrue(actual = result.missingAnchors.isEmpty())
    }

    @Test
    fun `child_behind_a_same_id_wrapper_in_a_replaced_group_is_consumed`() {
        val inner = leaf()
        val wrapper = group(children = listOf(element = inner), effect = filterGraph()).copy(nodeId = inner.nodeId)
        val g = group(children = listOf(element = wrapper))
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = g.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.Replace(target = inner.nodeId)),
            )

        val result = listOf<Renderable>(element = g).spliceSlots(slots = slots)

        assertEquals(expected = mapOf(pair = slotB to g.nodeId), actual = result.consumedAnchors)
        assertTrue(actual = result.missingAnchors.isEmpty())
    }

    @Test
    fun `anchors_inside_a_replaced_group_behind_its_same_id_wrapper_map_to_the_group`() {
        val child = leaf()
        val g = group(children = listOf(element = child))
        val wrapper = group(children = listOf(element = g), effect = filterGraph()).copy(nodeId = g.nodeId)
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = g.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.Above(target = child.nodeId)),
                splice(id = slotC, anchor = SpliceAnchor.TopOf(group = g.nodeId)),
            )

        val result = listOf<Renderable>(element = wrapper).spliceSlots(slots = slots)

        assertEquals(expected = mapOf(slotB to g.nodeId, slotC to g.nodeId), actual = result.consumedAnchors)
        assertTrue(actual = result.missingAnchors.isEmpty())
        val kept = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = wrapper.effect, actual = kept.effect)
        assertEquals(
            expected =
                listOf(
                    element = slotA,
                ),
            actual =
                assertIs<Container>(value = kept.children.single()).children.map {
                    it.nodeId
                },
        )
    }

    @Test
    fun `top_of_a_replaced_group_is_consumed_by_the_group_itself`() {
        val g = group(children = listOf(element = leaf()))
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = g.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.TopOf(group = g.nodeId)),
            )

        val result = listOf<Renderable>(element = g).spliceSlots(slots = slots)

        assertEquals(expected = mapOf(pair = slotB to g.nodeId), actual = result.consumedAnchors)
        assertTrue(actual = result.missingAnchors.isEmpty())
        assertEquals(
            expected =
                listOf(
                    element = slotA,
                ),
            actual =
                assertIs<Container>(value = result.tree.single()).children.map {
                    it.nodeId
                },
        )
    }

    @Test
    fun `below_and_above_a_replaced_group_resolve_around_its_envelope`() {
        val g = group(children = listOf(element = leaf()))
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = g.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.Below(target = g.nodeId)),
                splice(id = slotC, anchor = SpliceAnchor.Above(target = g.nodeId)),
            )

        val result = listOf<Renderable>(element = g).spliceSlots(slots = slots)

        assertTrue(actual = result.consumedAnchors.isEmpty())
        assertTrue(actual = result.missingAnchors.isEmpty())
        assertEquals(expected = listOf(slotB, g.nodeId, slotC), actual = result.tree.map { it.nodeId })
    }

    @Test
    fun `anchor_under_a_group_two_slots_replace_maps_to_the_group`() {
        val child = leaf()
        val g = group(children = listOf(element = child))
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = g.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.Replace(target = g.nodeId), declarationIndex = 1),
                splice(id = slotC, anchor = SpliceAnchor.Below(target = child.nodeId), declarationIndex = 2),
            )

        val result = listOf<Renderable>(element = g).spliceSlots(slots = slots)

        assertEquals(expected = mapOf(pair = slotC to g.nodeId), actual = result.consumedAnchors)
        assertEquals(
            expected =
                listOf(
                    slotA,
                    slotB,
                ),
            actual =
                assertIs<Container>(value = result.tree.single()).children.map {
                    it.nodeId
                },
        )
    }

    @Test
    fun `missing_anchor_beside_a_replaced_group_stays_missing`() {
        val g = group(children = listOf(element = leaf()))
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = g.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.Below(target = NodeId.mint())),
            )

        val result = listOf<Renderable>(element = g).spliceSlots(slots = slots)

        assertEquals(expected = listOf(element = slotB), actual = result.missingAnchors)
        assertTrue(actual = result.consumedAnchors.isEmpty())
    }

    @Test
    fun `no_overlap_consumes_nothing`() {
        val child = leaf()
        val g = group(children = listOf(element = child))
        val other = leaf()
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = child.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.Replace(target = other.nodeId)),
                splice(id = slotC, anchor = SpliceAnchor.TopOf(group = g.nodeId)),
            )

        val result = listOf<Renderable>(g, other).spliceSlots(slots = slots)

        assertTrue(actual = result.consumedAnchors.isEmpty())
        assertTrue(actual = result.missingAnchors.isEmpty())
    }

    @Test
    fun `fit_is_carried_by_root_markers_and_excluded_from_frames`() {
        val fit = Affine.translate(tx = 10f, ty = 0f)
        val a = leaf(ctm = fit * Affine.translate(tx = 2f, ty = 0f))
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = a.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.Top),
            )

        val result = listOf<Renderable>(element = a).spliceSlots(slots = slots, fit = fit)

        assertEquals(expected = Affine.translate(tx = 2f, ty = 0f), actual = result.frames[slotA])
        assertEquals(expected = Affine.identity(), actual = result.frames[slotB])
        assertEquals(expected = fit, actual = assertIs<SlotMarker>(value = result.tree.last()).ctm)
    }

    @Test
    fun `paint_index_orders_markers_and_input_targets`() {
        val a = leaf()
        val b = leaf()
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Above(target = b.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.Below(target = a.nodeId)),
            )

        val result = listOf<Renderable>(a, b).spliceSlots(slots = slots, inputTargets = setOf(a.nodeId, b.nodeId))

        val index = result.paintIndex
        assertEquals(expected = 0, actual = index[slotB])
        assertTrue(actual = index.getValue(key = slotB) < index.getValue(key = a.nodeId))
        assertTrue(actual = index.getValue(key = a.nodeId) < index.getValue(key = b.nodeId))
        assertTrue(actual = index.getValue(key = b.nodeId) < index.getValue(key = slotA))
    }

    /** An element with its own mask keeps the same-id mask wrapper around its envelope. */
    @Test
    fun `replace_inside_mask_wrapper_keeps_the_wrapper`() {
        val inner = leaf(ctm = Affine.translate(tx = 5f, ty = 0f), opacity = 0.5f)
        val wrapper = maskWrapper(child = inner)

        val result =
            listOf<Renderable>(
                element = wrapper,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = inner.nodeId))),
            )

        val kept = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = inner.nodeId, actual = kept.nodeId)
        assertEquals(expected = wrapper.mask, actual = kept.mask)
        assertEquals(expected = Affine.translate(tx = 5f, ty = 0f), actual = kept.ctm)
        val envelope = assertIs<Container>(value = kept.children.single())
        assertEquals(expected = inner.nodeId, actual = envelope.nodeId)
        assertEquals(expected = Affine.identity(), actual = envelope.ctm)
        assertEquals(expected = 0.5f, actual = envelope.opacity)
        assertNull(actual = envelope.mask)
        assertEquals(expected = square, actual = envelope.bounds)
        val marker = assertIs<SlotMarker>(value = envelope.children.single())
        assertEquals(expected = slotA, actual = marker.nodeId)
        assertEquals(expected = Affine.identity(), actual = marker.ctm)
        assertEquals(expected = SlotUnderlyingKind.Geometry, actual = marker.underlyingKind)
        assertEquals(expected = square, actual = marker.bounds)
        assertEquals(expected = square, actual = result.elementBoxes[slotA])
        assertEquals(expected = Affine.translate(tx = 5f, ty = 0f), actual = result.frames[slotA])
        assertNull(actual = result.clipChains[slotA])
        assertTrue(actual = result.missingAnchors.isEmpty())
    }

    /** A mask wrapper around a filter wrapper (projection order) keeps both, mask outermost. */
    @Test
    fun `replace_inside_mask_and_filter_wrappers_keeps_both`() {
        val inner = leaf(ctm = Affine.translate(tx = 5f, ty = 0f))
        val masked = maskWrapper(child = filterWrapper(child = inner))

        val result =
            listOf<Renderable>(
                element = masked,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = inner.nodeId))),
            )

        val outer = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = masked.mask, actual = outer.mask)
        assertNull(actual = outer.effect)
        assertEquals(expected = Affine.translate(tx = 5f, ty = 0f), actual = outer.ctm)
        val filtered = assertIs<Container>(value = outer.children.single())
        assertEquals(expected = inner.nodeId, actual = filtered.nodeId)
        assertEquals(expected = filterGraph(), actual = filtered.effect)
        assertNull(actual = filtered.mask)
        assertEquals(expected = Affine.identity(), actual = filtered.ctm)
        val envelope = assertIs<Container>(value = filtered.children.single())
        assertNull(actual = envelope.effect)
        assertNull(actual = envelope.mask)
        assertEquals(expected = slotA, actual = assertIs<SlotMarker>(value = envelope.children.single()).nodeId)
        assertEquals(expected = square, actual = result.elementBoxes[slotA])
        assertEquals(expected = Affine.translate(tx = 5f, ty = 0f), actual = result.frames[slotA])
    }

    /** A group behind a same-id wrapper keeps the wrapper and its children become the markers. */
    @Test
    fun `replace_group_inside_filter_wrapper_keeps_the_wrapper`() {
        val group =
            group(
                children = listOf(leaf(), leaf(ctm = Affine.translate(tx = 20f, ty = 0f))),
                ctm = Affine.translate(tx = 3f, ty = 0f),
            )
        val wrapper = filterWrapper(child = group)
        val box = Rect(x = 0f, y = 0f, width = 30f, height = 10f)

        val result =
            listOf<Renderable>(
                element = wrapper,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = group.nodeId))),
            )

        val kept = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = filterGraph(), actual = kept.effect)
        assertEquals(expected = Affine.translate(tx = 3f, ty = 0f), actual = kept.ctm)
        val replaced = assertIs<Container>(value = kept.children.single())
        assertEquals(expected = group.nodeId, actual = replaced.nodeId)
        assertEquals(expected = Affine.identity(), actual = replaced.ctm)
        val marker = assertIs<SlotMarker>(value = replaced.children.single())
        assertEquals(expected = slotA, actual = marker.nodeId)
        assertEquals(expected = SlotUnderlyingKind.Geometry, actual = marker.underlyingKind)
        assertEquals(expected = box, actual = marker.bounds)
        assertEquals(expected = box, actual = result.elementBoxes[slotA])
        assertEquals(expected = Affine.translate(tx = 3f, ty = 0f), actual = result.frames[slotA])
    }

    /** Several element slots on one element share its envelope, in order, then declaration. */
    @Test
    fun `replace_slots_on_one_element_order_then_declaration`() {
        val a = leaf()
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = a.nodeId), order = 1, declarationIndex = 0),
                splice(id = slotB, anchor = SpliceAnchor.Replace(target = a.nodeId), order = 0, declarationIndex = 2),
                splice(id = slotC, anchor = SpliceAnchor.Replace(target = a.nodeId), order = 0, declarationIndex = 1),
            )

        val result = listOf<Renderable>(element = a).spliceSlots(slots = slots)

        val envelope = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = listOf(slotC, slotB, slotA), actual = envelope.children.map { it.nodeId })
        assertEquals(expected = mapOf(slotA to square, slotB to square, slotC to square), actual = result.elementBoxes)
        assertEquals(expected = mapOf(slotC to 0, slotB to 1, slotA to 2), actual = result.paintIndex)
    }

    /** A group with no geometry falls back to its own bounds. */
    @Test
    fun `replace_empty_group_falls_back_to_group_bounds`() {
        val bounds = Rect(x = 1f, y = 2f, width = 3f, height = 4f)
        val empty = group(children = emptyList()).copy(bounds = bounds)

        val result =
            listOf<Renderable>(
                element = empty,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = empty.nodeId))),
            )

        val envelope = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = bounds, actual = assertIs<SlotMarker>(value = envelope.children.single()).bounds)
        assertEquals(expected = bounds, actual = result.elementBoxes[slotA])
    }

    /** Zero-area children do not widen a group's box. */
    @Test
    fun `replace_group_drops_zero_area_children`() {
        val line = line(ctm = Affine.translate(tx = 20f, ty = 0f))
        val group = group(children = listOf(leaf(), line))

        assertEquals(expected = square, actual = replacedBox(root = group, target = group.nodeId))
    }

    /** A group of only zero-area children keeps their geometry box, the same as the line replaced alone. */
    @Test
    fun `replace_zero_area_line_box_agrees_alone_and_in_group`() {
        val line = line()
        val group =
            group(
                children = listOf(element = line),
            ).copy(bounds = Rect(x = -1f, y = -1f, width = 12f, height = 2f))

        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 10f, height = 0f),
            actual = replacedBox(root = group, target = group.nodeId),
        )
        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 10f, height = 0f),
            actual = replacedBox(root = line, target = line.nodeId),
        )
    }

    /** The union of a horizontal and a vertical line covers their spans and has area, without stroke. */
    @Test
    fun `replace_group_of_crossed_lines_box_is_their_union`() {
        val group =
            group(
                children = listOf(line(), verticalLine()),
            ).copy(bounds = Rect(x = -1f, y = -1f, width = 12f, height = 12f))

        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
            actual = replacedBox(root = group, target = group.nodeId),
        )
    }

    /** Two collinear horizontal lines union to the zero-height box of one line spanning both. */
    @Test
    fun `replace_group_of_collinear_lines_keeps_zero_height_union`() {
        val group =
            group(
                children = listOf(line(), line(ctm = Affine.translate(tx = 10f, ty = 0f))),
            ).copy(bounds = Rect(x = -1f, y = -1f, width = 22f, height = 2f))
        val spanning =
            line().copy(
                path =
                    PathData(
                        commands =
                            persistentListOf(
                                PathCommand.MoveTo(x = 0f, y = 0f),
                                PathCommand.LineTo(x = 20f, y = 0f),
                            ),
                    ),
                bounds = Rect(x = -1f, y = -1f, width = 22f, height = 2f),
            )

        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 20f, height = 0f),
            actual = replacedBox(root = group, target = group.nodeId),
        )
        assertEquals(
            expected = replacedBox(root = spanning, target = spanning.nodeId),
            actual = replacedBox(root = group, target = group.nodeId),
        )
    }

    /** An inner group of crossed lines does not widen a group that has area, the same as the lines ungrouped. */
    @Test
    fun `replace_nested_group_of_crossed_lines_does_not_widen_box`() {
        val shift = Affine.translate(tx = 20f, ty = 0f)
        val nested = group(children = listOf(leaf(), group(children = listOf(line(), verticalLine()), ctm = shift)))
        val flat = group(children = listOf(leaf(), line(ctm = shift), verticalLine().withCtm(ctm = shift)))

        assertEquals(expected = square, actual = replacedBox(root = nested, target = nested.nodeId))
        assertEquals(
            expected = replacedBox(root = flat, target = flat.nodeId),
            actual = replacedBox(root = nested, target = nested.nodeId),
        )
    }

    /** A group holding only an inner group with one line gives the same box as the line alone. */
    @Test
    fun `replace_group_of_group_with_one_line_matches_line_alone`() {
        val line = line()
        val outer =
            group(
                children = listOf(element = group(children = listOf(element = line))),
            ).copy(bounds = Rect(x = -1f, y = -1f, width = 12f, height = 2f))

        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 10f, height = 0f),
            actual = replacedBox(root = outer, target = outer.nodeId),
        )
        assertEquals(
            expected = replacedBox(root = line, target = line.nodeId),
            actual = replacedBox(root = outer, target = outer.nodeId),
        )
    }

    /** A rotated child contributes the box of its rotated corners. */
    @Test
    fun `replace_group_box_of_rotated_child_corners`() {
        val quarterTurn = Affine(a = 0f, b = 1f, c = -1f, d = 0f, e = 0f, f = 0f)
        val group = group(children = listOf(element = leaf(ctm = quarterTurn)))

        assertEquals(
            expected = Rect(x = -10f, y = 0f, width = 10f, height = 10f),
            actual = replacedBox(root = group, target = group.nodeId),
        )
    }

    /** Each nested ctm is applied once; the replaced group's own ctm stays on the envelope. */
    @Test
    fun `replace_nested_group_applies_each_ctm_once`() {
        val inner =
            group(
                children = listOf(element = leaf(ctm = Affine.translate(tx = 0f, ty = 3f))),
                ctm = Affine.translate(tx = 5f, ty = 0f),
            )
        val outer = group(children = listOf(element = inner), ctm = Affine.translate(tx = 100f, ty = 0f))

        val result =
            listOf<Renderable>(
                element = outer,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = outer.nodeId))),
            )

        val envelope = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = Affine.translate(tx = 100f, ty = 0f), actual = envelope.ctm)
        assertEquals(expected = Rect(x = 5f, y = 3f, width = 10f, height = 10f), actual = result.elementBoxes[slotA])
        assertEquals(expected = Affine.translate(tx = 100f, ty = 0f), actual = result.frames[slotA])
    }

    /** Image children contribute `dst` and text children the em boxes of their letters to a group's box. */
    @Test
    fun `replace_group_unions_image_and_text_children`() {
        val group =
            group(
                children =
                    listOf(
                        image(dst = Rect(x = 20f, y = 0f, width = 5f, height = 5f)),
                        text(anchor = Point(x = 0f, y = 20f)),
                    ),
            )

        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 25f, height = 23f),
            actual = replacedBox(root = group, target = group.nodeId),
        )
    }

    /** A leaf replaced alone and the same leaf as a group's only child give the same box. */
    @Test
    fun `replace_box_agrees_between_leaf_and_single_child_group`() {
        val stroked = leaf().copy(bounds = Rect(x = -1f, y = -1f, width = 12f, height = 12f))
        val picture = image(dst = Rect(x = 2f, y = 3f, width = 4f, height = 5f))
        val label = text(anchor = Point(x = 1f, y = 1f))

        for (node in listOf<Renderable>(stroked, picture, label)) {
            val group = group(children = listOf(element = node))
            assertEquals(
                expected = replacedBox(root = node, target = node.nodeId),
                actual = replacedBox(root = group, target = group.nodeId),
            )
        }
        assertEquals(expected = square, actual = replacedBox(root = stroked, target = stroked.nodeId))
        assertEquals(expected = picture.dst, actual = replacedBox(root = picture, target = picture.nodeId))
        assertEquals(
            expected = Rect(x = 1f, y = -9f, width = 10f, height = 13f),
            actual = replacedBox(root = label, target = label.nodeId),
        )
        val textResult =
            listOf<Renderable>(
                element = label,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = label.nodeId))),
            )
        val textEnvelope = assertIs<Container>(value = textResult.tree.single())
        assertEquals(
            expected = SlotUnderlyingKind.Text,
            actual = assertIs<SlotMarker>(value = textEnvelope.children.single()).underlyingKind,
        )
    }

    /**
     * The parent's envelope consumes its subtree, so the child's element slot places
     * nothing and is reported in [SplicedTree.consumedAnchors].
     */
    @Test
    fun `replace_parent_and_child_reports_child_consumed`() {
        val child = leaf()
        val sibling = leaf(ctm = Affine.translate(tx = 20f, ty = 0f))
        val parent = group(children = listOf(child, sibling))
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = parent.nodeId), declarationIndex = 0),
                splice(id = slotB, anchor = SpliceAnchor.Replace(target = child.nodeId), declarationIndex = 1),
            )

        val result =
            listOf<Renderable>(
                element = parent,
            ).spliceSlots(slots = slots, inputTargets = setOf(parent.nodeId, child.nodeId))

        assertEquals(expected = mapOf(pair = slotB to parent.nodeId), actual = result.consumedAnchors)
        assertTrue(actual = result.missingAnchors.isEmpty())
        assertEquals(
            expected = mapOf(pair = slotA to Rect(x = 0f, y = 0f, width = 30f, height = 10f)),
            actual = result.elementBoxes,
        )
        assertEquals(expected = mapOf(parent.nodeId to 0, slotA to 1), actual = result.paintIndex)
        assertEquals(expected = setOf(element = slotA), actual = result.frames.keys)
        val envelope = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = parent.nodeId, actual = envelope.nodeId)
        assertEquals(expected = listOf(element = slotA), actual = envelope.children.map { it.nodeId })
    }

    /** Below and above a descendant of a replaced group are reported as consumed. */
    @Test
    fun `below_above_on_descendant_of_replaced_group_are_consumed`() {
        val child = leaf()
        val parent = group(children = listOf(child, leaf()))
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = parent.nodeId), declarationIndex = 0),
                splice(id = slotB, anchor = SpliceAnchor.Below(target = child.nodeId), declarationIndex = 1),
                splice(id = slotC, anchor = SpliceAnchor.Above(target = child.nodeId), declarationIndex = 2),
            )

        val result =
            listOf<Renderable>(
                element = parent,
            ).spliceSlots(slots = slots, inputTargets = setOf(element = child.nodeId))

        assertEquals(expected = mapOf(slotB to parent.nodeId, slotC to parent.nodeId), actual = result.consumedAnchors)
        assertTrue(actual = result.missingAnchors.isEmpty())
        assertEquals(expected = setOf(element = slotA), actual = result.elementBoxes.keys)
        assertEquals(expected = mapOf(pair = slotA to 0), actual = result.paintIndex)
        assertEquals(expected = setOf(element = slotA), actual = result.frames.keys)
        val envelope = assertIs<Container>(value = result.tree.single())
        assertEquals(expected = listOf(element = slotA), actual = envelope.children.map { it.nodeId })
    }

    /** A single element holds no slot, so top-of lands just above it, outside its own mask, filter, clip and opacity. */
    @Test
    fun `topof_on_a_single_element_lands_just_above_it`() {
        val shift = Affine.translate(tx = 5f, ty = 0f)
        val inner = leaf(ctm = shift)
        val elements =
            listOf(
                leaf(ctm = shift, clip = clipDefinition(), opacity = 0.5f),
                maskWrapper(child = inner),
                filterWrapper(child = inner),
                image(dst = square),
                text(anchor = Point(x = 0f, y = 0f)),
            )
        for (element in elements) {
            val next = leaf()
            val parentClip = clipDefinition(width = 8f)
            val parent =
                group(children = listOf(element, next), ctm = Affine.translate(tx = 3f, ty = 0f), clip = parentClip)

            val result =
                listOf<Renderable>(
                    element = parent,
                ).spliceSlots(
                    slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.TopOf(group = element.nodeId))),
                )

            val kept = assertIs<Container>(value = result.tree.single())
            assertEquals(
                expected = listOf(element.nodeId, slotA, next.nodeId),
                actual = kept.children.map { it.nodeId },
            )
            assertEquals(expected = element, actual = kept.children.first())
            assertEquals(
                expected = SlotUnderlyingKind.Runtime,
                actual = assertIs<SlotMarker>(value = kept.children[1]).underlyingKind,
            )
            assertEquals(expected = Affine.translate(tx = 3f, ty = 0f), actual = result.frames[slotA])
            assertEquals(
                expected = listOf(element = parentClip),
                actual = result.clipChains.getValue(key = slotA).map { it.clip },
            )
            assertTrue(actual = result.missingAnchors.isEmpty())
        }
    }

    /** Top-of and above a single element are one place, so order and declaration decide between them. */
    @Test
    fun `topof_and_above_a_single_element_share_one_order`() {
        val a = leaf()
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.TopOf(group = a.nodeId), order = 1, declarationIndex = 0),
                splice(id = slotB, anchor = SpliceAnchor.Above(target = a.nodeId), order = 0, declarationIndex = 1),
                splice(id = slotC, anchor = SpliceAnchor.TopOf(group = a.nodeId), order = 0, declarationIndex = 2),
            )

        val result = listOf<Renderable>(element = a).spliceSlots(slots = slots)

        assertEquals(expected = listOf(a.nodeId, slotB, slotC, slotA), actual = result.tree.map { it.nodeId })
    }

    /** The slot that replaces a single element takes its place, and top-of stays just above it. */
    @Test
    fun `topof_on_a_replaced_single_element_lands_above_its_envelope`() {
        val a = leaf()
        val slots =
            listOf(
                splice(id = slotA, anchor = SpliceAnchor.Replace(target = a.nodeId)),
                splice(id = slotB, anchor = SpliceAnchor.TopOf(group = a.nodeId), declarationIndex = 1),
            )

        val result = listOf<Renderable>(element = a).spliceSlots(slots = slots)

        assertEquals(expected = listOf(a.nodeId, slotB), actual = result.tree.map { it.nodeId })
        assertTrue(actual = result.consumedAnchors.isEmpty())
        assertTrue(actual = result.missingAnchors.isEmpty())
    }

    /** An empty group is a group, so the slot goes into it. */
    @Test
    fun `topof_on_an_empty_group_lands_inside_it`() {
        val g = group(children = emptyList(), ctm = Affine.translate(tx = 4f, ty = 0f))

        val result =
            listOf<Renderable>(
                element = g,
            ).spliceSlots(slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.TopOf(group = g.nodeId))))

        assertEquals(
            expected =
                listOf(
                    element = slotA,
                ),
            actual =
                assertIs<Container>(value = result.tree.single()).children.map {
                    it.nodeId
                },
        )
        assertEquals(expected = Affine.translate(tx = 4f, ty = 0f), actual = result.frames[slotA])
    }

    /** A slot under a transform without an inverse has no frame, whatever its anchor; the slot beside the group keeps its own. */
    @Test
    fun `a_transform_without_an_inverse_leaves_no_frame`() {
        val flat = Affine.scale(sx = 1f, sy = 0f)
        val collapsing =
            listOf(
                Affine.scale(sx = 0f, sy = 0f),
                flat,
                Affine.rotate(radians = 0.5f) * flat * Affine.rotate(radians = 0.3f),
                Affine(a = 1f, b = 2f, c = 2f, d = 4f, e = 0f, f = 0f),
            )
        for (ctm in collapsing) {
            val child = leaf()
            val g =
                group(
                    children =
                        listOf(
                            element = group(children = listOf(element = child), ctm = Affine.rotate(radians = 0.7f)),
                        ),
                    ctm = ctm,
                )
            for (anchor in listOf(
                SpliceAnchor.Replace(target = child.nodeId),
                SpliceAnchor.Above(target = child.nodeId),
                SpliceAnchor.TopOf(group = g.nodeId),
            )) {
                val slots =
                    listOf(
                        splice(id = slotA, anchor = anchor),
                        splice(id = slotB, anchor = SpliceAnchor.Above(target = g.nodeId)),
                    )

                val result =
                    listOf<Renderable>(
                        element = g,
                    ).spliceSlots(slots = slots, fit = Affine.scale(sx = 2f, sy = 2f))

                assertEquals(
                    expected = setOf(element = slotB),
                    actual = result.frames.keys,
                    message = "$anchor under $ctm",
                )
                assertTrue(actual = result.missingAnchors.isEmpty())
                assertTrue(actual = result.consumedAnchors.isEmpty())
            }
        }
    }

    /** A very small scale still has an inverse, so content in large units keeps its slot. */
    @Test
    fun `a_very_small_scale_keeps_the_frame`() {
        val tiny = Affine.scale(sx = 0.0001f, sy = 0.0001f)
        val g = group(children = listOf(element = leaf()), ctm = tiny)

        val result =
            listOf<Renderable>(
                element = g,
            ).spliceSlots(slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.TopOf(group = g.nodeId))))

        assertEquals(expected = tiny, actual = result.frames[slotA])
    }

    @Test
    fun `a_very_small_fit_does_not_move_the_frames`() {
        val fit = Affine.scale(sx = 0.0001f, sy = 0.0001f)
        val g = group(children = listOf(element = leaf()), ctm = fit * Affine.translate(tx = 1000f, ty = 0f))

        val result =
            listOf<Renderable>(
                element = g,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.TopOf(group = g.nodeId))),
                fit = fit,
            )

        assertEquals(
            expected = 1000f,
            actual = assertNotNull(actual = result.frames[slotA]).e,
            absoluteTolerance = 0.01f,
        )
    }

    /** A canvas with no size collapses the fit, which says nothing about the groups: no slot loses its frame. */
    @Test
    fun `a_fit_without_an_inverse_keeps_the_frames`() {
        val nothing = Affine.scale(sx = 0f, sy = 0f)
        val a = leaf(ctm = nothing)

        val result =
            listOf<Renderable>(
                element = a,
            ).spliceSlots(
                slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Above(target = a.nodeId))),
                fit = nothing,
            )

        assertEquals(expected = setOf(element = slotA), actual = result.frames.keys)
    }

    private fun replacedBox(
        root: Renderable,
        target: NodeId,
    ): Rect? =
        listOf(
            element = root,
        ).spliceSlots(
            slots = listOf(element = splice(id = slotA, anchor = SpliceAnchor.Replace(target = target))),
        ).elementBoxes[slotA]

    /** The same-id mask wrapper projection builds around a masked element. */
    private fun maskWrapper(child: Renderable): Container =
        Container(
            nodeId = child.nodeId,
            ctm = child.ctm,
            children = persistentListOf(child.withCtm(ctm = Affine.identity())),
            bounds = child.localBounds,
            mask = MaskSpec(content = persistentListOf(leaf()), region = square, maskType = MaskType.LUMINANCE),
        )

    /** The same-id filter wrapper projection builds around a filtered element. */
    private fun filterWrapper(child: Renderable): Container =
        Container(
            nodeId = child.nodeId,
            ctm = child.ctm,
            children = persistentListOf(child.withCtm(ctm = Affine.identity())),
            bounds = child.localBounds,
            effect = filterGraph(),
        )

    private fun line(ctm: Affine = Affine.identity()): PathLike =
        leaf(ctm = ctm).copy(
            path =
                PathData(
                    commands =
                        persistentListOf(
                            PathCommand.MoveTo(x = 0f, y = 0f),
                            PathCommand.LineTo(x = 10f, y = 0f),
                        ),
                ),
            bounds = Rect(x = -1f, y = -1f, width = 12f, height = 2f),
        )

    private fun verticalLine(): PathLike =
        leaf().copy(
            path =
                PathData(
                    commands =
                        persistentListOf(
                            PathCommand.MoveTo(x = 5f, y = 0f),
                            PathCommand.LineTo(x = 5f, y = 10f),
                        ),
                ),
            bounds = Rect(x = 4f, y = -1f, width = 2f, height = 12f),
        )

    private fun image(dst: Rect): ImageLike =
        ImageLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            source = ImageRef.Unresolved(href = "about:blank"),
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
                                fill = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
                            ),
                    ),
                ),
            textAnchor = TextAnchor.START,
            localBounds = Rect(x = -100f, y = -100f, width = 200f, height = 200f),
        )

    private fun splice(
        id: NodeId,
        anchor: SpliceAnchor,
        order: Int = 0,
        declarationIndex: Int = 0,
        unclipped: Boolean = false,
    ): SlotSplice =
        SlotSplice(
            markerId = id,
            anchor = anchor,
            order = order,
            declarationIndex = declarationIndex,
            unclipped = unclipped,
        )

    private fun leaf(
        ctm: Affine = Affine.identity(),
        clip: ClipDefinition? = null,
        opacity: Float = 1f,
        blendMode: BlendMode = BlendMode.Normal,
    ): PathLike =
        PathLike(
            nodeId = NodeId.mint(),
            ctm = ctm,
            path = squarePath(size = 10f),
            fill = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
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
        ClipDefinition(
            children =
                persistentListOf(
                    ClipChild(path = squarePath(size = width), ctm = Affine.identity(), fillRule = FillRule.NonZero),
                ),
        )

    private fun filterGraph(): FilterGraphSpec =
        FilterGraphSpec(
            nodes =
                persistentListOf(
                    FilterNodeSpec(
                        op = RenderEffectSpec.Blur(radius = 1f),
                        inputs = persistentListOf(FilterInputSpec.SourceGraphic),
                    ),
                ),
        )

    private fun squarePath(size: Float): PathData =
        PathData(
            commands =
                persistentListOf(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = size, y = 0f),
                    PathCommand.LineTo(x = size, y = size),
                    PathCommand.LineTo(x = 0f, y = size),
                    PathCommand.Close,
                ),
        )
}
