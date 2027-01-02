package com.parsleyj.vektor.document

import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgTitle

/**
 * The document's accessible title — the text of the FIRST direct
 * [SvgTitle] child of [SvgDocument.root] (first-wins), or `null` when
 * the root has no direct `<title>`. A `<title>` nested under a `<g>`
 * (or any non-root container) is NOT the document title and is ignored:
 * only `root.children` is scanned, one level deep.
 *
 * Returned verbatim — the parser already trims leading/trailing
 * whitespace at parse time, so no extra trim/collapse is applied here.
 */
public val SvgDocument.title: String?
    get() =
        root.children
            .filterIsInstance<SvgTitle>()
            .firstOrNull()
            ?.text

/**
 * The document's accessible description — the text of the FIRST direct
 * [SvgDesc] child of [SvgDocument.root] (first-wins), or `null` when the
 * root has no direct `<desc>`. Like [title], only `root.children` is
 * scanned one level deep; a nested `<desc>` is ignored. Returned
 * verbatim (parser trims at parse time).
 */
public val SvgDocument.description: String?
    get() =
        root.children
            .filterIsInstance<SvgDesc>()
            .firstOrNull()
            ?.text

/**
 * The document's metadata — the verbatim inner XML ([SvgMetadata.rawXml])
 * of the FIRST direct [SvgMetadata] child of [SvgDocument.root]
 * (first-wins), or `null` when the root has no direct `<metadata>`. Like
 * [title], only `root.children` is scanned one level deep.
 */
public val SvgDocument.metadata: String?
    get() =
        root.children
            .filterIsInstance<SvgMetadata>()
            .firstOrNull()
            ?.rawXml
