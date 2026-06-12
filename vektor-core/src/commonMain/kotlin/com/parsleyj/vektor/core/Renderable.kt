package com.parsleyj.vektor.core

import kotlinx.collections.immutable.ImmutableList

/**
 * The projected drawing tree — the output of `renderTree` and the
 * input to `SvgRenderer.draw`.
 *
 * Every variant carries [nodeId] (so slot dispatch can match against
 * source nodes) and [ctm] (the accumulated transform, source-node-local
 * coordinates). Bounds live per-subtype because shape-less variants
 * (text, future slot markers) compute them differently.
 *
 * Today's surface ships [PathLike] and [Container]; the remaining
 * variants (`TextLike`, `ImageLike`, `SlotMarker`) land in their own
 * slices.
 */
sealed interface Renderable {
    /** Source-node identity, preserved from the document model. */
    val nodeId: NodeId

    /** Node-local affine transform; the renderer applies parent CTMs separately via nested transforms. */
    val ctm: Affine
}

/**
 * A drawable shape projected from a single source node.
 *
 * [path] holds the geometry in node-local coordinates. [bounds] is the
 * AABB in node-local coordinates: when [stroke] is non-null, [bounds]
 * is already outset by `stroke.width / 2` on every side. Miter joints
 * can spike beyond that outset when the miter ratio exceeds
 * `strokeMiterLimit`; callers that need a tight clip rect must account
 * for this separately.
 *
 * [fill] and [stroke] are post-cascade values — [ResolvedPaint] alpha
 * is already composed and `currentColor` is already resolved. [stroke]
 * is `null` when the element is not stroked (paint is
 * [ResolvedPaint.None] or width ≤ 0). [fillRule] is the winding rule
 * the renderer must apply before drawing the fill.
 *
 * [opacity] is the element's group-compositing alpha. It is `1` for
 * almost every leaf: when at most one of fill/stroke paints, the
 * projection folds element opacity into that paint's alpha exactly
 * (no layer cost). Only a leaf painting BOTH fill and stroke at
 * `opacity < 1` carries it here — the renderer must then draw fill and
 * stroke into one offscreen layer and composite the layer at [opacity]
 * (`saveLayer`), so the stroke covers the fill edge instead of blending
 * against it. Paint alphas exclude element opacity in that case.
 */
data class PathLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val path: PathData,
    val fill: ResolvedPaint,
    val fillRule: FillRule,
    val stroke: ResolvedStroke?,
    val bounds: Rect,
    val opacity: Float = 1f,
) : Renderable

/**
 * A group of [Renderable] children produced from an [SvgContainer]
 * source node.
 *
 * [children] preserves source-document order. [bounds] is the union of
 * each child's [bounds] mapped into this container's local space via
 * the child's [ctm].
 *
 * [opacity] is the group's compositing alpha (the source node's own
 * `opacity`, NOT a product of ancestors — opacity does not inherit).
 * When `< 1` the renderer must composite the children through one
 * offscreen layer (`saveLayer`) so overlapping children darken once,
 * not per overlap.
 *
 * Lives as `Renderable.Container` (FQN
 * `com.parsleyj.vektor.core.Renderable.Container`) — distinct from
 * the top-level [SvgContainer] in the source-model hierarchy.
 */
data class Container(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val children: ImmutableList<Renderable>,
    val bounds: Rect,
    val opacity: Float = 1f,
) : Renderable
