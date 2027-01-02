package com.parsleyj.vektor.scene.projection

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.paint.ResolvedStroke
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.ImageRendering
import com.parsleyj.vektor.document.style.PaintOrderSlot
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

// Shape, group and raster renderables (split from Renderable.kt):
// the PathLike / Container / ImageLike variants of the projected tree.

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
 * [fill] and [stroke] are post-projection values — [ResolvedPaint] alpha
 * is already composed and `currentColor` is already resolved (at paint
 * projection, against the painting element's `color`). [stroke]
 * is `null` when the element is not stroked (paint is
 * [ResolvedPaint.None] or width ≤ 0). [fillRule] is the winding rule
 * the renderer must apply before drawing the fill.
 *
 * [opacity] is the element's group-compositing alpha. It is `1` for
 * almost every leaf: when at most one of fill/stroke paints, the
 * projection folds element opacity into that paint's alpha exactly
 * (no layer cost). A leaf painting BOTH fill and stroke at
 * `opacity < 1` carries it here — the renderer must then draw fill and
 * stroke into one offscreen layer and composite the layer at [opacity]
 * (`saveLayer`), so the stroke covers the fill edge instead of blending
 * against it. Paint alphas exclude element opacity in that case. A leaf
 * referencing a `filter` also refuses the paint fold: the
 * filter must read the element's intrinsic alpha as SourceGraphic, so
 * the projection carries opacity here and the filter wrapper hoists it
 * onto its [Container.opacity] for the render seam to apply POST-filter.
 */
public data class PathLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val path: PathData,
    val fill: ResolvedPaint,
    val fillRule: FillRule,
    val stroke: ResolvedStroke?,
    val bounds: Rect,
    val opacity: Float = 1f,
    /** Resolved `clip-path` region in node-local space; `null` = unclipped. */
    val clip: ClipDefinition? = null,
    /**
     * Paint suppression from `visibility:hidden`; `false` = the shape is
     * not drawn but still occupies layout space and contributes to
     * bounding-box computation. Default `true` (painted).
     */
    val visible: Boolean = true,
    /**
     * Resolved `paint-order`: the sequence in which the renderer paints this
     * shape's fill and stroke. Defaults to the canonical
     * `FILL, STROKE, MARKERS` order so pre-existing `PathLike(...)` / `copy`
     * / `withCtm` call sites remain source-compatible.
     *
     * The [PaintOrderSlot.MARKERS] slot paints nothing here: a shape with markers
     * projects to a [Container] that holds the markers as siblings of the shape,
     * with fill and stroke in two [PathLike]s when the markers come between them.
     */
    val paintOrder: ImmutableList<PaintOrderSlot> =
        persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS),
    /**
     * Resolved `mix-blend-mode` for this leaf — the operator the renderer
     * uses to composite the whole shape against the backdrop beneath it.
     * Defaults to [BlendMode.Normal] so pre-existing `PathLike(...)` / `copy`
     * / `withCtm` call sites remain source-compatible.
     *
     * A non-[BlendMode.Normal] leaf needs its OWN offscreen group layer so the
     * shape composites against the backdrop as a single unit (fill and stroke
     * blend together first, then the result blends down) rather than each paint
     * blending independently. The renderer opens that layer via
     * [com.parsleyj.vektor.render.internal.outbound.ComposeCanvasRenderer]'s `withCompositingLayer`.
     */
    val blendMode: BlendMode = BlendMode.Normal,
) : Renderable {
    /** The stroke-outset geometry AABB ([bounds]). */
    override val localBounds: Rect get() = bounds
}

/**
 * A **backdrop root** (ADR-0037, Decision 4): a projected container whose
 * source element carried `enable-background="new"` AND that has a possible
 * backdrop reader — a [RenderEffectSpec.Shader] step — below it.
 *
 * While the renderer draws a backdrop root's children it records them; a
 * reader inside receives the recording made so far, cropped to its own
 * area. A container with `new` but no reader below is NOT a root (nothing
 * records), and a reader belongs to its NEAREST root above it — an outer
 * candidate whose readers all sit under a nearer root is not a root either.
 * A container's own shader step reads the nearest root ABOVE that
 * container, never the container itself.
 *
 * `null` on [Container.backdropRoot] means "not a backdrop root" — the
 * common case, and the renderer's fast path: with no root on the draw
 * session's stack nothing records and every drawing renders exactly as
 * before.
 */
