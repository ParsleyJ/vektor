package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues

/**
 * The `direction` presentation attribute: the base writing direction of text
 * (left-to-right vs. right-to-left), which sets the inline progression
 * direction and the reference edge for `text-anchor`.
 *
 * An `enum class` (keyword-only) mirroring the adjacent [TextAnchor]/[FontStyle]
 * — the two CSS Writing Modes keywords `ltr | rtl` map one-to-one to the
 * members.
 *
 * **Inherited.** The initial value is [LTR]; a `null` [Style.direction] means
 * "unset — inherit from parent" (resolved to [LTR] at the resolved boundary by
 * [SvgInitialValues.DIRECTION]).
 *
 * **NOT seeded in [Style.INITIAL]** (the [Visibility]/`textDecoration`
 * null-propagation precedent): the resolved boundary ([ResolvedStyle.direction])
 * defaults `null` → [LTR] via [SvgInitialValues.DIRECTION], so unset nodes
 * preserve copy-on-write identity.
 *
 * **Render-affecting:** unlike the plumb-only [FontKerning]/[FontStretch], the
 * resolved direction is threaded onto the text run ([ResolvedTextStyle.direction])
 * and honored at render time: it flips the Compose measure `layoutDirection` and
 * the RTL `text-anchor` reference edge so START/END anchor to the right/left for
 * `rtl` text.
 *
 * @see com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues.DIRECTION
 * @see ResolvedStyle.direction
 * @see com.parsleyj.vektor.scene.projection.ResolvedTextStyle.direction
 */
public enum class Direction {
    /** Left-to-right base writing direction (`ltr`). The initial value. */
    LTR,

    /** Right-to-left base writing direction (`rtl`). */
    RTL,
}
