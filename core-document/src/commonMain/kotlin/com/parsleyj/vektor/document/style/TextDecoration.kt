package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.style.internal.domain.LinePainters

/**
 * The set of decoration lines active on a text run (`text-decoration`).
 *
 * Encodes WHICH lines are drawn — underline, overline, line-through — as
 * an independent boolean triple. The three lines COMPOSE: a run may carry
 * any combination simultaneously. This type carries LINE IDENTITY only: each
 * line is painted with the fill and stroke of the element that declares it.
 *
 * Construct via the companion constants or directly; combine values with
 * `copy(underline = true)` etc. to add lines to an existing instance.
 * The initial / "no decoration" value is [NONE].
 *
 * **Gotcha:** the lines of an element also run along the elements inside it,
 * and [NONE] on one of those doesn't end them. There is no `text-decoration-color`.
 *
 * @property underline `true` when the underline rule is active.
 * @property overline `true` when the overline rule is active.
 * @property lineThrough `true` when the line-through (strikethrough) rule is active.
 */
@ConsistentCopyVisibility
public data class TextDecoration internal constructor(
    val underline: Boolean,
    val overline: Boolean,
    val lineThrough: Boolean,
    internal val painters: LinePainters?,
) {
    public constructor(underline: Boolean, overline: Boolean, lineThrough: Boolean) :
        this(underline = underline, overline = overline, lineThrough = lineThrough, painters = null)

    /** These lines with some of them changed. */
    public fun copy(
        underline: Boolean = this.underline,
        overline: Boolean = this.overline,
        lineThrough: Boolean = this.lineThrough,
    ): TextDecoration = TextDecoration(underline = underline, overline = overline, lineThrough = lineThrough)

    /** Canonical [TextDecoration] constants. */
    public companion object {
        /**
         * No decoration lines — the SVG/CSS initial value and the
         * resolved-boundary default when [Style.textDecoration] is `null`.
         *
         * @see com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues.TEXT_DECORATION
         */
        public val NONE: TextDecoration = TextDecoration(underline = false, overline = false, lineThrough = false)
    }
}
