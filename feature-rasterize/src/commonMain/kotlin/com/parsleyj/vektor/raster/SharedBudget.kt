package com.parsleyj.vektor.raster

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument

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
): ImageDecoder =
    engine.imageDecoder(
        resolver = resolver,
        budget = budget,
        onIssue = onIssue,
        fontLookup = fontResolver?.asFontLookup(),
        imageDecoder = imageDecoder,
    )

/** [VektorRasterizer.prepareSvgUnloaded] with what the pictures of [document] left of a [budget]. */
@InternalVektorApi
public fun VektorRasterizer.prepareSvgUnloaded(
    document: SvgDocument,
    budget: CreationBudget,
    onIssue: (SvgIssue) -> Unit,
): PreparedSvg =
    preparedSvg(
        viewBox = document.root.viewBox,
        tree = engine.projectUnloaded(document = document, budget = budget, onIssue = onIssue),
        resolved = document,
    )
