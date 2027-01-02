package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues

/**
 * The `unicode-bidi` presentation attribute: how an element participates in the
 * Unicode bidirectional algorithm relative to its [Direction] base.
 *
 * An `enum class` (keyword-only) carrying the currently honored subset of the CSS
 * Writing Modes keywords: `normal | embed | bidi-override`.
 *
 * **NOT inherited** — only the element's own authored value is used; parent
 * values never propagate to children through the cascade (the `baseline-shift`
 * own-only precedent). The initial value is [NORMAL]; a `null`
 * [Style.unicodeBidi] means "unset", defaulted to [NORMAL] at the resolved
 * boundary by [SvgInitialValues.UNICODE_BIDI].
 *
 * **NOT seeded in [Style.INITIAL]** (the non-inherited null-is-unset
 * convention): the resolved boundary ([ResolvedStyle.unicodeBidi]) defaults
 * `null` → [NORMAL].
 *
 * **Deferred keywords:** the SVG/CSS values `isolate`, `isolate-override`, and
 * `plaintext` are NOT in this enum — the parser maps them to `null` (parsed as
 * unset), so an authored `unicode-bidi="isolate"` behaves as [NORMAL].
 * Honoring the isolation keywords is not yet implemented.
 *
 * **Best-effort note:** [BIDI_OVERRIDE] is honored only on a best-effort
 * basis. Compose's text stack applies the Unicode bidi algorithm at the
 * paragraph level via the run's `layoutDirection`; per-run override of the
 * embedding level is approximated and may diverge from a spec-compliant
 * reference for mixed-direction content.
 *
 * @see com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues.UNICODE_BIDI
 * @see ResolvedStyle.unicodeBidi
 * @see com.parsleyj.vektor.scene.projection.ResolvedTextStyle.unicodeBidi
 */
public enum class UnicodeBidi {
    /** Default bidi participation — the element opens no new embedding level (`normal`). The initial value. */
    NORMAL,

    /** Open a new embedding level at this element's [Direction] base (`embed`). */
    EMBED,

    /** Force every character to the element's [Direction] base, overriding the bidi algorithm (`bidi-override`). */
    BIDI_OVERRIDE,
}
