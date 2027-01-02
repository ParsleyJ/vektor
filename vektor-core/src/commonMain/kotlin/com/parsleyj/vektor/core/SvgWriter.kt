package com.parsleyj.vektor.core

import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.core.writer.internal.inbound.WriteScope
import com.parsleyj.vektor.core.writer.internal.inbound.alphaToOpacity
import com.parsleyj.vektor.core.writer.internal.inbound.rootElement
import com.parsleyj.vektor.core.writer.internal.inbound.serialize
import com.parsleyj.vektor.core.writer.internal.inbound.useReach

/**
 * The output of [writeSvg]: the SVG text plus every issue raised while
 * writing it.
 *
 * @property svg the serialised document, one line, no XML declaration.
 * @property issues one [Severity.Warning] per item the writer could not
 *   express and so left out (an unsupported element with its subtree, or an
 *   unsupported presentation property), in document order.
 */
public data class SvgWriteResult(
    val svg: String,
    val issues: List<SvgIssue>,
)

/**
 * Serialise [doc] back to SVG text (ADR-0027).
 *
 * For the supported subset, parsing the output again yields a document that
 * draws the same picture as [doc], and writing that one again gives the same
 * text. The two documents can differ in form: the alpha of a colour is written
 * as an opacity property, a `transform-origin` becomes part of the matrix when
 * its point is known, and a nested `<svg>` that is not only moved gets a `<g>`
 * around it. Content outside that subset is left out and reported in
 * [SvgWriteResult.issues]; it is never dropped silently. The writer never
 * throws.
 *
 * The same edit can therefore act differently on the document read back. A new
 * fill or stroke colour keeps the opacity property that now holds the alpha of
 * the old one. A new transform no longer uses the old `transform-origin`.
 * Reordering, slots placed above or below a nested `<svg>`, and its transform
 * work inside the `<g>` around it.
 *
 * Output is normalised, not source-preserving: transforms are written as
 * `matrix(...)`, path data as absolute commands, styles as presentation
 * attributes (in a `style` attribute for the properties that have none), and
 * `data-*` attributes in document order.
 */
public fun writeSvg(doc: SvgDocument): SvgWriteResult {
    val reach = useReach(doc = doc)
    val scope = WriteScope(doc = doc, useTargets = reach.targets)
    val svg =
        serialize(root = rootElement(root = alphaToOpacity(doc = doc, reach = reach), scope = scope), scope = scope)
    return SvgWriteResult(svg = svg, issues = scope.issuesSnapshot())
}
