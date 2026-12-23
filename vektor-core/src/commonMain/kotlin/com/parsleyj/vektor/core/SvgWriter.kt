package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.writer.internal.inbound.WriteScope
import com.parsleyj.vektor.core.writer.internal.inbound.rootElement
import com.parsleyj.vektor.core.writer.internal.inbound.serialize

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
 * For the supported subset, parsing the output again yields a document equal
 * to [doc] up to fresh `NodeId`s. Content outside that subset is left out and
 * reported in [SvgWriteResult.issues]; it is never dropped silently. The
 * writer never throws.
 *
 * Output is normalised, not source-preserving: transforms are written as
 * `matrix(...)`, path data as absolute commands, styles as presentation
 * attributes, and `data-*` attributes in document order.
 */
public fun writeSvg(doc: SvgDocument): SvgWriteResult {
    val scope = WriteScope()
    val svg = serialize(rootElement(doc.root, scope), scope)
    return SvgWriteResult(svg, scope.issuesSnapshot())
}
