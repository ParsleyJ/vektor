package com.parsleyj.vektor.document.style.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextDecoration

/** For each line along a text, the paints of the element that declares it; `null` for a line that nothing declares. */
@InternalVektorApi
public data class LinePainters(
    @InternalVektorApi
    public val underline: Style?,
    @InternalVektorApi
    public val overline: Style?,
    @InternalVektorApi
    public val lineThrough: Style?,
)

/** This style of an element that declares the lines [own], in a place with the lines [around]. */
@InternalVektorApi
public fun Style.withLines(
    own: TextDecoration?,
    around: TextDecoration?,
): Style = own?.let { copy(textDecoration = it.within(around = around, style = this)) } ?: this

/**
 * The lines along the text of an element that declares these, in one with the lines [around] it.
 * A line of both has the paints of the inner element, which are those of [style].
 */
@InternalVektorApi
public fun TextDecoration.within(
    around: TextDecoration?,
    style: Style,
): TextDecoration {
    if (!underline && !overline && !lineThrough) {
        return around ?: this
    }
    val paints = style.paintsOnly()
    return TextDecoration(
        underline = underline || around?.underline == true,
        overline = overline || around?.overline == true,
        lineThrough = lineThrough || around?.lineThrough == true,
        painters =
            LinePainters(
                underline =
                    painterOf(
                        isDeclared = underline,
                        own = painters?.underline ?: paints,
                        around = around?.painters?.underline,
                    ),
                overline =
                    painterOf(
                        isDeclared = overline,
                        own = painters?.overline ?: paints,
                        around = around?.painters?.overline,
                    ),
                lineThrough =
                    painterOf(
                        isDeclared = lineThrough,
                        own = painters?.lineThrough ?: paints,
                        around = around?.painters?.lineThrough,
                    ),
            ),
    )
}

private fun painterOf(
    isDeclared: Boolean,
    own: Style,
    around: Style?,
): Style? =
    if (isDeclared) {
        own
    } else {
        around
    }

/** The paints of each line that an element declares. */
@InternalVektorApi
public fun TextDecoration?.painters(): List<Style> =
    listOfNotNull(this?.painters?.underline, this?.painters?.overline, this?.painters?.lineThrough)

/** These lines with [change] made to the paints of each; the lines themselves stay. */
@InternalVektorApi
public fun TextDecoration.mapPainters(change: (Style) -> Style): TextDecoration {
    val known = painters ?: return this
    val changed =
        LinePainters(
            underline = known.underline?.let(block = change),
            overline = known.overline?.let(block = change),
            lineThrough = known.lineThrough?.let(block = change),
        )
    return if (changed == known) {
        this
    } else {
        TextDecoration(underline = underline, overline = overline, lineThrough = lineThrough, painters = changed)
    }
}

/** What fills and outlines a text with this style, without the rest. */
@InternalVektorApi
public fun Style.paintsOnly(): Style =
    Style(
        fill = fill,
        fillOpacity = fillOpacity,
        color = color,
        stroke = stroke,
        strokeOpacity = strokeOpacity,
        strokeWidth = strokeWidth,
        strokeLineCap = strokeLineCap,
        strokeLineJoin = strokeLineJoin,
        strokeMiterLimit = strokeMiterLimit,
        strokeDashArray = strokeDashArray,
        strokeDashOffset = strokeDashOffset,
        vectorEffect = vectorEffect,
    )

/** The line painters of [this] decoration, or `null` when it has none. */
@InternalVektorApi
public fun TextDecoration.linePainters(): LinePainters? = painters
