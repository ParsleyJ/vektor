package com.parsleyj.vektor.shared.render.domain

import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument

/** Resolves the unresolved image references of a document through the call's asset ports. */
public fun interface AssetLoader {
    /**
     * Resolve the image references in [doc], reading bytes from [source],
     * decoding them through [codec] and reporting failures to [onIssue].
     */
    public suspend fun load(
        doc: SvgDocument,
        source: AssetSource,
        codec: ImageCodec,
        onIssue: (SvgIssue) -> Unit,
    ): SvgDocument
}
