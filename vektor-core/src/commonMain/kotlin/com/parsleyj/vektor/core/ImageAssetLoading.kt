package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.internal.domain.LoadAssets
import com.parsleyj.vektor.core.internal.outbound.DecoderImageCodec
import com.parsleyj.vektor.core.internal.outbound.ResolverAssetSource
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument

/**
 * Resolves every [ImageRef.Unresolved] `<image>` in [doc] through
 * [resolver] and [decoder], returning a document in which successfully
 * decoded images carry [ImageRef.Resolved] refs.
 *
 * **Behaviour**
 * - Each distinct unresolved href is passed to [resolver] once per call, across
 *   `<image>`, pattern tiles and `feImage`. Its bytes are decoded once and the
 *   resulting image or failure is shared by every reference.
 * - On any failure (resolver or decoder returns `null` or throws), the node stays
 *   [ImageRef.Unresolved] and a [Severity.Warning] [SvgIssue] is emitted
 *   via [onIssue]; after an exception it says why.
 * - The function never throws for asset-resolution problems. A cancelled
 *   caller ends cancelled, and an [Error] passes through.
 * - A document with nothing to resolve is returned reference-equal
 *   (structural-sharing contract).
 *
 * **Usage**
 * Projection does not call this. `VektorRasterizer.rasterize(...)` and the `Vektor`
 * composable wrap it automatically; call it explicitly only when
 * driving the pipeline manually (before `renderTree`).
 *
 * @param doc the document to process.
 * @param resolver supplies encoded bytes for an href, or `null` when
 *   the href is not handled by this resolver.
 * @param decoder decodes encoded bytes into a [DecodedImage], or `null`
 *   when the payload is not a supported image format.
 * @param onIssue receives a [Severity.Warning] [SvgIssue] for every
 *   reference that could not be fully resolved and decoded.
 *
 * **Gotchas**
 * - The supplied decoder determines whether a nested SVG can be decoded.
 *   `DefaultImageDecoder` handles raster pictures only. It makes very large
 *   ones smaller without a warning here.
 */
public suspend fun loadAssets(
    doc: SvgDocument,
    resolver: AssetResolver,
    decoder: ImageDecoder,
    onIssue: (SvgIssue) -> Unit = {},
): SvgDocument =
    LoadAssets()(
        doc = doc,
        source = ResolverAssetSource(resolver = resolver),
        codec = DecoderImageCodec(decoder = decoder),
        onIssue = onIssue,
    )
