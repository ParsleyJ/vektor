package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues

/**
 * The `font-stretch` presentation attribute: selection of a narrower or wider
 * face from a font family's width axis.
 *
 * A sum type is used because the value is either one of the nine CSS named
 * width keywords or an arbitrary `<percentage>` along the width axis (CSS
 * Fonts Level 4) — the [Percentage] arm carries the only data, the keyword
 * arms are singletons.
 *
 * **Inherited.** The initial value is [Normal]; a `null` [Style.fontStretch]
 * means "unset — inherit from parent" (resolved to [Normal] at the resolved
 * boundary by [SvgInitialValues.FONT_STRETCH]).
 *
 * **Known limitation: parsed and cascaded but NOT rendered.** Compose Multiplatform's
 * text stack has no faceted width selection (no API to request a condensed or
 * expanded face), so this property stops at the [ResolvedStyle] boundary
 * and never reaches the renderer. It is parsed, cascaded, and resolvable for
 * round-trip fidelity; honoring it in layout is not yet implemented.
 *
 * @see com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues.FONT_STRETCH
 * @see ResolvedStyle.fontStretch
 */
public sealed interface FontStretch {
    /** `normal` width — the SVG/CSS initial value (100% along the width axis). */
    public data object Normal : FontStretch

    /** `ultra-condensed` — the narrowest named width (50%). */
    public data object UltraCondensed : FontStretch

    /** `extra-condensed` — narrower than [Condensed] (62.5%). */
    public data object ExtraCondensed : FontStretch

    /** `condensed` — a condensed face (75%). */
    public data object Condensed : FontStretch

    /** `semi-condensed` — slightly condensed (87.5%). */
    public data object SemiCondensed : FontStretch

    /** `semi-expanded` — slightly expanded (112.5%). */
    public data object SemiExpanded : FontStretch

    /** `expanded` — an expanded face (125%). */
    public data object Expanded : FontStretch

    /** `extra-expanded` — wider than [Expanded] (150%). */
    public data object ExtraExpanded : FontStretch

    /** `ultra-expanded` — the widest named width (200%). */
    public data object UltraExpanded : FontStretch

    /**
     * An explicit `<percentage>` along the font's width axis (CSS Fonts
     * Level 4), expressed as a decimal fraction.
     *
     * **Gotcha:** [fraction] is the raw CSS percentage divided by 100 — the
     * parser stores `50%` as `0.5f`, not `50f`. `100%` is equivalent to
     * [Normal].
     *
     * @property fraction the percentage as a decimal fraction (e.g. `0.5` for 50%).
     */
    public data class Percentage(
        val fraction: Float,
    ) : FontStretch
}
