package com.parsleyj.vektor.scene.paint

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SpreadMethod
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.StrokeLineJoin
import kotlinx.collections.immutable.ImmutableList

/**
 * A paint value after paint resolution has run, ready for a renderer to
 * draw without any further resolution.
 *
 * **Post-resolution invariants:**
 * - [Paint.CurrentColor] is unrepresentable here by construction —
 *   [com.parsleyj.vektor.core.paint.internal.domain.PaintProjection]
 *   resolves every `currentColor` reference against the `color` of the
 *   element that paints before a [ResolvedPaint] is built (the cascade
 *   keeps the keyword in `fill`/`stroke` so an inherited one takes the
 *   painting element's color).
 * - Every opacity factor is already composed: no renderer should multiply
 *   in additional opacity from the [Style].
 *
 * Distinct from [Paint] (the as-authored form), which still
 * carries [Paint.CurrentColor].
 */
public sealed interface ResolvedPaint {
    /** `fill="none"` / `stroke="none"` — the primitive is not painted. */
    public data object None : ResolvedPaint

    /**
     * A flat fill of [color].
     *
     * The composed alpha — the product of paint-opacity (fill-opacity or
     * stroke-opacity) and the element's baked group opacity — is
     * premultiplied into [Color.Resolved.a]. Renderers must not apply any
     * further opacity multiplier.
     */
    public data class Solid(
        val color: Color.Resolved,
    ) : ResolvedPaint

    /**
     * A fully-resolved gradient paint: everything the renderer needs,
     * with no further document lookups. Geometry ([Linear.from],
     * [Radial.center], ...) is in the units chosen at resolution —
     * bounding-box FRACTIONS for objectBoundingBox gradients (the
     * bbox mapping is folded into [transform]) or user-space values
     * for userSpaceOnUse — and [transform] is the shader's local
     * matrix (units mapping ∘ gradientTransform).
     *
     * [alpha] is the composed paint opacity (fill-opacity /
     * stroke-opacity × any folded element opacity); renderers apply
     * it as a uniform layer alpha over the gradient. Per-stop
     * `stop-opacity` is already folded into each [ResolvedStop.color].
     *
     * @property stops the resolved color stops, in offset order.
     * @property transform the shader's local matrix (units mapping ∘ gradientTransform).
     * @property spread how the gradient paints beyond its defined vector.
     * @property alpha composed paint opacity applied as a uniform layer alpha.
     */
    public sealed interface Gradient : ResolvedPaint {
        /** The resolved color stops, in offset order. */
        public val stops: ImmutableList<ResolvedStop>

        /** The shader's local matrix (units mapping ∘ gradientTransform). */
        public val transform: Affine

        /** How the gradient paints beyond its defined vector. */
        public val spread: SpreadMethod

        /** Composed paint opacity applied as a uniform layer alpha. */
        public val alpha: Float

        /**
         * The box that the gradient's `objectBoundingBox` units measure, already part of [transform];
         * `null` with `userSpaceOnUse`. The box of a text is an estimate, so a renderer that has
         * measured the letters moves the gradient from this box to theirs.
         */
        public val boundingBox: Rect?
    }

    /**
     * A linear gradient along [from] → [to].
     *
     * @property from the gradient-vector start point.
     * @property to the gradient-vector end point.
     */
    public data class Linear(
        val from: Point,
        val to: Point,
        override val stops: ImmutableList<ResolvedStop>,
        override val transform: Affine,
        override val spread: SpreadMethod,
        override val alpha: Float,
        override val boundingBox: Rect? = null,
    ) : Gradient

