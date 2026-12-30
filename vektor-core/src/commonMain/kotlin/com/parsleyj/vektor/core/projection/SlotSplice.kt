package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.internal.domain.inverseOrNull
import com.parsleyj.vektor.core.geometry.internal.domain.isCollapsed
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.path.internal.domain.pathTightBounds
import com.parsleyj.vektor.core.projection.internal.domain.geometryChildren
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

// Slot splice: inserts SlotMarkers into a canvas tree, with no reprojection.

/** Where a slot's marker goes, relative to an element of the tree. */
public sealed interface SpliceAnchor {
    /** The element [target] is replaced by an envelope holding the marker. */
    public data class Replace(
        val target: NodeId,
    ) : SpliceAnchor

    /** The marker is painted just below [target], in its parent's frame. */
    public data class Below(
        val target: NodeId,
    ) : SpliceAnchor

    /** The marker is painted just above [target], in its parent's frame. */
    public data class Above(
        val target: NodeId,
    ) : SpliceAnchor

    /**
     * The marker is painted above everything [group] paints, in the innermost group that can hold
     * it. A group holds it above its children, in its child frame. A single element (a shape with
     * or without markers, an image, a text) holds no slot, so the marker goes where [Above] puts
     * it: in the parent's frame, outside the element's own clip, mask, filter and opacity.
     */
    public data class TopOf(
        val group: NodeId,
    ) : SpliceAnchor

    /** The marker is painted above the whole document, in root user space. */
    public data object Top : SpliceAnchor
}

/**
 * One slot to splice. [markerId] is the id of the inserted [SlotMarker]. Slots at the same
 * place are painted in ascending [order], ties in ascending [declarationIndex]; for a single
 * element, [SpliceAnchor.Above] and [SpliceAnchor.TopOf] are the same place. An [unclipped]
 * slot escapes the clip paths of its element and its ancestors.
 */
public data class SlotSplice(
    val markerId: NodeId,
    /** Where the marker is inserted. */
    val anchor: SpliceAnchor,
    val order: Int,
    val declarationIndex: Int,
    val unclipped: Boolean,
)

/** A clip definition with the template-space transform of the space it is expressed in. */
public data class FramedClip(
    /** The clip as projected. */
    val clip: ClipDefinition,
    /** The template-space CTM of the space [clip] is expressed in. */
    val frame: Affine,
)

/**
 * The result of [spliceSlots]. Frames are template space: the root fit passed to [spliceSlots]
 * is not part of them.
 */
public data class SplicedTree(
    /** The canvas tree with the markers and envelopes spliced in. */
    val tree: List<Renderable>,
    /**
     * markerId to the template-space CTM of the slot's frame. A marker under a transform without
     * an inverse, such as `scale(0)`, is in [tree] but has no frame: nothing under it is visible.
     */
    val frames: Map<NodeId, Affine>,
    /** markerId to the replaced element's own bounds (the default slot box), element slots only. */
    val elementBoxes: Map<NodeId, Rect>,
    /** Marker id or input-target id to its position in paint order (0 is the bottom). */
    val paintIndex: Map<NodeId, Int>,
    /** markerId to the clips still applied to the marker, outermost first; absent when none. */
    val clipChains: Map<NodeId, List<FramedClip>>,
    /**
     * The other markers that are not inserted, in declaration order: the anchor is not in the
     * tree, or is a [SpliceAnchor.Replace] of a [SlotMarker]. A marker in [consumedAnchors] is
     * not listed here.
     */
    val missingAnchors: List<NodeId>,
    /**
     * markerId to the id of the [SpliceAnchor.Replace]d element whose envelope swallowed the
     * marker's anchor, in declaration order; these markers are not inserted. The anchor is a
     * descendant of that element, including through same-id mask or filter wrappers, so it is in
     * the tree but replaced along with its ancestor. For a [SpliceAnchor.TopOf] slot on the
     * replaced group itself, the value is the anchor itself: the envelope keeps no children to
     * paint above. When replaced elements nest, the value is the outermost one.
     */
    val consumedAnchors: Map<NodeId, NodeId>,
    /** Unclipped markers whose clip could not be lifted because a filter encloses sibling content. */
    val unliftableClips: List<NodeId>,
)

