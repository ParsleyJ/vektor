package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.geometry.Rect

/**
 * The SVG 1.1 `enable-background` property: whether an element accumulates
 * a separate backdrop buffer under its subtree that descendant shader
 * effects can read (ADR-0037, Decision 4).
 *
 * **NOT inherited.** Only the element's own authored value applies; the
 * cascade resolves it own-only (the [Isolation] precedent), and it is NOT
 * seeded in [Style.INITIAL]. The resolved boundary
 * ([ResolvedStyle.enableBackground]) defaults `null` → [Accumulate].
 *
 * Initial value: [Accumulate].
 *
 * **Containers only.** SVG 1.1 defines the property on container elements
 * (`svg`, `g`, `symbol`, `a`, `switch`, …). The parser's shared
 * presentation-property table reads it on every stylable element (the table
 * is uniform by design), but only the projection of a container acts on it:
 * a container carrying [New] is a **backdrop root** when a possible reader
 * (a `RenderEffectSpec.Shader` step) sits below it.
 *
 * **`BackgroundImage` / `BackgroundAlpha` stay wontfix** (ADR-0017): this
 * type marks backdrop roots for shader effects only; the SVG 1.1 filter
 * inputs are unchanged.
 *
 * @see ResolvedStyle.enableBackground
 */
public sealed interface EnableBackground {
    /**
     * `accumulate`: no separate backdrop buffer; descendants read what the
     * ordinary canvas compositing gives them. The initial value.
     */
    public data object Accumulate : EnableBackground

    /**
     * `new [x y width height]`: the element is a candidate backdrop root.
     * [region] is the optional `new x y w h` clipping region in the
     * element's own user space; `null` (bare `new`) leaves the backdrop
     * unclipped. The projection promotes a candidate to an actual backdrop
     * root only when a possible reader sits below it.
     */
    public data class New(
        /** The optional backdrop region in the element's user space; `null` = unclipped. */
        val region: Rect?,
    ) : EnableBackground
}
