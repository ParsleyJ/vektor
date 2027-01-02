package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues

/**
 * The `font-variant` presentation attribute (the supported small-caps subset):
 * whether lowercase letters are rendered as small capitals.
 *
 * An `enum class` (keyword-only) mirroring the adjacent [FontStyle] — only the
 * two-valued `normal | small-caps` form is recognised, not the full CSS Fonts
 * Level 4 shorthand of independent feature longhands.
 *
 * **Inherited.** The initial value is [NORMAL]; a `null` [Style.fontVariant]
 * means "unset — inherit from parent" (resolved to [NORMAL] at the resolved
 * boundary by [SvgInitialValues.FONT_VARIANT]).
 *
 * **Known limitation: parsed and cascaded but NOT rendered.** Compose Multiplatform's
 * text stack exposes no OpenType small-caps control, so this property stops at
 * the [ResolvedStyle] boundary and never reaches the renderer. It is
 * parsed, cascaded, and resolvable for round-trip fidelity; honoring it in
 * layout is not yet implemented.
 *
 * @see com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues.FONT_VARIANT
 * @see ResolvedStyle.fontVariant
 */
public enum class FontVariant {
    /** Normal rendering — lowercase letters unchanged. The initial value. */
    NORMAL,

    /** Render lowercase letters as small capitals (`small-caps`). */
    SMALL_CAPS,
}
