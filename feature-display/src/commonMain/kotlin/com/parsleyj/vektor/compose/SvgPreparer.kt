package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache

/**
 * Prepares documents for drawing without Compose: the `PreparedSvg` counterpart of `Vektor`.
 *
 * Use one instance per screen or document group so its caller-owned caches are shared.
 */
public class SvgPreparer(
    projectionCache: ProjectionCache = projectionCache(),
    textMeasureCache: TextMeasureCache = textMeasureCache(),
) {
    private val session: DisplaySession =
        DisplayAssembly
            .runtime()
            .createSession(
                projectionCache = projectionCache,
                textMeasureCache = textMeasureCache,
            )

    /**
     * Prepare [document] for drawing: resolve its `<image>` assets through [resolver] and project it
     * to a viewBox-space renderable tree.
     */
    public suspend fun prepareSvg(
        document: SvgDocument,
        resolver: AssetResolver,
        onIssue: (SvgIssue) -> Unit = {},
        fontResolver: FontResolver? = null,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
        imageDecoder: ImageDecoder? = null,
    ): PreparedSvg =
        session.prepareSvg(
            document = document,
            resolver = resolver,
            onIssue = onIssue,
            fontResolver = fontResolver,
            maxCreatedElements = maxCreatedElements,
            imageDecoder = imageDecoder,
        )

    /** Project [document] without loading its pictures. */
    public fun prepareSvgUnloaded(
        document: SvgDocument,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
        onIssue: (SvgIssue) -> Unit = {},
    ): PreparedSvg =
        session.prepareSvgUnloaded(
            document = document,
            maxCreatedElements = maxCreatedElements,
            onIssue = onIssue,
        )

    /** The decoder for pictures inside a display document. */
    public fun imageDecoder(
        resolver: AssetResolver,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
        onIssue: (SvgIssue) -> Unit = {},
        fontResolver: FontResolver? = null,
        imageDecoder: ImageDecoder? = null,
    ): ImageDecoder =
        session.imageDecoder(
            resolver = resolver,
            budget = com.parsleyj.vektor.document.CreationBudget(maxCreatedElements = maxCreatedElements),
            onIssue = onIssue,
            fontResolver = fontResolver,
            imageDecoder = imageDecoder,
        )
}
