package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.feature.display.outbound.render.DisplayEngine
import com.parsleyj.vektor.feature.display.outbound.render.DisplayPrepared
import com.parsleyj.vektor.feature.display.outbound.render.displayProjectionCache
import com.parsleyj.vektor.feature.display.outbound.render.displayTextMeasureCache
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.shared.render.inbound.facade.inverseFit

/**
 * The `:feature-display` assembly: wires `:feature-display:out-render` into
 * `:feature-display:in-presentation`.
 */
@com.parsleyj.vektor.document.InternalVektorApi
public object DisplayAssembly {
    /** Creates a fresh, stateless display runtime; callers keep it across recompositions. */
    public fun runtime(): DisplayRuntime = FeatureDisplayRuntime()

    private class FeatureDisplayRuntime : DisplayRuntime {
        override fun projectionCache(
            maxBytes: Long,
            maxDocuments: Int,
            maxSubtrees: Int,
        ): ProjectionCache =
            displayProjectionCache(
                maxBytes = maxBytes,
                maxDocuments = maxDocuments,
                maxSubtrees = maxSubtrees,
            )

        override fun textMeasureCache(): TextMeasureCache = displayTextMeasureCache()

        override fun createSession(
            projectionCache: ProjectionCache,
            textMeasureCache: TextMeasureCache,
        ): DisplaySession =
            FeatureDisplaySession(
                engine =
                    DisplayEngine(
                        projectionHolder = projectionCache,
                        textHolder = textMeasureCache,
                    ),
            )
    }

    private class FeatureDisplaySession(
        private val engine: DisplayEngine,
    ) : DisplaySession {
        override suspend fun prepareSvg(
            document: SvgDocument,
            resolver: AssetResolver,
            onIssue: (SvgIssue) -> Unit,
            fontResolver: FontResolver?,
            maxCreatedElements: Int,
            imageDecoder: ImageDecoder?,
        ): PreparedSvg {
            val prepared =
                engine.prepare(
                    document = document,
                    resolver = resolver,
                    onIssue = onIssue,
                    fontLookup = fontResolver?.asFontLookup(),
                    maxCreatedElements = maxCreatedElements,
                    imageDecoder = imageDecoder,
                )
            return preparedSvg(prepared = prepared)
        }

        override fun prepareSvgUnloaded(
            document: SvgDocument,
            maxCreatedElements: Int,
            onIssue: (SvgIssue) -> Unit,
        ): PreparedSvg =
            preparedSvg(
                prepared =
                    engine.projectUnloaded(
                        document = document,
                        budget = CreationBudget(maxCreatedElements = maxCreatedElements),
                        onIssue = onIssue,
                    ),
            )

        override fun prepareSvgUnloaded(
            document: SvgDocument,
            budget: CreationBudget,
            onIssue: (SvgIssue) -> Unit,
        ): PreparedSvg =
            preparedSvg(
                prepared =
                    engine.projectUnloaded(
                        document = document,
                        budget = budget,
                        onIssue = onIssue,
                    ),
            )

        override fun imageDecoder(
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

        override suspend fun loadAssets(
            doc: SvgDocument,
            resolver: AssetResolver,
            decoder: ImageDecoder,
            onIssue: (SvgIssue) -> Unit,
        ): SvgDocument =
            engine.loadAssets(
                doc = doc,
                resolver = resolver,
                decoder = decoder,
                onIssue = onIssue,
            )

        override suspend fun parseSvg(
            xml: String,
            strict: Boolean,
            unknown: UnknownPolicy,
        ): ParsedSvg {
            val parsed = engine.parseSvg(xml = xml, strict = strict, unknown = unknown)
            return ParsedSvg(doc = parsed.doc, issues = parsed.issues)
        }

        private fun preparedSvg(prepared: DisplayPrepared): PreparedSvg =
            PreparedSvg(
                viewBox = prepared.viewBox,
                tree = prepared.tree,
                resolved = prepared.resolved,
                dependsOnFontResolver = prepared.dependsOnFontResolver,
                fitTree = { tree, fit -> engine.toCanvas(tree = tree, fit = fit) },
                renderer = ComposeCanvasRenderer(),
                toDocument = ::inverseFit,
            )
    }
}
