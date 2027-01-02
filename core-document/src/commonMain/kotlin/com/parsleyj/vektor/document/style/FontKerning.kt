package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues

/**
 * The `font-kerning` presentation attribute: whether the font's kerning pairs
 * adjust inter-glyph spacing.
 *
 * An `enum class` (keyword-only) mirroring the adjacent [FontStyle] — the three
 * CSS Fonts keywords `auto | normal | none` map one-to-one to the members.
 *
 * **Inherited.** The initial value is [AUTO]; a `null` [Style.fontKerning]
 * means "unset — inherit from parent" (resolved to [AUTO] at the resolved
 * boundary by [SvgInitialValues.FONT_KERNING]).
 *
 * **Known limitation: parsed and cascaded but NOT rendered.** Compose Multiplatform's
 * text stack offers no way to disable Skia's kerning, so this property stops at
 * the [ResolvedStyle] boundary and never reaches the renderer. It is
 * parsed, cascaded, and resolvable for round-trip fidelity; honoring it in
 * layout is not yet implemented.
 *
 * @see com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues.FONT_KERNING
 * @see ResolvedStyle.fontKerning
 */
public enum class FontKerning {
    /** Let the user agent decide whether to apply kerning. The initial value. */
    AUTO,

    /** Apply the font's kerning information (`normal`). */
    NORMAL,

    /** Suppress kerning (`none`). */
    NONE,
}
