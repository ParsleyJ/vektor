package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.painters
import com.parsleyj.vektor.document.style.internal.domain.paintsOnly

private val UNPAINTED: Style = Style()

/** What the fill and the stroke of this style refer to. */
internal fun Style.paintReferences(): List<Reference> =
    listOfNotNull(
        serverId(paint = fill)?.let { Reference(kind = ReferenceKind.FILL, id = it) },
        serverId(paint = stroke)?.let { Reference(kind = ReferenceKind.STROKE, id = it) },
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
    for (style in paintedStyles(text = text).map(transform = resolve)) {
        style.paintReferences().forEach { follow(it, style) }
    }
}

private fun paintedStyles(text: SvgText): List<Style> =
    if (isSkipped(node = text)) {
        emptyList()
    } else {
        (listOf(element = text.style.paintsOnly()) + text.style.textDecoration.painters()).distinct() +
            paintedStyles(runs = text.runs, around = text.style)
    }

private fun paintedStyles(
    runs: List<SvgTextRun>,
    around: Style,
): List<Style> =
    runs.flatMap { run ->
        when (run) {
            is SvgTextRun.Text -> emptyList()
            is SvgTextRun.Tspan -> paintedStyles(own = run.style, runs = run.runs, around = around)
            is SvgTextRun.Tref -> paintedStyles(own = run.style, runs = emptyList(), around = around)
            is SvgTextRun.TextPath -> paintedStyles(own = run.style, runs = run.runs, around = around)
        }
    }

private fun paintedStyles(
    own: Style,
    runs: List<SvgTextRun>,
    around: Style,
): List<Style> {
    val painted = around.paintsOfPart(own = own)
    return listOfNotNull(element = painted) + paintedStyles(runs = runs, around = painted ?: around)
}
