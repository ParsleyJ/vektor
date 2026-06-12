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
    data class Solid(val color: Color.Resolved) : ResolvedPaint

    /**
     * A paint-server reference by SVG [id], carrying the composed [alpha]
     * until paint-server resolution lands in issue 11.
     *
     * An unresolved reference paints nothing, per the SVG spec: renderers
     * must treat [Ref] as transparent until issue 11 supplies the server.
     */
    data class Ref(val id: String, val alpha: Float) : ResolvedPaint
}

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
