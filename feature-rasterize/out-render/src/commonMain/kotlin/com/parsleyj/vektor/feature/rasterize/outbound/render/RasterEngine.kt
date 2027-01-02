package com.parsleyj.vektor.feature.rasterize.outbound.render

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.infra.draw.assembly.RenderTextMeasureCache
import com.parsleyj.vektor.infra.draw.assembly.TreeRenderer
import com.parsleyj.vektor.infra.draw.assembly.platformTextMeasurer
import com.parsleyj.vektor.infra.draw.assembly.warningImageDecoder
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.ProjectionToken
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.parse.assembly.SvgParseAssembly
import com.parsleyj.vektor.shared.parse.inbound.facade.SvgParserFactory
import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly
import com.parsleyj.vektor.shared.render.assembly.loadAssets
import com.parsleyj.vektor.shared.render.inbound.facade.DocProjectionKey
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentPreparation
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentProjectionCache
import com.parsleyj.vektor.shared.render.inbound.facade.EmbeddedPictureCount
import com.parsleyj.vektor.shared.render.inbound.facade.LoadFailures
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgParser
import com.parsleyj.vektor.shared.render.inbound.facade.NoProjectionCache
import com.parsleyj.vektor.shared.render.inbound.facade.ProjectionStore
import com.parsleyj.vektor.shared.render.inbound.facade.TreeProjector
import com.parsleyj.vektor.shared.render.inbound.facade.inverseFit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.unit.Density as ComposeDensity

private const val DEFAULT_SYSTEM_LANGUAGE: String = "en"
private const val TEXT_MEASURE_CACHE_MESSAGE: String =
    "textMeasureCache must come from the render module's textMeasureCache() factory"
private const val CUSTOM_DECODER_MESSAGE: String = "custom decoder is required"

/**
 * The headless rasterization mechanism: projects a document through shared-render,
 * draws it through infra-draw, and returns a [RasterImageImpl] backed by a Compose bitmap.
 *
 * It lives in the outbound adapter so the public raster API stays free of Compose types.
 */