/**
 * Splice [slots] into this canvas tree.
 *
 * - A [SpliceAnchor.Replace] slot turns its element's leaf into an envelope: a [Container]
 *   with the leaf's own ctm, clip, opacity and blend, holding the markers. A leaf wrapped by a
 *   mask or filter keeps those wrappers around the envelope. A group keeps its own clip, mask,
 *   filter, opacity and blend, and its children are replaced.
 * - Every other anchor inserts a runtime marker ([SlotUnderlyingKind.Runtime]).
 * - An unclipped slot lifts the clips of its element and ancestors onto the sibling content, so
 *   the slot escapes them. A clip stays when lifting it would put a wrapper inside a filter; the
 *   marker is then in [SplicedTree.unliftableClips]. Masks, opacity and blend are never lifted.
 *
 * [fit] is the transform already composed into each root's ctm; root-level markers carry it so
 * they sit in the same space as the roots, and frames exclude it. [inputTargets] are element
 * ids that get a [SplicedTree.paintIndex] alongside the markers.
 *
 * An anchor id resolves to the first node with that id in paint order. Ids inside `<use>`
 * instances are not addressable.
 */
public fun List<Renderable>.spliceSlots(
    slots: List<SlotSplice>,
    inputTargets: Set<NodeId> = emptySet(),
    fit: Affine = Affine.identity(),
): SplicedTree {
    val insertion = MarkerInsertion(slots, fit)
    val inserted = insertion.insert(this)
    val unclippedIds =
        slots
            .filter { slot -> slot.unclipped && slot.markerId in insertion.resolved }
            .mapTo(LinkedHashSet()) { slot -> slot.markerId }
    val lifter = ClipLifter(unclippedIds)
    val lifted =
        if (unclippedIds.isEmpty()) {
            inserted
        } else {
            lifter.lift(inserted)
        }
    // A canvas without a size collapses the fit; that is no reason to leave a slot out.
    val walk = PaintWalk(insertion.resolved, inputTargets, framesCollapsed = fit.isCollapsed)
    // A fit without a size has no inverse; the frames then stay in tree space.
    walk.walk(lifted, fit.inverseOrNull() ?: Affine.identity())
    val unresolved = slots.filter { slot -> slot.markerId !in insertion.resolved }
    val consumedAnchors = LinkedHashMap<NodeId, NodeId>()
    for (slot in unresolved) {
        val replaced = slot.anchor.targetId()?.let { id -> insertion.consumedBy[id] }
        if (replaced != null) {
            consumedAnchors[slot.markerId] = replaced
        }
    }
    return SplicedTree(
        tree = lifted,
        frames = walk.frames,
        elementBoxes = insertion.elementBoxes,
        paintIndex = walk.paintIndex,
        clipChains = walk.clipChains,
        missingAnchors = unresolved.map { slot -> slot.markerId }.filter { id -> id !in consumedAnchors },
        consumedAnchors = consumedAnchors,
        unliftableClips = lifter.unliftable.toList(),
    )
}

/** The element id this anchor names, or `null` for [SpliceAnchor.Top]. */
private fun SpliceAnchor.targetId(): NodeId? =
    when (this) {
        is SpliceAnchor.Replace -> target
        is SpliceAnchor.Below -> target
        is SpliceAnchor.Above -> target
        is SpliceAnchor.TopOf -> group
        SpliceAnchor.Top -> null
    }

/**
 * Whether this node can hold a slot above its children. A single element can't: it is a leaf, or
 * a [Container] that holds its own parts under its own node id, for its effects or its markers.
 */
private val Renderable.isGroup: Boolean
    get() =
        when (this) {
            is Container -> children.all { child -> child.nodeId != nodeId || child.isGroup }

            is PathLike,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> false
        }

