package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode

/**
 * Per-invocation context threaded down the walk: the document (for
 * clip-path and paint-server id lookups), the slot predicate, the
 * runtime-issue sink, and the three per-walk cache-key constants
 * ([defsEpoch], [isSlotToken], [viewportBucket]) computed ONCE in
 * [BasicShapesProjectGeometry.invoke] before the walk — never per node.
 */
internal class ProjectionContext(
    internal val doc: SvgDocument,
    internal val isSlot: (SvgNode) -> Boolean,
    internal val onIssue: IssueSink,
    /** The document-wide definition version for this walk (cache key). */
    internal val defsEpoch: Int,
    /** The slot-predicate identity token for this walk (cache key). */
    internal val isSlotToken: Any,
    /**
     * The viewport-cull bucket for this walk (cache key + cull operand).
     * [ViewportBucket.None] on the no-cull path; a
     * [ViewportBucket.Cell] carrying the outward-rounded bucket rect when a
     * viewport is active. Same value used as the [ProjectionKey] 4th axis
     * AND as the intersect operand inside the cull gate.
     */
    internal val viewportBucket: ViewportBucket,
)
