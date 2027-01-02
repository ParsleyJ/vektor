package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues

/**
 * How a viewport-establishing element treats content painted outside its
 * viewport box (`overflow`).
 *
 * A keyword-only sum of the four CSS/SVG `overflow` values. This currently
 * controls the viewport-clip of `<symbol>` instances (the `<use>`-expanded
 * viewport): content outside the (width × height) box is clipped unless
 * the symbol explicitly opts out with `overflow:visible`.
 *
 * **SVG UA default is [HIDDEN] (clip).** Unlike the CSS initial value
 * (`visible`), the SVG user-agent stylesheet sets `overflow:hidden` on
 * viewport-establishing elements, so an unset / `auto` / `scroll` symbol
 * clips. Only an explicit [VISIBLE] suppresses the clip. See
 * [SvgInitialValues.OVERFLOW].
 *
 * **NOT inherited.** Like [BlendMode]/[BaselineShift] it is resolved
 * own-only — a parent's `overflow` never propagates to children through the
 * cascade. A `null` [Style.overflow] means "unset"; the resolved boundary
 * ([ResolvedStyle.overflow]) defaults `null` → [HIDDEN] (the viewport
 * default).
 *
 * **`auto`/`scroll` behave as [HIDDEN] (clip):** SVG has no scrollable
 * viewport, so the scrolling keywords degrade to a plain clip. Only an
 * explicit [VISIBLE] disables clipping.
 *
 * **Presentation attribute** (NOT CSS-only): honoured both as a bare
 * `overflow="..."` attribute and via `style=""`/CSS, unlike
 * `mix-blend-mode`/`isolation`.
 *
 * @see SvgInitialValues.OVERFLOW
 * @see ResolvedStyle.overflow
 */
public enum class Overflow {
    /** Content outside the viewport box is NOT clipped — the `overflow:visible` opt-out. */
    VISIBLE,

    /** Content outside the viewport box is clipped. The SVG UA viewport default. */
    HIDDEN,

    /** SVG has no scrollable viewport; behaves as [HIDDEN] (clip). */
    SCROLL,

    /** SVG has no scrollable viewport; behaves as [HIDDEN] (clip). */
    AUTO,
}
