package com.parsleyj.vektor.core

import kotlinx.collections.immutable.ImmutableList

/**
 * A paint value after the style cascade has run, ready for a renderer to
 * draw without any further resolution.
 *
 * **Post-cascade invariants:**
 * - [Paint.CurrentColor] is unrepresentable here by construction — the
 *   cascade rewrites every `currentColor` reference to a [Solid] of the
 *   element's own cascaded `color` before projection.
 * - Every opacity factor is already composed: no renderer should multiply
 *   in additional opacity from the [Style].
 *
 * Distinct from [Paint] (the as-authored, pre-cascade form), which still
 * carries [Paint.CurrentColor].
 */
sealed interface ResolvedPaint {
    /** `fill="none"` / `stroke="none"` — the primitive is not painted. */
    data object None : ResolvedPaint

    /**
     * A flat fill of [color].
     *
     * The composed alpha — the product of paint-opacity (fill-opacity or
     * stroke-opacity) and the element's baked group opacity — is
     * premultiplied into [Color.Resolved.a]. Renderers must not apply any
     * further opacity multiplier.
     */
    data class Solid(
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
     */
    sealed interface Gradient : ResolvedPaint {
        val stops: ImmutableList<ResolvedStop>
        val transform: Affine
        val spread: SpreadMethod
        val alpha: Float
    }

    /** A linear gradient along [from] → [to]. */
    data class Linear(
        val from: Point,
        val to: Point,
        override val stops: ImmutableList<ResolvedStop>,
        override val transform: Affine,
        override val spread: SpreadMethod,
        override val alpha: Float,
    ) : Gradient

    /**
     * A radial gradient on the circle at [center] with [radius].
     * [focal] is non-null only when it differs from [center];
     * [focalRadius] (SVG2 `fr`) is the radius of the focal circle.
     * Exact focal rendering is a two-point conical shader (Skiko
     * targets) — the Android backend approximates with the plain
     * center radial.
     */
    data class Radial(
        val center: Point,
        val radius: Float,
        val focal: Point?,
        val focalRadius: Float = 0f,
        override val stops: ImmutableList<ResolvedStop>,
        override val transform: Affine,
        override val spread: SpreadMethod,
        override val alpha: Float,
    ) : Gradient
}

/** One resolved gradient stop: `stop-opacity` is folded into [color]. */
data class ResolvedStop(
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
 */
data class ResolvedStroke(
    val paint: ResolvedPaint,
    val width: Float,
    val lineCap: StrokeLineCap,
    val lineJoin: StrokeLineJoin,
    val miterLimit: Float,
    val dashArray: ImmutableList<Float>,
    val dashOffset: Float,
)