public data class BackdropRoot(
    /**
     * The optional `new x y w h` region, in the container's own user space
     * (the space its children are expressed in); `null` (bare `new`) leaves
     * the backdrop unclipped.
     */
    val region: Rect?,
)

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
 * `com.parsleyj.vektor.scene.projection.Renderable.Container`) — distinct from
 * the top-level [SvgContainer] in the source-model hierarchy.
 */
public data class Container(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val children: ImmutableList<Renderable>,
    val bounds: Rect,
    val opacity: Float = 1f,
    /**
     * Resolved `clip-path` region in container-local space; `null` =
     * unclipped. Clipping the GROUP's rendered output is how
     * `clip-path` on `<g>`/`<svg>` works — the property does not
     * inherit into children.
     */
    val clip: ClipDefinition? = null,
    /**
     * Resolved `filter` post-effect graph applied to this group's rendered
     * output; `null` = no filter (the common fast path).
     *
     * A `<g>`/`<svg>` with `filter=` carries the graph directly on its own
     * [Container]. A filtered LEAF (rect/circle/path/text/image) is wrapped
     * by projection in a synthetic single-child [Container] that carries
     * the effect — the leaf itself is unmodified.
     *
     * When non-null, [bounds] is already outset by the graph's aggregated
     * spread (per the [RenderEffectSpec] approximation) so parent layers and
     * the canvas-fit pass do not clip the halo.
     *
     * Defaulted, so [withCtm] and `copy` preserve it without a signature
     * change. `effect == null` is the renderer's fast path — no offscreen
     * layer is required.
     */
    val effect: FilterGraphSpec? = null,
    /**
     * Resolved `mix-blend-mode` for this group — the operator the renderer
     * uses to composite the group's rendered output against the backdrop
     * beneath it. Defaults to [BlendMode.Normal] so pre-existing `Container(...)`
     * / `copy` / `withCtm` call sites remain source-compatible.
     *
     * A non-[BlendMode.Normal] group implicitly isolates (its children composite
     * into the group layer first, then the layer blends down). The renderer
     * opens the compositing layer via `withGroupLayer` → `withCompositingLayer`.
     */
    val blendMode: BlendMode = BlendMode.Normal,
    /**
     * Resolved `isolation: isolate` for this group: when `true` the group
     * forces a fresh, isolated compositing group for its descendants — their
     * `mix-blend-mode` blending is confined to a transparent-black backdrop
     * inside the group layer, instead of reaching the outer backdrop.
     * Defaults to `false` (`isolation: auto`) so pre-existing `Container(...)`
     * / `copy` / `withCtm` call sites remain source-compatible.
     *
     * `auto` groups are already isolated implicitly by `opacity < 1`, a
     * [effect], [clip], or a non-[BlendMode.Normal] [blendMode]; this flag
     * captures the EXPLICIT `isolate` that forces the layer when none of those
     * apply.
     */
    val isolated: Boolean = false,
    /**
     * Resolved `viewport-fill` background paint for this container
     * (currently only the root `<svg>`). When non-null, the renderer draws a filled
     * rectangle covering [viewportRect] BEFORE the container's children, painting
     * the SVG viewport background.
     *
     * `null` (the default) means no viewport background is drawn — no overhead
     * for the common case. The paint is already opacity-folded
     * (`viewport-fill-opacity × composed fill alpha`).
     *
     * **Currently** only the root `<svg>` carries a non-null value. Nested `<svg>`
     * and `<symbol>` viewports are not currently supported.
     * The [SvgSvg.Style.viewportFill] KDoc documents this scope boundary.
     *
     * Defaulted so all pre-existing `Container(...)` / `copy` / `withCtm` call
     * sites remain source-compatible.
     */
    val viewportFill: ResolvedPaint? = null,
    /**
     * The viewport rectangle to fill with [viewportFill], in node-local
     * coordinates. Non-null if and only if [viewportFill] is non-null.
     *
     * For the root `<svg>` this is the declared `viewBox` rect (the content
     * canvas in user-space coordinates). When the root has no `viewBox`, this
     * is `null` even if `viewport-fill` is authored (the viewport extent is
     * undefined — fill is silently omitted).
     */
    val viewportRect: Rect? = null,
    /**
     * Resolved `mask` reference applied as a per-pixel coverage layer over
     * this group's rendered output; `null` = unmasked (the common fast
     * path). A `<g>`/`<svg>` with `mask=` carries the spec on its own
     * [Container]; a masked LEAF is wrapped by projection in a synthetic
     * single-child [Container] that carries the [MaskSpec] (mirroring the
     * [effect] wrapping).
     *
     * Defaulted, so [withCtm] and `copy` preserve it without a signature
     * change. `mask == null` is the renderer's fast path — no offscreen
     * coverage layer is required.
     */
    val mask: MaskSpec? = null,
    /**
     * The `<a>` hyperlink target this group's source [SvgG] carries
     * ([com.parsleyj.vektor.document.model.SvgG.href]), or
     * `null` for a container that is not (or does not yet retain) an
     * anchor target. The Compose adapter's link-activation collector
     * (`collectLinks` in `vektor-compose`) reads this field to overlay
     * a clickable region at [bounds]; a non-anchor `<g>`/`<svg>` always
     * carries `null` here.
     *
     * Defaulted, so [withCtm] and `copy` preserve it without a signature
     * change. `href == null` is the common case — no link overlay is
     * required.
     */
    val href: String? = null,
    /**
     * The backdrop root this container forms (ADR-0037, Decision 4), or
     * `null` — the common case. Non-null exactly when the source container
     * carried `enable-background="new"` AND a possible reader (a
     * [RenderEffectSpec.Shader] step) sits below it, belonging to this
     * container as its nearest root. Carries the optional region in this
     * container's user space.
     *
     * Defaulted, so [withCtm] and `copy` preserve it without a signature
     * change. The renderer builds a reader's `backdrop` snapshot
     * from this root (ADR-0037, Decision 4); with no reader below, nothing
     * records and every drawing renders exactly as before.
     */
    val backdropRoot: BackdropRoot? = null,
) : Renderable {
    /** The union of mapped child bounds ([bounds]). */
    override val localBounds: Rect get() = bounds
}

