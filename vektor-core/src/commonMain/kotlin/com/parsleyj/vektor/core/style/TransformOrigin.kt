package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.core.geometry.Length

/**
 * One axis component of a `transform-origin` value.
 *
 * An axis is authored either as a concrete length ([Len]) or as a
 * fractional position within the reference box ([Percent]). CSS positional
 * keywords are normalised to [Percent] at parse time:
 * `left`/`top` → `Percent(0f)`, `center` → `Percent(0.5f)`,
 * `right`/`bottom` → `Percent(1f)`.
 *
 * The two arms resolve differently at projection time, which is why they
 * are separate: [Percent] scales the viewBox extent, [Len] resolves the
 * length against the viewBox as a viewport reference. Collapsing them into
 * a single `Length(value, PERCENT)` would require the projector to re-inspect
 * the unit to branch — the sealed arms make the distinction structural.
 *
 * **Gotcha:** both arms resolve against the SVG viewport **viewBox** (SVG2
 * `transform-box: view-box` default), NOT the element's own bounding box.
 * See [TransformOrigin] and ADR-0006 for the rationale.
 */
public sealed interface OriginComponent {
    /**
     * A concrete length component (e.g. `10px`, `2em`, unitless user-space
     * value). Resolved at projection time as
     * `viewBoxMin + length.resolve(ctx)` where `ctx` uses the viewBox
     * extent as the viewport reference length.
     */
    public data class Len(
        /** The authored length (px/em/unitless user-space) for this axis. */
        val length: Length,
    ) : OriginComponent

    /**
     * A fractional position within the reference box, stored as a ratio:
     * `0f` = start edge, `1f` = end edge, `0.5f` = center.
     * `50%` → `Percent(0.5f)`; `center` → `Percent(0.5f)`.
     * Resolved at projection time as `viewBoxMin + fraction * viewBoxExtent`.
     */
    public data class Percent(
        /** The fractional position along the axis: `0f` start edge, `1f` end edge, `0.5f` center. */
        val fraction: Float,
    ) : OriginComponent
}

/**
 * The `transform-origin` of an element: the pivot about which its `transform`
 * attribute is applied. The effective CTM is `T(ox,oy) · transform · T(−ox,−oy)`.
 *
 * Both [x] and [y] are always in canonical axis order regardless of authoring
 * order (`top left` and `left top` both produce `x=Percent(0f), y=Percent(0f)`);
 * the parser normalises axis assignment.
 *
 * **NOT inherited.** `null` on [Style.transformOrigin] is the SVG initial value
 * (`0 0`) — no non-null encoding of "no custom pivot" exists, so absence is
 * carried by the nullable field, mirroring [ClipPathValue] / [Style.clipPath].
 *
 * **Gotcha:** pivot coordinates resolve against the SVG viewport **viewBox** at
 * projection time (SVG2 `transform-box: view-box` default), not the element's
 * bounding box. `transform-origin: center` on an off-center element pivots
 * around the viewBox center, not the element's centroid. See ADR-0006.
 */
public data class TransformOrigin(
    val x: OriginComponent,
    val y: OriginComponent,
)
