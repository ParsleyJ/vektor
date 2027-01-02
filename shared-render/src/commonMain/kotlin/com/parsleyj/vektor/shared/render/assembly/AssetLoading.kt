package com.parsleyj.vektor.shared.render.assembly

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.shared.render.outbound.assets.loadAssets as outAssetsLoadAssets

/**
 * Resolves every unresolved `<image>` reference in [doc] through [resolver] and [decoder],
 * returning a document in which successfully decoded images carry resolved references.
 *
 * **Behaviour**
 * - Each distinct unresolved href is passed to [resolver] once per call, across
 *   `<image>`, pattern tiles and `feImage`. Its bytes are decoded once and the
 *   resulting image or failure is shared by every reference.
 * - On any failure (resolver or decoder returns `null` or throws), the node stays
 *   unresolved and a Warning [SvgIssue] is emitted via [onIssue]; after an exception it says why.
 * - The function never throws for asset-resolution problems. A cancelled
 *   caller ends cancelled, and an [Error] passes through.
 * - A document with nothing to resolve is returned reference-equal
 *   (structural-sharing contract).
 *
 * @param doc the document to process.
 * @param resolver supplies encoded bytes for an href, or `null` when the href is not handled.
 * @param decoder decodes encoded bytes into a decoded image, or `null` when the payload is unsupported.
 * @param onIssue receives a Warning [SvgIssue] for every reference that could not be resolved and decoded.
 */
public suspend fun loadAssets(
    doc: SvgDocument,
    resolver: AssetResolver,
    decoder: ImageDecoder,
    onIssue: (SvgIssue) -> Unit = {},
): SvgDocument =
    outAssetsLoadAssets(
        doc = doc,
        resolver = resolver,
        decoder = decoder,
        onIssue = onIssue,
    )