/** The paint order of slots at one place, bottom first. */
private val PLACE_ORDER: Comparator<SlotSplice> = compareBy<SlotSplice> { it.order }.thenBy { it.declarationIndex }

/** Pass 1: inserts markers and envelopes. */
private class MarkerInsertion(
    slots: List<SlotSplice>,
    private val fit: Affine,
) {
    val resolved: MutableSet<NodeId> = LinkedHashSet()
    val elementBoxes: MutableMap<NodeId, Rect> = LinkedHashMap()

    /** Anchor id inside a replaced element to that element's id; the outermost replacement wins. */
    val consumedBy: MutableMap<NodeId, NodeId> = HashMap()

    private val replace: MutableMap<NodeId, MutableList<SlotSplice>> = LinkedHashMap()
    private val below: MutableMap<NodeId, MutableList<SlotSplice>> = LinkedHashMap()
    private val above: MutableMap<NodeId, MutableList<SlotSplice>> = LinkedHashMap()
    private val topOf: MutableMap<NodeId, MutableList<SlotSplice>> = LinkedHashMap()
    private val top: MutableList<SlotSplice> = ArrayList()
    private val targets: MutableSet<NodeId> = HashSet()
    private val consumed: MutableSet<NodeId> = HashSet()

    init {
        for (slot in slots.sortedWith(PLACE_ORDER)) {
            when (val anchor = slot.anchor) {
                is SpliceAnchor.Replace -> {
                    replace.getOrPut(anchor.target) { ArrayList() } += slot
                    targets += anchor.target
                }

                is SpliceAnchor.Below -> {
                    below.getOrPut(anchor.target) { ArrayList() } += slot
                    targets += anchor.target
                }

                is SpliceAnchor.Above -> {
                    above.getOrPut(anchor.target) { ArrayList() } += slot
                    targets += anchor.target
                }

                is SpliceAnchor.TopOf -> {
                    topOf.getOrPut(anchor.group) { ArrayList() } += slot
                    targets += anchor.group
                }

                SpliceAnchor.Top -> {
                    top += slot
                }
            }
        }
    }

    fun insert(roots: List<Renderable>): List<Renderable> {
        val body = rewriteList(roots, fit)
        return body + top.map { slot -> runtimeMarker(slot, fit) }
    }

    private fun rewriteList(
        nodes: List<Renderable>,
        markerCtm: Affine,
    ): List<Renderable> {
        val out = ArrayList<Renderable>(nodes.size)
        for (node in nodes) {
            val id = node.nodeId
            if (id in targets && consumed.add(id)) {
                below[id]?.forEach { slot -> out += runtimeMarker(slot, markerCtm) }
                out += rewriteTarget(node)
                slotsAbove(node).forEach { slot -> out += runtimeMarker(slot, markerCtm) }
            } else {
                out += rewriteChildren(node, emptyList())
            }
        }
        return out
    }

    /** The slots just above [node]; a single element's top-of slots are among them. */
    private fun slotsAbove(node: Renderable): List<SlotSplice> {
        val slots = above[node.nodeId].orEmpty()
        val topOfSlots = topOf[node.nodeId].orEmpty()
        return if (topOfSlots.isEmpty() || node.isGroup) {
            slots
        } else {
            (slots + topOfSlots).sortedWith(PLACE_ORDER)
        }
    }

    private fun rewriteTarget(node: Renderable): Renderable {
        val replacing = replace[node.nodeId]
        val replaced = replacing?.let { slots -> envelope(node, slots) }
        if (replaced != null) {
            // A TopOf slot on the replaced group itself has no children left to paint above.
            consumedBy.getOrPut(node.nodeId) { node.nodeId }
            recordConsumed(node, node.nodeId)
        }
        return when {
            replaced != null -> replaced
            node.isGroup -> rewriteChildren(node, topOf[node.nodeId].orEmpty())
            else -> rewriteChildren(node, emptyList())
        }
    }

    /**
     * Records every anchor below [node] as swallowed by the envelope replacing [replacedId]. A
     * same-id wrapper's inner node maps to [replacedId] too, like the replaced node itself.
     */
    private fun recordConsumed(
        node: Renderable,
        replacedId: NodeId,
    ) {
        when (node) {
            is Container -> {
                for (child in node.children) {
                    if (child.nodeId in targets) {
                        consumedBy.getOrPut(child.nodeId) { replacedId }
                    }
                    recordConsumed(child, replacedId)
                }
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

    private fun rewriteChildren(
        node: Renderable,
        topOfSlots: List<SlotSplice>,
    ): Renderable =
        when (node) {
            is Container -> {
                val children = rewriteList(node.children, Affine.identity())
                appendTop(node.copy(children = children.toPersistentList()), topOfSlots)
            }

            is PathLike,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> {
                node
            }
        }

    private fun appendTop(
        node: Container,
        slots: List<SlotSplice>,
    ): Container {
        if (slots.isEmpty()) {
            return node
        }
        val child = node.children.singleOrNull()
        if (child is Container && child.nodeId == node.nodeId && child.isGroup) {
            return node.copy(children = persistentListOf(appendTop(child, slots)))
        }
        val markers = slots.map { slot -> runtimeMarker(slot, Affine.identity()) }
        return node.copy(children = (node.children + markers).toPersistentList())
    }

    private fun runtimeMarker(
        slot: SlotSplice,
        ctm: Affine,
    ): SlotMarker {
        resolved += slot.markerId
        return SlotMarker(slot.markerId, ctm, Rect(0f, 0f, 0f, 0f), null, SlotUnderlyingKind.Runtime)
    }

    private fun elementMarkers(
        slots: List<SlotSplice>,
        bounds: Rect,
        kind: SlotUnderlyingKind,
    ): ImmutableList<Renderable> {
        for (slot in slots) {
            resolved += slot.markerId
            elementBoxes[slot.markerId] = bounds
        }
        return slots.map { slot -> SlotMarker(slot.markerId, Affine.identity(), bounds, null, kind) }.toPersistentList()
    }

    /** The envelope replacing [node], or `null` when [node] cannot be replaced. */
    private fun envelope(
        node: Renderable,
        slots: List<SlotSplice>,
    ): Renderable? =
        when (node) {
            is Container -> {
                val wrapped = node.children.singleOrNull()
                if (wrapped != null && wrapped.nodeId == node.nodeId) {
                    envelope(wrapped, slots)?.let { inner -> node.copy(children = persistentListOf(inner)) }
                } else {
                    // The slot box is the union of the children's geometry boxes, not their stroke-outset bounds.
                    node.copy(
                        children =
                            elementMarkers(slots, geometryBox(node) ?: node.bounds, SlotUnderlyingKind.Geometry),
                    )
                }
            }

            is PathLike -> {
                // The slot box is the geometry box: node.bounds is outset by the stroke.
                val geometry: Rect = pathTightBounds(node.path) ?: node.bounds
                Container(
                    nodeId = node.nodeId,
                    ctm = node.ctm,
                    children = elementMarkers(slots, geometry, SlotUnderlyingKind.Geometry),
                    bounds = geometry,
                    opacity = node.opacity,
                    clip = node.clip,
                    blendMode = node.blendMode,
                )
            }

            is ImageLike -> {
                Container(
                    nodeId = node.nodeId,
                    ctm = node.ctm,
                    children = elementMarkers(slots, node.dst, SlotUnderlyingKind.Geometry),
                    bounds = node.dst,
                    opacity = node.opacity,
                    clip = node.clip,
                )
            }

            is TextLike -> {
                val geometry: Rect = node.geometryBox ?: node.localBounds
                Container(
                    nodeId = node.nodeId,
                    ctm = node.ctm,
                    children = elementMarkers(slots, geometry, SlotUnderlyingKind.Text),
                    bounds = geometry,
                    opacity = node.opacity,
                    clip = node.clip,
                )
            }

            is SlotMarker -> {
                null
            }
        }
}

/** What the lift pass knows about a subtree. */
private class LiftAnalysis(
    val hasUnclipped: Boolean,
    /** Lifting a clip from above would place a wrapper strictly inside this subtree. */
    val wrapsInside: Boolean,
    /** A clip at or above this subtree cannot be lifted: a filter encloses sibling content. */
    val blocked: Boolean,
    val children: List<LiftAnalysis>,
)

/** Pass 2: moves clips from the ancestors of unclipped markers onto sibling content. */
private class ClipLifter(
    private val unclipped: Set<NodeId>,
) {
    val unliftable: MutableSet<NodeId> = LinkedHashSet()

    fun lift(tree: List<Renderable>): List<Renderable> = tree.map { root -> lift(root, analyze(root), emptyList()) }

    private fun analyze(node: Renderable): LiftAnalysis =
        when (node) {
            is SlotMarker -> {
                LiftAnalysis(hasUnclipped = node.nodeId in unclipped, wrapsInside = false, blocked = false, children = emptyList())
            }

            is Container -> {
                val kids = node.children.map { child -> analyze(child) }
                val has = kids.any { kid -> kid.hasUnclipped }
                val wraps = kids.any { kid -> !kid.hasUnclipped || kid.wrapsInside }
                val blocked = has && ((node.effect != null && wraps) || kids.any { kid -> kid.blocked })
                LiftAnalysis(hasUnclipped = has, wrapsInside = has && wraps, blocked = blocked, children = kids)
            }

            is PathLike,
            is ImageLike,
            is TextLike,
            -> {
                LiftAnalysis(hasUnclipped = false, wrapsInside = false, blocked = false, children = emptyList())
            }
        }

    private fun lift(
        node: Renderable,
        analysis: LiftAnalysis,
        pending: List<ClipDefinition>,
    ): Renderable =
        when (node) {
            is SlotMarker -> {
                if (analysis.hasUnclipped) {
                    node
                } else {
                    wrap(node, pending)
                }
            }

            is Container -> {
                if (analysis.hasUnclipped) {
                    liftContainer(node, analysis, pending)
                } else {
                    wrap(node, pending)
                }
            }

            is PathLike,
            is ImageLike,
            is TextLike,
            -> {
                wrap(node, pending)
            }
        }

    private fun liftContainer(
        node: Container,
        analysis: LiftAnalysis,
        pending: List<ClipDefinition>,
    ): Renderable {
        val inherited = pending.map { clip -> clip.inChildSpaceOf(node.ctm) }
        val own = node.clip
        val lifting = own != null && !analysis.blocked
        if (own != null && analysis.blocked) {
            unliftable += unclippedMarkersIn(node)
        }
        val forChildren =
            if (own != null && lifting) {
                inherited + own
            } else {
                inherited
            }
        val children =
            node.children.indices.map { index -> lift(node.children[index], analysis.children[index], forChildren) }
        val remaining =
            if (lifting) {
                null
            } else {
                own
            }
        return node.copy(clip = remaining, children = children.toPersistentList())
    }

    private fun wrap(
        node: Renderable,
        pending: List<ClipDefinition>,
    ): Renderable =
        pending.fold(node) { inner, clip ->
            Container(
                nodeId = inner.nodeId,
                ctm = Affine.identity(),
                children = persistentListOf(inner),
                bounds = inner.ctm.apply(inner.localBounds),
                clip = clip,
            )
        }

    private fun unclippedMarkersIn(node: Renderable): List<NodeId> =
        when (node) {
            is SlotMarker -> {
                if (node.nodeId in unclipped) {
                    listOf(node.nodeId)
                } else {
                    emptyList()
                }
            }

            is Container -> {
                node.children.flatMap { child -> unclippedMarkersIn(child) }
            }

            is PathLike,
            is ImageLike,
            is TextLike,
            -> {
                emptyList()
            }
        }
}

/**
 * This clip, expressed in the child space of a container whose own transform is [ctm], where
 * the clip is currently expressed in the space [ctm] is applied in.
 */
private fun ClipDefinition.inChildSpaceOf(ctm: Affine): ClipDefinition {
    if (ctm == Affine.identity()) {
        return this
    }
    // A singular container collapses its content, so nothing visible needs the clip.
    val inverse = ctm.inverseOrNull() ?: return this
    return ClipDefinition(
        children = children.map { child -> child.copy(ctm = inverse * child.ctm) }.toPersistentList(),
        intersect = intersect?.inChildSpaceOf(ctm),
    )
}

/** Pass 3: frames, paint order and the clips still applied to each marker. */
private class PaintWalk(
    private val markerIds: Set<NodeId>,
    private val targetIds: Set<NodeId>,
    /** Whether a marker gets its frame even when the frame has no inverse. */
    private val framesCollapsed: Boolean,
) {
    val frames: MutableMap<NodeId, Affine> = LinkedHashMap()
    val paintIndex: MutableMap<NodeId, Int> = LinkedHashMap()
    val clipChains: MutableMap<NodeId, List<FramedClip>> = LinkedHashMap()

    private val chain: MutableList<FramedClip> = ArrayList()

    fun walk(
        nodes: List<Renderable>,
        frame: Affine,
    ) {
        for (node in nodes) {
            val abs = frame * node.ctm
            recordPaintOrder(node.nodeId)
            when (node) {
                is Container -> walkContainer(node, abs)

                is SlotMarker -> recordMarker(node.nodeId, abs)

                is PathLike,
                is ImageLike,
                is TextLike,
                -> Unit
            }
        }
    }

    private fun recordPaintOrder(id: NodeId) {
        if ((id in markerIds || id in targetIds) && id !in paintIndex) {
            paintIndex[id] = paintIndex.size
        }
    }

    private fun walkContainer(
        node: Container,
        abs: Affine,
    ) {
        val clip = node.clip
        if (clip != null) {
            chain += FramedClip(clip, abs)
        }
        walk(node.children, abs)
        if (clip != null) {
            chain.removeAt(chain.lastIndex)
        }
    }

    private fun recordMarker(
        id: NodeId,
        abs: Affine,
    ) {
        if (id !in markerIds) {
            return
        }
        if (framesCollapsed || !abs.isCollapsed) {
            frames[id] = abs
        }
        if (chain.isNotEmpty()) {
            clipChains[id] = chain.toList()
        }
    }
}

/**
 * The element's geometry box in its own local space, without stroke and markers; `null` when it has no geometry.
 * A container's box is the union of its children's boxes, keeping zero-area boxes (axis-aligned lines) when no
 * child has area, so a lone line or a cross of lines still has its geometry box.
 */
private fun geometryBox(node: Renderable): Rect? =
    when (node) {
        is Container -> {
            containerGeometryBox(node)
        }

        is PathLike -> {
            pathTightBounds(node.path) ?: node.bounds
        }

        is ImageLike -> {
            node.dst
        }

        is TextLike -> {
            node.geometryBox
        }

        is SlotMarker -> {
            null
        }
    }

/**
 * The union of a container's children's geometry boxes in the container's space, or `null` when no child has
 * geometry. Zero-area boxes do not widen a union that has area; when every child box is zero-area they are
 * unioned too, so the result matches the same line replaced alone and a cross of lines gets a box with area.
 */
private fun containerGeometryBox(node: Container): Rect? {
    val boxes: List<Rect> =
        node.geometryChildren.mapNotNull { child -> geometryBox(child)?.let { box -> child.ctm.apply(box) } }
    val withArea: List<Rect> = boxes.filterNot { box -> box.isEmpty }
    val kept: List<Rect> =
        if (withArea.isNotEmpty()) {
            withArea
        } else {
            boxes
        }
    return kept.reduceOrNull { union, box ->
        val left = minOf(union.x, box.x)
        val top = minOf(union.y, box.y)
        Rect(left, top, maxOf(union.right, box.right) - left, maxOf(union.bottom, box.bottom) - top)
    }
}