public class RasterEngine(
    public val pipeline: VektorPipeline,
    public val treeRenderer: TreeRenderer,
    private val projectionCache: DocumentProjectionCache,
    private val sharedBudget: CreationBudget? = null,
    private val projectionHolder: ProjectionCache? = null,
    private val textHolder: TextMeasureCache? = null,
    private val parser: SvgParserFactory = SvgParseAssembly.parserFactory(),
) {
    /** Reuse and projection of whole documents. */
    public val preparation: DocumentPreparation =
        RenderAssembly.documentPreparation(droppedEffects = PlatformDroppedEffectReporter)

    /** The projector for this engine's pipeline and holder. */
    public val treeProjector: TreeProjector =
        RenderAssembly.treeProjector(pipeline = pipeline, holder = projectionHolder)

    /** The parser port used for nested SVG pictures. */
    public val nestedParser: NestedSvgParser =
        VektorNestedSvgParser { text ->
            parser
                .create(
                    xml = text,
                    strict = false,
                    unknown = UnknownPolicy.Drop,
                    css = CssPolicy.Inline,
                    systemLanguages = listOf(DEFAULT_SYSTEM_LANGUAGE),
                ).parse()
                .doc
        }

    /** Rasterize [document] into a bitmap-backed image. */
    public suspend fun rasterize(
        document: SvgDocument,
        width: Int,
        height: Int,
        density: Float,
        background: Int,
        paddingLeft: Float,
        paddingTop: Float,
        paddingRight: Float,
        paddingBottom: Float,
        viewId: String?,
        assetResolver: AssetResolver = DataUriAssetResolver(),
        fontLookup: FontLookup? = null,
        fontResolverToken: Any? = null,
        maxCreatedElements: Int,
        onIssue: (SvgIssue) -> Unit,
        imageDecoder: ImageDecoder?,
        effects: ShaderEffects,
        timeSeconds: Float,
    ): RasterImageImpl {
        val budget = sharedBudget ?: CreationBudget(maxCreatedElements = maxCreatedElements)
        val collector = IssueCollector(forward = onIssue)
        val geo =
            computeOutputGeometry(
                width = width,
                height = height,
                density = density,
                paddingLeft = paddingLeft,
                paddingTop = paddingTop,
                paddingRight = paddingRight,
                paddingBottom = paddingBottom,
            )
        val bitmap =
            ImageBitmap(
                width = geo.pixelWidth,
                height = geo.pixelHeight,
                config = ImageBitmapConfig.Argb8888,
            )
        val canvas = Canvas(image = bitmap)
        canvas.drawRect(
            left = 0f,
            top = 0f,
            right = geo.pixelWidth.toFloat(),
            bottom = geo.pixelHeight.toFloat(),
            paint = Paint().apply { color = ComposeColor(color = background) },
        )
        if (geo.fitWidth <= 0f || geo.fitHeight <= 0f) {
            collector.report(
                issue =
                    SvgIssue(
                        severity = Severity.Warning,
                        message = PADDING_EXCEEDED_MESSAGE,
                        source = null,
                    ),
            )
            return RasterImageImpl(bitmap = bitmap)
        }
        // Prepare-time, once per call (never inside the draw block), through
        // the projection cache; the dropped-effect diagnosis runs on hit and miss.
        val cacheKey =
            DocProjectionKey(
                document = document,
                resolverToken = ProjectionToken(value = assetResolver),
                viewport = null,
                decoderToken = imageDecoder?.let(::ProjectionToken),
                maxCreatedElements = maxCreatedElements,
            )
        currentCoroutineContext().ensureActive()
        val tree =
            preparation.reuseProjection(
                cache = projectionCache,
                key = cacheKey,
                fontResolver = fontResolverToken?.let(::ProjectionToken),
                onIssue = collector::report,
            )
                ?: run {
                    // SVG-in-image: the default decoder falls back to
                    // parsing + off-screen rasterizing SVG payloads, up to a depth.
                    val failures = LoadFailures()
                    val pictures =
                        EmbeddedPictureCount(
                            budget = budget,
                            onIssue = collector::report,
                            onLoadFailure = { issue ->
                                failures.noteNested()
                                collector.report(issue = issue)
                            },
                        )
                    val builtIn = warningImageDecoder(onIssue = collector::report, decoder = imageDecoder)
                    val svgDecoder =
                        builtIn?.let {
                            svgAwareDecoder(
                                engine = this,
                                platform = it,
                                resolver = assetResolver,
                                fontLookup = fontLookup,
                                pictures = pictures,
                            )
                        }
                    val loaded =
                        loadAssets(
                            doc = document,
                            resolver = failures.watch(resolver = assetResolver),
                            decoder =
                                failures.watch(
                                    decoder =
                                        svgDecoder
                                            ?: requireNotNull(value = imageDecoder) { CUSTOM_DECODER_MESSAGE },
                                ),
                            onIssue = collector::report,
                        )
                    val store =
                        if (failures.hasAny) {
                            null
                        } else {
                            ProjectionStore(
                                cache = projectionCache,
                                key = cacheKey,
                                dependsOnFonts = svgDecoder?.decodedSvg == true,
                                fontResolver = fontResolverToken?.let(::ProjectionToken),
                                loadIssues = collector.issues,
                            )
                        }
                    currentCoroutineContext().ensureActive()
                    preparation.projectDocument(
                        document = loaded,
                        projector = treeProjector,
                        budget = budget,
                        onIssue = collector::report,
                        store = store,
                    )
                }
        val measurer = textMeasurer()
        if (measurer == null && tree.containsText()) {
            collector.report(
                issue =
                    SvgIssue(
                        severity = Severity.Warning,
                        message = NO_TEXT_MEASURER_MESSAGE,
                        source = null,
                    ),
            )
        }
        if (fontLookup != null && measurer != null) {
            reportUnresolvedFonts(tree = tree, resolver = fontLookup, onIssue = collector::report)
        }
        currentCoroutineContext().ensureActive()
        val fit =
            headlessContentFit(
                document = document,
                geo = geo,
                density = density,
                viewOverride = resolveViewById(document = document, viewId = viewId),
            )
        CanvasDrawScope().draw(
            density = ComposeDensity(density = density),
            layoutDirection = LayoutDirection.Ltr,
            canvas = canvas,
            size = ComposeSize(width = geo.pixelWidth.toFloat(), height = geo.pixelHeight.toFloat()),
        ) {
            treeRenderer.draw(
                scope = this,
                tree = pipeline.toCanvas(tree = tree, fit = fit),
                textMeasurer = measurer,
                fontResolver = fontLookup,
                slotPainter = null,
                initialAmbientScale = 1f,
                effects = effects,
                onIssue = collector::report,
                canvasToDocument = inverseFit(fit = fit),
                timeSeconds = timeSeconds,
            )
        }
        return RasterImageImpl(bitmap = bitmap)
    }

    /** Prepare [document] for drawing: load its pictures and project it. */
    public suspend fun prepare(
        document: SvgDocument,
        resolver: AssetResolver,
        onIssue: (SvgIssue) -> Unit,
        fontLookup: FontLookup? = null,
        maxCreatedElements: Int,
        imageDecoder: ImageDecoder?,
    ): PreparedData {
        val budget = CreationBudget(maxCreatedElements = maxCreatedElements)
        val pictures = EmbeddedPictureCount(budget = budget, onIssue = onIssue)
        val builtIn = warningImageDecoder(onIssue = onIssue, decoder = imageDecoder)
        val decoder =
            builtIn?.let {
                svgAwareDecoder(
                    engine = this,
                    platform = it,
                    resolver = resolver,
                    fontLookup = fontLookup,
                    pictures = pictures,
                )
            }
        val loaded =
            loadAssets(
                doc = document,
                resolver = resolver,
                decoder = decoder ?: requireNotNull(value = imageDecoder) { CUSTOM_DECODER_MESSAGE },
                onIssue = onIssue,
            )
        val tree =
            preparation.projectDocument(
                document = loaded,
                projector = treeProjector,
                budget = budget,
                onIssue = onIssue,
                store = null,
            )
        return PreparedData(
            viewBox = loaded.root.viewBox,
            tree = tree,
            resolved = loaded,
            dependsOnFontResolver = decoder?.decodedSvg == true,
        )
    }

    /** Project [document] without loading its pictures. */
    public fun projectUnloaded(
        document: SvgDocument,
        budget: CreationBudget,
        onIssue: (SvgIssue) -> Unit,
    ): List<Renderable> =
        preparation.projectDocument(
            document = document,
            projector = treeProjector,
            budget = budget,
            onIssue = onIssue,
            store = null,
        )

    /** Build the decoder [prepare] loads pictures with. */
    public fun imageDecoder(
        resolver: AssetResolver,
        budget: CreationBudget,
        onIssue: (SvgIssue) -> Unit,
        fontLookup: FontLookup?,
        imageDecoder: ImageDecoder?,
    ): ImageDecoder {
        val builtIn =
            warningImageDecoder(onIssue = onIssue, decoder = imageDecoder)
                ?: return requireNotNull(value = imageDecoder) { CUSTOM_DECODER_MESSAGE }
        return svgAwareDecoder(
            engine = this,
            platform = builtIn,
            resolver = resolver,
            fontLookup = fontLookup,
            pictures = EmbeddedPictureCount(budget = budget, onIssue = onIssue),
        )
    }

    /** This engine for the pictures inside a document: they use up [budget] and are not cached. */
    public fun forPictures(budget: CreationBudget): RasterEngine =
        RasterEngine(
            pipeline = pipeline,
            treeRenderer = treeRenderer,
            projectionCache = NoProjectionCache,
            sharedBudget = budget,
            projectionHolder = projectionHolder,
            textHolder = textHolder,
            parser = parser,
        )

    private fun textMeasurer(): TextMeasurer? {
        val holder: TextMeasureCache = textHolder ?: return platformTextMeasurer()
        require(value = holder is RenderTextMeasureCache) { TEXT_MEASURE_CACHE_MESSAGE }
        return holder.measurer
    }
}
