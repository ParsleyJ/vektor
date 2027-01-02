package com.parsleyj.vektor.samples

import androidx.compose.runtime.Composable
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.write.writeSvg

/**
 * The SVG text of this document as the library's writer serialises it, re-indented one element
 * per line. Content the writer cannot express is left out of the text (its issues are not shown
 * here).
 */
internal fun SvgDocument.toSvgSource(): String = prettyPrintSvg(svg = writeSvg(doc = this).svg)

/**
 * A collapsed-by-default "Show source" box for a demo: expanded, it shows [document] as
 * the SVG text it currently is, so the source follows every live mutation. The text is only
 * produced while the box is expanded.
 */
@Composable
internal fun SvgSourceBox(document: SvgDocument) {
    SourceSection(source = { document.toSvgSource() })
}
