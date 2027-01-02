package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.resolve

/**
 * The font sizes that `em`, `ex` and percentages of an element are measured with, and the viewport for the
 * percentages that measure it.
 *
 * They are looked up only when a length asks for them: finding the font size of an element takes the
 * style sheets, which can still follow.
 */
internal class FontSizes(
    private val ofElement: () -> Float = { DEFAULT_FONT_SIZE },
    private val ofParent: () -> Float = { DEFAULT_FONT_SIZE },
    private val ofViewport: () -> Size? = { null },
) {
    /** The font size of the element itself, for all its lengths except `font-size`. */
    internal val own: Float get() = ofElement()

    /** The font size of its parent, for its `font-size`. */
    internal val inherited: Float get() = ofParent()

    /** The viewport around the element, or its own if it establishes one; `null` when the document gives no size. */
    internal val viewport: Size? get() = ofViewport()
}

/** This length, in user units if it is one of `em` or `ex` of the font size [own][FontSizes.own]; `null` when too large to hold. */
internal fun Length.measuredWith(sizes: FontSizes): Length? =
    if (unit == LengthUnit.EM || unit == LengthUnit.EX) {
        toUserUnits { sizes.own }?.let { Length(value = it, unit = LengthUnit.USER) }
    } else {
        this
    }

/**
 * This length in user units, with `em`, `ex` and percentages measured with [fontSize], which is asked only
 * for these; `null` when it is too large to hold.
 */
internal fun Length.toUserUnits(fontSize: () -> Float): Float? {
    val size =
        when (unit) {
            LengthUnit.USER,
            LengthUnit.PX,
            LengthUnit.PT,
            LengthUnit.PC,
            LengthUnit.MM,
            LengthUnit.CM,
            LengthUnit.IN,
            -> DEFAULT_FONT_SIZE

            LengthUnit.EM,
            LengthUnit.EX,
            LengthUnit.PERCENT,
            -> fontSize()
        }
    return finiteOrNull(value = resolve(ctx = LengthContext(viewportRefLength = size, fontSize = size)))
}
