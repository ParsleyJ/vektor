package com.parsleyj.vektor.scene.projection

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgNode

// Slot dispatch (split from Renderable.kt): the SlotMarker placeholder
// a slot painter draws into at the marker's place in the paint order.

/**
 * Placeholder for a slot: either a source node replaced by a user-supplied
 * composable, or a runtime slot inserted at a paint-order position by
 * `spliceSlots`. For a replaced node, projection emits one [SlotMarker] in
 * place of the node's normal [Renderable] and does NOT descend into its
 * subtree — the whole subtree is replaced.
 *
 * The renderer draws a [SlotMarker] only through a `SlotPainter`, under the
 * marker's full CTM and inside every enclosing clip, mask, opacity, blend
 * and filter; without a painter (the headless `rasterize` path) it draws
 * nothing. It carries exactly what a painter or adapter needs:
 *
 * - [ctm] is node-local, like every [Renderable]; the adapter
 *   accumulates ancestor CTMs as it walks the tree, so the absolute
 *   placement is `fit · …ancestors… · ctm`.
 * - [bounds] is the node-local AABB the slot sizes and clips to — exact
 *   geometry for shapes/images/containers, the estimated box of the
 *   letters for `<text>` (core cannot measure glyphs).
 * - [node] is the POST-EXPANSION source node, carried directly so the
 *   resolver matches against it without an id round-trip (a `<use>`-cloned
 *   slot node has a fresh [NodeId] that no document lookup could resolve);
 *   `null` for a runtime slot, which has no source node ([SlotUnderlyingKind.Runtime]).
 * - [underlyingKind] is a coarse shape-vs-text tag for adapters that
 *   branch on it.
 */
public data class SlotMarker(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val bounds: Rect,
    val node: SvgNode?,
    val underlyingKind: SlotUnderlyingKind,
) : Renderable {
    /** The node-local placement AABB the slot sizes and clips to ([bounds]). */
    override val localBounds: Rect get() = bounds
}

/** Coarse classification of the node a [SlotMarker] stands in for. */
public sealed interface SlotUnderlyingKind {
    /**
     * A shape, image, or container — [SlotMarker.bounds] is the exact
     * projected geometry AABB.
     */
    public data object Geometry : SlotUnderlyingKind

    /**
     * A `<text>` element — [SlotMarker.bounds] is the glyph-less core
     * estimate of the box of its letters (the adapter may re-measure).
     */
    public data object Text : SlotUnderlyingKind

    /**
     * A runtime slot with no source node: [SlotMarker.node] is `null`,
     * [SlotMarker.ctm] is the identity (the marker sits in the frame of its
     * container) and [SlotMarker.bounds] is empty.
     */
    public data object Runtime : SlotUnderlyingKind
}
