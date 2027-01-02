package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues

/**
 * Whether an element forms a fresh, isolated compositing group for its
 * descendants' blending (`isolation`).
 *
 * A group's `mix-blend-mode` children normally blend against the backdrop
 * OUTSIDE the group. Isolating the group ([ISOLATE]) gives its children a
 * transparent-black backdrop instead, so their blending is confined to
 * the group — the group as a whole then composites against the outer
 * backdrop with plain source-over.
 *
 * **CSS-only.** Like [BlendMode], `isolation` is a pure CSS property with
 * NO presentation-attribute form: it takes effect only via `style=""` or
 * a CSS rule, never as a bare `isolation="isolate"` attribute. See
 * [com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues.ISOLATION].
 *
 * **NOT inherited.** Only the element's own authored value applies; the
 * cascade resolves it own-only (the [BaselineShift]/`transform-origin`
 * precedent), and it is NOT seeded in [Style.INITIAL]. The resolved
 * boundary ([ResolvedStyle.isolation]) defaults `null` → [AUTO].
 *
 * Initial value: [AUTO].
 *
 * **Implicit isolation:** [AUTO] does NOT mean "never isolate". A group
 * carrying `opacity < 1`, a `filter`, `clip-path`, a `mask`, or a non-[normal]
 * `mix-blend-mode` of its own is ALREADY isolated implicitly by those
 * properties (they each force an offscreen group layer). [ISOLATE] forces
 * the isolated group even when none of those are present.
 *
 * @see SvgInitialValues.ISOLATION
 * @see ResolvedStyle.isolation
 */
public enum class Isolation {
    /**
     * Form an isolated group only when another property (opacity, filter,
     * mask, clip, or own blend mode) already forces one. The initial value.
     */
    AUTO,

    /** Always form an isolated compositing group for descendants. */
    ISOLATE,
}
