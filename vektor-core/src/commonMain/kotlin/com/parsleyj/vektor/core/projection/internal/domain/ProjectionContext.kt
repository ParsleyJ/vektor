package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.core.style.VectorEffect

/**
 * Per-invocation context threaded down the walk: the document (for
 * clip-path and paint-server id lookups), the
 * runtime-issue sink, and the per-walk cache-key constants
 * ([defsEpoch], [viewportBucket], [readsParentCtm]) computed ONCE in
 * [BasicShapesProjectGeometry.invoke] before the walk — never per node.
 */
internal class ProjectionContext(
    internal val doc: SvgDocument,
    internal val onIssue: IssueSink,
    /** The document-wide definition version for this walk (cache key). */
    internal val defsEpoch: DefsEpoch,
    /**
     * The viewport-cull bucket for this walk (cache key + cull operand).
     * [ViewportBucket.None] on the no-cull path; a
     * [ViewportBucket.Cell] carrying the outward-rounded bucket rect when a
     * viewport is active. Same value used as a [ProjectionKey] axis
     * AND as the intersect operand inside the cull gate.
     */
    internal val viewportBucket: ViewportBucket,
    /**
     * The size of the nearest viewport around the node being projected, in the
     * user units inside it: the root's, or that of a nested `<svg>` or of the
     * copy of a `<symbol>`. `null` when the document states none.
     */
    internal val viewport: Size? = rootViewportOf(doc.root),
    private val walk: WalkState = WalkState(doc, defsEpoch, viewportBucket),
) {
    /** See [WalkState.readsParentCtm]. */
    internal val readsParentCtm: Boolean get() = walk.readsParentCtm

    /** See [WalkState.pictureParts]. */
    internal val pictureParts: PictureParts get() = walk.pictureParts

    /** The context of the same walk for nodes that stand in [viewport]. */
    internal fun inside(viewport: Size?): ProjectionContext =
        if (viewport == this.viewport) {
            this
        } else {
            ProjectionContext(doc, onIssue, defsEpoch, viewportBucket, viewport, walk)
        }

    /** See [WalkState.markClipChildReported]. */
    internal fun markClipChildReported(nodeId: NodeId): Boolean = walk.markClipChildReported(nodeId)
}

/** What all contexts of one walk share. */
internal class WalkState(
    doc: SvgDocument,
    defsEpoch: DefsEpoch,
    viewportBucket: ViewportBucket,
) {
    /**
     * Whether a subtree's projection in this walk can depend on its
     * accumulated parent CTM, so [ProjectionKey.parentCtm] must carry it.
     *
     * True when a viewport is active (every node's cull test maps its bounds
     * through the parent CTM) or when any node in the document declares
     * `vector-effect: non-scaling-stroke` (its stroke width divides by the
     * parent CTM's scale). The document-wide check, rather than a per-subtree
     * one, also covers marker, mask and clip content reached by reference
     * from outside the subtree. False otherwise: then no projection input
     * reads the parent CTM and an ancestor transform edit still reuses
     * unchanged descendants.
     *
     * One early-exit walk of the document per invocation, on the first lookup: a walk
     * that never consults the memo (a pattern tile) does not pay for it.
     */
    internal val readsParentCtm: Boolean by lazy(LazyThreadSafetyMode.NONE) {
        when (viewportBucket) {
            ViewportBucket.None -> containsNonScalingStroke(doc.root)
            is ViewportBucket.Cell -> true
        }
    }

    /** The parts whose projection is not kept, because they hold a picture. Asked for only where parts are kept at all. */
    internal val pictureParts: PictureParts by lazy(LazyThreadSafetyMode.NONE) { PictureParts(doc.root, defsEpoch) }

    private val reportedClipChildren = mutableSetOf<NodeId>()

    /**
     * Note that this walk warns about the `<clipPath>` child at [nodeId]. `false` when it
     * already did: every user of a `<clipPath>` projects the children again.
     */
    internal fun markClipChildReported(nodeId: NodeId): Boolean = reportedClipChildren.add(nodeId)
}

/** Whether [node] or any descendant declares `vector-effect: non-scaling-stroke`. */
private fun containsNonScalingStroke(node: SvgNode): Boolean {
    // SvgStylable is a capability interface, not a sealed subtype narrowing.
    if (node is SvgStylable && node.style.vectorEffect == VectorEffect.NonScalingStroke) {
        return true
    }
    return node.asContainerOrNull()?.children?.any(::containsNonScalingStroke) ?: false
}
