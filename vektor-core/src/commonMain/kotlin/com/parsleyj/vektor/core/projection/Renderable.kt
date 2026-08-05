package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId

/**
 * The projected drawing tree — the output of `renderTree` and the
 * input to `SvgRenderer.draw`.
 *
 * Every variant carries [nodeId] (so slot dispatch can match against
 * source nodes), [ctm] (the accumulated transform, source-node-local
 * coordinates), and [localBounds] (the node-local AABB). Geometry
 * variants expose exact projected bounds; text supplies the
 * construction-time, glyph-less estimate (core cannot measure glyphs).
 *
 * The surface ships [PathLike], [Container], [ImageLike], [TextLike],
 * and [SlotMarker] (the slot-dispatch placeholder the Compose adapter
 * overlays a user composable onto).
 */
public sealed interface Renderable {
    /** Source-node identity, preserved from the document model. */
    public val nodeId: NodeId

    /** Node-local affine transform; the renderer applies parent CTMs separately via nested transforms. */
    public val ctm: Affine

    /**
     * Node-local axis-aligned bounding box. Exact projected geometry for
     * shapes/images/containers; the generous, glyph-less core estimate
     * for text (core cannot measure glyphs — R5). Covers (supersets) the
     * drawn geometry rather than tightly bounding it, consistent with
     * [PathLike.bounds] and `PathBounds`.
     */
    public val localBounds: Rect
}

/**
 * A shallow copy of this renderable with [ctm] replaced by the given
 * value; all other fields — including a [Container]'s
 * [Container.children] reference — are preserved unchanged (children are
 * reused, never rebuilt). The projection's canvas-fit stage uses it to
 * post-multiply the fit onto each root's CTM.
 *
 * One definition site by design (#299): this exhaustive `when` replaces
 * the identical `withCtm(ctm) = copy(ctm = ctm)` override every subtype
 * had to re-implement — a new [Renderable] subtype now breaks HERE at
 * compile time and gets its arm, instead of shipping a forgotten or
 * silently drifted override.
 *
 * **Gotcha:** only this node's own [Renderable.ctm] changes. Descendant
 * nodes inside a [Container] are NOT updated — their `ctm` values remain
 * as-projected.
 */
public fun Renderable.withCtm(ctm: Affine): Renderable =
    when (this) {
        is PathLike -> copy(ctm = ctm)
        is Container -> copy(ctm = ctm)
        is ImageLike -> copy(ctm = ctm)
        is TextLike -> copy(ctm = ctm)
        is SlotMarker -> copy(ctm = ctm)
    }
