package com.parsleyj.vektor.core.style

/**
 * The `font-variant` presentation attribute (the v1 small-caps subset):
 * whether lowercase letters are rendered as small capitals.
 *
 * An `enum class` (keyword-only) mirroring the adjacent [FontStyle] — v1 only
 * recognises the two-valued `normal | small-caps` form, not the full CSS Fonts
 * Level 4 shorthand of independent feature longhands.
 *
 * **Inherited.** The initial value is [NORMAL]; a `null` [Style.fontVariant]
 * means "unset — inherit from parent" (resolved to [NORMAL] at the resolved
 * boundary by [SvgInitialValues.FONT_VARIANT]).
 *
 * **v1 gap — parsed and cascaded but NOT rendered.** Compose Multiplatform's
 * text stack exposes no OpenType small-caps control, so this property stops at
 * the [ResolvedStyle] boundary in v1 and never reaches the renderer. It is
 * parsed, cascaded, and resolvable for round-trip fidelity; honoring it in
 * layout is deferred.
 *
 * @see com.parsleyj.vektor.core.style.SvgInitialValues.FONT_VARIANT
 * @see ResolvedStyle.fontVariant
 */
enum class FontVariant {
    /** Normal rendering — lowercase letters unchanged. The initial value. */
    NORMAL,

    /** Render lowercase letters as small capitals (`small-caps`). */
    SMALL_CAPS,
}
