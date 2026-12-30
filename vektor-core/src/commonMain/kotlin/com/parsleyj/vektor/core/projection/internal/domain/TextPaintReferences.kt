package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.painters
import com.parsleyj.vektor.core.style.internal.domain.paintsOnly

private val UNPAINTED: Style = Style()

/** What the fill and the stroke of this style refer to. */
internal fun Style.paintReferences(): List<Reference> =
    listOfNotNull(
        serverId(fill)?.let { Reference(ReferenceKind.FILL, it) },
        serverId(stroke)?.let { Reference(ReferenceKind.STROKE, it) },
    )

/**
 * The style of a part of a text that has its [own] and lies in one with this style, as far as its
 * paints go. `null` when it is painted like the text around it, which builds nothing again.
 */
internal fun Style.paintsOfPart(own: Style): Style? =
    if (own.paintsOnly() == UNPAINTED) {
        null
    } else {
        copy(fill = own.fill ?: fill, stroke = own.stroke ?: stroke)
    }

/**
 * Call [follow] with every paint reference of [text] and its parts, once for each time that it is
 * built, and with the style it is in, as [resolve] gives it.
 */
internal fun forEachPaintReference(
    text: SvgText,
    resolve: (Style) -> Style,
    follow: (Reference, Style) -> Unit,
) {
    for (style in paintedStyles(text).map(resolve)) {
        style.paintReferences().forEach { follow(it, style) }
    }
}

private fun paintedStyles(text: SvgText): List<Style> =
    if (isSkipped(text)) {
        emptyList()
    } else {
        (listOf(text.style.paintsOnly()) + text.style.textDecoration.painters()).distinct() + paintedStyles(text.runs, text.style)
    }

private fun paintedStyles(
    runs: List<SvgTextRun>,
    around: Style,
): List<Style> =
    runs.flatMap { run ->
        when (run) {
            is SvgTextRun.Text -> emptyList()
            is SvgTextRun.Tspan -> paintedStyles(run.style, run.runs, around)
            is SvgTextRun.Tref -> paintedStyles(run.style, emptyList(), around)
            is SvgTextRun.TextPath -> paintedStyles(run.style, run.runs, around)
        }
    }

private fun paintedStyles(
    own: Style,
    runs: List<SvgTextRun>,
    around: Style,
): List<Style> {
    val painted = around.paintsOfPart(own)
    return listOfNotNull(painted) + paintedStyles(runs, painted ?: around)
}
