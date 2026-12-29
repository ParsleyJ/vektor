package com.parsleyj.vektor.render

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.CreationBudget
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.InternalVektorApi
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.render.internal.di.RenderKoin
import com.parsleyj.vektor.render.internal.di.svgAwareDecoder
import com.parsleyj.vektor.render.internal.domain.EmbeddedPictureCount

/** [VektorRasterizer.imageDecoder] for pictures that use up the [budget] of the document around them. */
@InternalVektorApi
public fun VektorRasterizer.imageDecoder(
    resolver: AssetResolver,
    budget: CreationBudget,
    onIssue: (SvgIssue) -> Unit,
    fontResolver: FontResolver?,
): ImageDecoder = imageDecoder(resolver, budget, onIssue, fontResolver, null)

/** [VektorRasterizer.imageDecoder] with a shared budget and picture decoder. */
@InternalVektorApi
public fun VektorRasterizer.imageDecoder(
    resolver: AssetResolver,
    budget: CreationBudget,
    onIssue: (SvgIssue) -> Unit,
    fontResolver: FontResolver?,
    imageDecoder: ImageDecoder?,
): ImageDecoder {
    val builtIn = warningImageDecoder(onIssue, imageDecoder) ?: return requireNotNull(imageDecoder) { "custom decoder is required" }
    return svgAwareDecoder(this, builtIn, resolver, fontResolver, EmbeddedPictureCount(budget, onIssue))
}

/** [VektorRasterizer.prepareSvgUnloaded] with what the pictures of [document] left of a [budget]. */
@InternalVektorApi
public fun VektorRasterizer.prepareSvgUnloaded(
    document: SvgDocument,
    budget: CreationBudget,
    onIssue: (SvgIssue) -> Unit,
): PreparedSvg {
    val tree = RenderKoin.projectDocument(document, treeProjector, budget, onIssue, store = null)
    return PreparedSvg(this, document.root.viewBox, tree, document)
}
