package com.parsleyj.vektor.scene.projection

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId

/**
 * The projected drawing tree — the output of `renderTree` and the
 * input to `PreparedSvg.draw`.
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
     * for text (core cannot measure glyphs), which is often much
     * larger than the letters. Covers (supersets) the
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
 * One definition site by design: this exhaustive `when` replaces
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

/**
 * Depth-first, document-order traversal of this list and every descendant
 * reachable through [Container.children], invoking [visit] once per node
 * with its ABSOLUTE transform.
 *
 * Visits a [Container] before its children (parent-before-children order).
 * `abs` is threaded top-down as `parentCtm * node.ctm`; [parentCtm] is the
 * seed for the roots of this list (identity for an untransformed root list,
 * or an already-composed ancestor CTM for a nested call). Descends into
 * [Container.children] only — [Container.mask]'s content is never visited
 * (see [forEachNode] for the opt-in that does).
 *
 * Use this over [forEachNode] whenever a visitor needs absolute placement
 * (bounds mapped into canvas/ancestor space); use [forEachNode] instead
 * when only node identity/content matters and no CTM composition is
 * needed.
 *
 * **Gotcha:** allocates one [Affine] (the `abs` composition) per visited
 * node. This `when` is one of three definition sites — alongside
 * [anyNode] and [forEachNode] — that exhaustively enumerate every
 * [Renderable] variant; a sixth variant added to the sealed hierarchy
 * breaks all three at compile time rather than silently skipping it here.
 */
public fun List<Renderable>.walk(
    parentCtm: Affine,
    visit: (node: Renderable, abs: Affine) -> Unit,
) {
    for (node in this) {
        val abs = parentCtm * node.ctm
        visit(node, abs)
        when (node) {
            is Container -> node.children.walk(parentCtm = abs, visit = visit)

            is PathLike,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> Unit
        }
    }
}

/**
 * Depth-first search over this list and every descendant reachable through
 * [Container.children]: returns `true` as soon as [predicate] matches a
 * node, `false` if none does.
 *
 * CTM-free (no transform is composed or threaded) and short-circuits on the
 * first match — descendants of a matched node, and siblings after it, are
 * never visited. Descends into [Container.children] only; never into
 * [Container.mask]'s content.
 *
 * Named `anyNode` rather than `any` so it does not shadow `Iterable.any`
 * when called on a `List<Renderable>` receiver.
 *
 * **Gotcha:** allocates nothing per node, but this `when` is one of three
 * definition sites — alongside [walk] and [forEachNode] — that exhaustively
 * enumerate every [Renderable] variant; a sixth variant added to the sealed
 * hierarchy breaks all three at compile time rather than silently skipping
 * it here.
 */
public fun List<Renderable>.anyNode(predicate: (node: Renderable) -> Boolean): Boolean {
    for (node in this) {
        if (predicate(node)) {
            return true
        }
        val found =
            when (node) {
                is Container -> node.children.anyNode(predicate = predicate)

                is PathLike,
                is ImageLike,
                is TextLike,
                is SlotMarker,
                -> false
            }
        if (found) {
            return true
        }
    }
    return false
}

/**
 * Full depth-first, document-order traversal of this list and every
 * descendant, invoking [action] once per node.
 *
 * CTM-free (no transform is composed or threaded — use [walk] when a
 * visitor needs absolute placement). Always descends into
 * [Container.children]; additionally descends into a [Container]'s
 * [Container.mask]`.content` only when [descendMaskContent] is `true`
 * (default `false`, matching [walk]'s never-descend-mask default). Visits
 * every node regardless of [action]'s outcome — there is no short-circuit
 * (use [anyNode] for that).
 *
 * **Gotcha:** allocates nothing per node, but this `when` is one of three
 * definition sites — alongside [walk] and [anyNode] — that exhaustively
 * enumerate every [Renderable] variant; a sixth variant added to the
 * sealed hierarchy breaks all three at compile time rather than silently
 * skipping it here.
 */
public fun List<Renderable>.forEachNode(
    descendMaskContent: Boolean = false,
    action: (node: Renderable) -> Unit,
) {
    for (node in this) {
        action(node)
        when (node) {
            is Container -> {
                node.children.forEachNode(descendMaskContent = descendMaskContent, action = action)
                if (descendMaskContent) {
                    node.mask?.content?.forEachNode(descendMaskContent = descendMaskContent, action = action)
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
}
