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
 * is already composed and `currentColor` is already resolved. Renderers
 * must not apply any additional opacity. [stroke] is `null` when the
 * element is not stroked (paint is [ResolvedPaint.None] or width ≤ 0).
 * [fillRule] is the winding rule the renderer must apply before drawing
 * the fill.
 */
data class PathLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val path: PathData,
    val fill: ResolvedPaint,
    val fillRule: FillRule,
    val stroke: ResolvedStroke?,
    val bounds: Rect,
) : Renderable

/**
 * A group of [Renderable] children produced from an [SvgContainer]
 * source node.
 *
 * [children] preserves source-document order. [bounds] is the union of
 * each child's [bounds] mapped into this container's local space via
 * the child's [ctm].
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
) : Renderable