/**
 * Raster content projected from an `<image>` source node.
 *
 * [source] is either [ImageRef.Resolved] (draw the bitmap behind the
 * key, fitted into [dst] per [fit], clipped to [dst]) or
 * [ImageRef.Unresolved] (draw NOTHING; the projection already
 * reported the issue — bounds stay reserved per the lenient
 * runtime). [opacity] is the element's composed alpha; the renderer
 * applies it as the image draw's layer alpha.
 */
public data class ImageLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val source: ImageRef,
    val dst: Rect,
    val fit: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    val opacity: Float = 1f,
    /** Resolved `clip-path` region in node-local space; `null` = unclipped. */
    val clip: ClipDefinition? = null,
    /**
     * Paint suppression from `visibility:hidden`; `false` = the image is
     * not drawn but still occupies layout space and contributes to
     * bounding-box computation. Default `true` (painted).
     */
    val visible: Boolean = true,
    /**
     * Resolved `image-rendering` scaling hint for this raster image.
     * Defaults to [ImageRendering.Smooth] so pre-existing `ImageLike(...)`
     * / `copy` / `withCtm` call sites remain source-compatible.
     */
    val imageRendering: ImageRendering = ImageRendering.Smooth,
) : Renderable {
    /** The destination rect the bitmap is fitted into ([dst]). */
    override val localBounds: Rect get() = dst
}
