package com.parsleyj.vektor.render

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.render.internal.di.svgAwareDecoder
import com.parsleyj.vektor.shared.render.inbound.facade.EmbeddedPictureCount
import com.parsleyj.vektor.infra.draw.assembly.warningImageDecoder

/** [VektorRasterizer.imageDecoder] for pictures that use up the [budget] of the document around them. */
@InternalVektorApi
public fun VektorRasterizer.imageDecoder(
    resolver: AssetResolver,
    budget: CreationBudget,
    onIssue: (SvgIssue) -> Unit,
    fontResolver: FontResolver?,
): ImageDecoder =
    imageDecoder(
        resolver = resolver,
        budget = budget,
        onIssue = onIssue,
        fontResolver = fontResolver,
        imageDecoder = null,
    )

/** [VektorRasterizer.imageDecoder] with a shared budget and picture decoder. */
@InternalVektorApi
public fun VektorRasterizer.imageDecoder(
    resolver: AssetResolver,
    budget: CreationBudget,
    onIssue: (SvgIssue) -> Unit,
    fontResolver: FontResolver?,
    imageDecoder: ImageDecoder?,
): ImageDecoder {
    val builtIn =
        warningImageDecoder(onIssue = onIssue, decoder = imageDecoder)
            ?: return requireNotNull(value = imageDecoder) { "custom decoder is required" }
    return svgAwareDecoder(
        rasterizer = this,
        platform = builtIn,
        resolver = resolver,
        fontResolver = fontResolver,
        pictures = EmbeddedPictureCount(budget = budget, onIssue = onIssue),
    )
}

/** [VektorRasterizer.prepareSvgUnloaded] with what the pictures of [document] left of a [budget]. */
@InternalVektorApi
public fun VektorRasterizer.prepareSvgUnloaded(
    document: SvgDocument,
    budget: CreationBudget,
    onIssue: (SvgIssue) -> Unit,
): PreparedSvg {
    val tree =
        preparation.projectDocument(
            document = document,
            projector = treeProjector,
            budget = budget,
            onIssue = onIssue,
            store = null,
        )
    return PreparedSvg(rasterizer = this, viewBox = document.root.viewBox, tree = tree, resolved = document)
}
