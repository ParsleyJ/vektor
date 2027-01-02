package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.document.projection.internal.domain.rootViewportOf
import com.parsleyj.vektor.document.style.VectorEffect

/**
 * Per-invocation context threaded down the walk: the document (for
 * clip-path and paint-server id lookups), the
 * runtime-issue sink, and the per-walk cache-key constants
 * ([defsEpoch], [viewportBucket], [readsParentCtm]) computed ONCE in
 * [BasicShapesProjectGeometry.invoke] before the walk — never per node.
 */
internal class ProjectionContext(
    internal val doc: SvgDocument,
    issues: IssueSink,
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
    internal val viewport: Size? = rootViewportOf(root = doc.root),
    private val walk: WalkState =
        WalkState(doc = doc, issues = issues, defsEpoch = defsEpoch, viewportBucket = viewportBucket),
) {
    /** Where the walk reports. */
    internal val onIssue: WalkIssues get() = walk.onIssue

    /** See [WalkState.readsParentCtm]. */
    internal val readsParentCtm: Boolean get() = walk.readsParentCtm

    /** See [WalkState.pictureParts]. */
    internal val pictureParts: PictureParts get() = walk.pictureParts

    internal val viewportLookup: ViewportLookup get() = walk

    /** The context of the same walk for nodes that stand in [viewport]. */
    internal fun inside(viewport: Size?): ProjectionContext =
        if (viewport == this.viewport) {
            this
        } else {
            ProjectionContext(
                doc = doc,
                issues = onIssue,
                defsEpoch = defsEpoch,
                viewportBucket = viewportBucket,
                viewport = viewport,
                walk = walk,
            )
        }
}

/** What all contexts of one walk share. */
internal class WalkState(
    private val doc: SvgDocument,
    issues: IssueSink,
    private val defsEpoch: DefsEpoch,
    private val viewportBucket: ViewportBucket,
) : ViewportLookup {
    internal var viewportMemo: ViewportMemo? = null
        private set

    private var cachedReadsParentCtm: Boolean? = null
    private var cachedPictureParts: PictureParts? = null

    /** The walk of a pattern tile belongs to the walk that meets the pattern, so they share what was reported. */
    internal val onIssue: WalkIssues = issues as? WalkIssues ?: WalkIssues(target = issues)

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
    internal val readsParentCtm: Boolean
        get() {
            val cached = cachedReadsParentCtm
            if (cached != null) {
                return cached
            }
            val result =
                when (viewportBucket) {
                    ViewportBucket.None -> containsNonScalingStroke(node = doc.root)
                    is ViewportBucket.Cell -> true
                }
            cachedReadsParentCtm = result
            return result
        }

    /** The parts whose projection is not kept, because they hold a picture. Asked for only where parts are kept at all. */
    internal val pictureParts: PictureParts
        get() =
            cachedPictureParts
                ?: PictureParts(root = doc.root, defsEpoch = defsEpoch).also { cachedPictureParts = it }

    override fun around(nodeId: NodeId): Size? {
        val memo = viewportMemo ?: ViewportMemo(doc = doc).also { viewportMemo = it }
        return memo.around(nodeId = nodeId)
    }
}

/** Whether [node] or any descendant declares `vector-effect: non-scaling-stroke`. */
private fun containsNonScalingStroke(node: SvgNode): Boolean {
    // SvgStylable is a capability interface, not a sealed subtype narrowing.
    if (node is SvgStylable && node.style.vectorEffect == VectorEffect.NonScalingStroke) {
        return true
    }
    return node.asContainerOrNull()?.children?.any(predicate = ::containsNonScalingStroke) ?: false
}
