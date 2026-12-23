package com.parsleyj.vektor.core.style

/**
 * The set of decoration lines active on a text run (`text-decoration`).
 *
 * Encodes WHICH lines are drawn — underline, overline, line-through — as
 * an independent boolean triple. The three lines COMPOSE: a run may carry
 * any combination simultaneously. This type carries LINE IDENTITY only;
 * decoration paint follows the run's resolved fill — there is no declared
 * paint, no stroke, and no separate opacity for decorations (known limitation).
 *
 * Construct via the companion constants or directly; combine values with
 * `copy(underline = true)` etc. to add lines to an existing instance.
 * The initial / "no decoration" value is [NONE].
 *
 * **Gotcha:** decoration paint is NOT separately specified. All
 * active decoration lines are painted with the run's resolved fill colour
 * ([ResolvedTextStyle.fill]). No stroke paint and no independent
 * `text-decoration-color` are applied — this is a documented known limitation.
 *
 * @property underline `true` when the underline rule is active.
 * @property overline `true` when the overline rule is active.
 * @property lineThrough `true` when the line-through (strikethrough) rule is active.
 */
public data class TextDecoration(
    val underline: Boolean,
    val overline: Boolean,
    val lineThrough: Boolean,
) {
    /** Canonical [TextDecoration] constants. */
    public companion object {
        /**
         * No decoration lines — the SVG/CSS initial value and the
         * resolved-boundary default when [Style.textDecoration] is `null`.
         *
         * @see com.parsleyj.vektor.core.style.internal.domain.SvgInitialValues.TEXT_DECORATION
         */
        public val NONE: TextDecoration = TextDecoration(underline = false, overline = false, lineThrough = false)
    }
}