    /**
     * A radial gradient on the circle at [center] with [radius].
     * [focal] is non-null only when it differs from [center];
     * [focalRadius] (SVG2 `fr`) is the radius of the focal circle.
     * Exact focal rendering is a two-point conical shader (Skiko
     * targets) — the Android backend approximates with the plain
     * center radial.
     *
     * @property center the gradient circle's center.
     * @property radius the gradient circle's radius.
     * @property focal the focal point, non-null only when it differs from [center].
     * @property focalRadius the SVG2 focal-circle radius (`fr`).
     */
    public data class Radial(
        val center: Point,
        val radius: Float,
        val focal: Point?,
        val focalRadius: Float = 0f,
        override val stops: ImmutableList<ResolvedStop>,
        override val transform: Affine,
        override val spread: SpreadMethod,
        override val alpha: Float,
        override val boundingBox: Rect? = null,
    ) : Gradient

    /**
     * A fully-resolved `<pattern>` paint: the recursively-projected tile
     * content plus the tiling geometry the renderer repeats.
     *
     * A leaf of [ResolvedPaint] directly — NOT a [Gradient] (it carries no
     * stops / spread). [tile] is the tile content already lowered to
     * [Renderable]s (a nested pattern fill on a tile child carries its own
     * nested [Pattern]); [tileRect] is the tile box in the units chosen at
     * resolution; [transform] is the shader's local matrix (patternTransform ∘
     * units mapping); [alpha] is the composed paint opacity applied as a
     * uniform layer alpha (per-paint, same contract as [Gradient.alpha]).
     *
     * **Coordinate system of [tile].** The origin is the top-left corner of
     * [tileRect]. The x axis runs along the top edge of the tile and the y axis
     * along its left edge, both measured in the painted shape's user space after
     * [transform]. With `sx = hypot(transform.a, transform.b)` and
     * `sy = hypot(transform.c, transform.d)`, one tile is the box from `(0, 0)`
     * to `(tileRect.width * sx, tileRect.height * sy)`. The matrices of the
     * children therefore already include the scale of patternTransform. A renderer
     * places the box with
     * `transform * translate(tileRect.x, tileRect.y) * scale(1 / sx, 1 / sy)`,
     * which adds only the offset, rotation, skew and reflection.
     *
     * @property tile the recursively-projected content of one tile.
     * @property tileRect the tile box the renderer repeats, before [transform].
     * @property transform the shader's local matrix (patternTransform ∘ units mapping):
     *   patternTransform acts in the painted shape's user space.
     * @property alpha composed paint opacity applied as a uniform layer alpha.
     */
    public data class Pattern(
        val tile: ImmutableList<Renderable>,
        val tileRect: Rect,
        val transform: Affine,
        val alpha: Float,
    ) : ResolvedPaint
}

/**
 * One resolved gradient stop: `stop-opacity` is folded into [color].
 *
 * @property offset position along the gradient vector, in `0..1`.
 * @property color the stop color with `stop-opacity` premultiplied in.
 */
public data class ResolvedStop(
    val offset: Float,
    val color: Color.Resolved,
)

/**
 * A fully-resolved stroke: paint plus the geometric stroke parameters,
 * ready for the renderer.
 *
 * **Construction invariants (enforced before the instance reaches a renderer):**
 * - Only built when the element is actually stroked — non-[ResolvedPaint.None]
 *   paint *and* positive [width].
 * - [dashArray] is already normalized: odd-length lists are doubled (per
 *   SVG spec); any negative value collapses to no dash; all-zero collapses
 *   to no dash. The list is therefore always even-length or empty, and
 *   every element is non-negative. Pass it directly to the platform dash
 *   effect without further validation.
 *
 * @property paint the resolved stroke paint (never [ResolvedPaint.None] here).
 * @property width stroke width in user units (always positive here).
 * @property lineCap endpoint shape.
 * @property lineJoin corner shape.
 * @property miterLimit miter-length cutoff.
 * @property dashArray normalized dash pattern (even-length or empty, non-negative).
 * @property dashOffset starting offset into the dash pattern.
 */
public data class ResolvedStroke(
    val paint: ResolvedPaint,
    val width: Float,
    val lineCap: StrokeLineCap,
    val lineJoin: StrokeLineJoin,
    val miterLimit: Float,
    val dashArray: ImmutableList<Float>,
    val dashOffset: Float,
)
