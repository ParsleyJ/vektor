package com.parsleyj.vektor.feature.display.outbound.render

import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density as ComposeDensity
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Size as CoreSize
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.infra.draw.assembly.RenderTextMeasureCache
import com.parsleyj.vektor.infra.draw.assembly.TreeRenderer
import com.parsleyj.vektor.infra.draw.assembly.platformTextMeasurer
import com.parsleyj.vektor.infra.draw.assembly.warningImageDecoder
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.scene.internal.domain.forEachDrawnNode
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.shaderEffectsOf
import com.parsleyj.vektor.shared.parse.assembly.SvgParseAssembly
import com.parsleyj.vektor.shared.parse.inbound.facade.SvgParserFactory
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly
import com.parsleyj.vektor.shared.render.assembly.loadAssets as sharedLoadAssets
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentPreparation
import com.parsleyj.vektor.shared.render.inbound.facade.EmbeddedPictureCount
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgParser
import com.parsleyj.vektor.shared.render.inbound.facade.TreeProjector
import com.parsleyj.vektor.shared.render.inbound.facade.inverseFit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val DEFAULT_SYSTEM_LANGUAGE: String = "en"
private const val TEXT_MEASURE_CACHE_MESSAGE: String =
    "textMeasureCache must come from the render module's textMeasureCache() factory"
private const val CUSTOM_DECODER_MESSAGE: String = "custom decoder is required"
private const val TRANSPARENT_ARGB: Int = 0
private const val UNIT_DENSITY: Float = 1f
private const val ZERO_TIME: Float = 0f
private const val NO_TEXT_MEASURER_MESSAGE: String =
    "no headless TextMeasurer on this platform; text elements are skipped " +
        "(the Vektor composable renders them via rememberTextMeasurer)"

/**
 * The display preparation mechanism: projects a document through shared-render,
 * draws it through infra-draw, and handles nested SVG `<image>` references.
 */
public class DisplayEngine(
    private val projectionHolder: ProjectionCache? = null,
    private val textHolder: TextMeasureCache? = null,
    private val sharedBudget: CreationBudget? = null,
) {
    private val pipeline: VektorPipeline = ProjectAssembly.pipeline()
    private val preparation: DocumentPreparation =
        RenderAssembly.documentPreparation(droppedEffects = PlatformDroppedEffectReporter)
    private val treeProjector: TreeProjector =
        RenderAssembly.treeProjector(pipeline = pipeline, holder = projectionHolder)
    private val parserFactory: SvgParserFactory = SvgParseAssembly.parserFactory()
    private val treeRenderer: TreeRenderer = ComposeCanvasRenderer()

    internal val nestedParser: NestedSvgParser =
        DisplayNestedSvgParser { text ->
            parserFactory
                .create(
                    xml = text,
                    strict = false,
                    unknown = UnknownPolicy.Drop,
                    css = CssPolicy.Inline,
                    systemLanguages = listOf(element = DEFAULT_SYSTEM_LANGUAGE),
                ).parse()
                .doc
        }

    /** Parse SVG markup with the display defaults. */
    public fun parseSvg(
        xml: String,
        strict: Boolean,
        unknown: UnknownPolicy,
    ): DisplayParseResult {
        val outcome =
            parserFactory
                .create(
                    xml = xml,
                    strict = strict,
                    unknown = unknown,
                    css = CssPolicy.Inline,
                    systemLanguages = listOf(element = DEFAULT_SYSTEM_LANGUAGE),
                ).parse()
        return DisplayParseResult(doc = outcome.doc, issues = outcome.issues)
    }

    /** Map the viewBox-space tree into canvas space. */
    public fun toCanvas(
        tree: List<Renderable>,
        fit: Affine,
    ): List<Renderable> = pipeline.toCanvas(tree = tree, fit = fit)

    /** Project [document] without loading its pictures. */
    public fun projectUnloaded(
        document: SvgDocument,
        budget: CreationBudget,
        onIssue: (SvgIssue) -> Unit,
    ): DisplayPrepared {
        val tree =
            preparation.projectDocument(
                document = document,
                projector = treeProjector,
                budget = budget,
                onIssue = onIssue,
                store = null,
            )
        return DisplayPrepared(
            viewBox = document.root.viewBox,
            tree = tree,
            resolved = document,
            dependsOnFontResolver = false,
        )
    }

    /** Prepare [document] for drawing: load its pictures and project it. */
    public suspend fun prepare(
        document: SvgDocument,
        resolver: AssetResolver,
        onIssue: (SvgIssue) -> Unit,
        fontLookup: FontLookup? = null,
        maxCreatedElements: Int,
        imageDecoder: ImageDecoder? = null,
    ): DisplayPrepared {
        val budget = CreationBudget(maxCreatedElements = maxCreatedElements)
        val pictures = EmbeddedPictureCount(budget = budget, onIssue = onIssue)
        val builtIn = warningImageDecoder(onIssue = onIssue, decoder = imageDecoder)
        val decoder =
            builtIn?.let {
                displaySvgAwareDecoder(
                    engine = this,
                    platform = it,
                    resolver = resolver,
                    fontLookup = fontLookup,
                    pictures = pictures,
                )
            }
        val loaded =
            sharedLoadAssets(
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
        return DisplayPrepared(
            viewBox = loaded.root.viewBox,
            tree = tree,
            resolved = loaded,
            dependsOnFontResolver = decoder?.decodedSvg == true,
        )
    }

    /** Build the decoder used for pictures inside a display document. */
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
        return displaySvgAwareDecoder(
            engine = this,
            platform = builtIn,
            resolver = resolver,
            fontLookup = fontLookup,
            pictures = EmbeddedPictureCount(budget = budget, onIssue = onIssue),
        )
    }

    /** Resolve every unresolved `<image>` reference in [doc] through [resolver] and [decoder]. */
    public suspend fun loadAssets(
        doc: SvgDocument,
        resolver: AssetResolver,
        decoder: ImageDecoder,
        onIssue: (SvgIssue) -> Unit,
    ): SvgDocument = sharedLoadAssets(doc = doc, resolver = resolver, decoder = decoder, onIssue = onIssue)

    /** This engine for the pictures inside a document: they use up [budget] and are not cached. */
    public fun forPictures(budget: CreationBudget): DisplayEngine =
        DisplayEngine(projectionHolder = projectionHolder, textHolder = textHolder, sharedBudget = budget)

    internal suspend fun rasterizeNested(call: NestedRenderCall): ImageBitmap {
        val budget = sharedBudget ?: CreationBudget(maxCreatedElements = call.maxCreatedElements)
        val bitmap =
            ImageBitmap(
                width = call.width,
                height = call.height,
                config = ImageBitmapConfig.Argb8888,
            )
        val canvas = Canvas(image = bitmap)
        canvas.drawRect(
            left = 0f,
            top = 0f,
            right = call.width.toFloat(),
            bottom = call.height.toFloat(),
            paint = Paint().apply { color = ComposeColor(color = TRANSPARENT_ARGB) },
        )
        val pictures = EmbeddedPictureCount(budget = budget, onIssue = call.onIssue)
        val builtIn = warningImageDecoder(onIssue = call.onIssue, decoder = call.imageDecoder)
        val decoder =
            builtIn?.let {
                displaySvgAwareDecoder(
                    engine = this,
                    platform = it,
                    resolver = call.assetResolver,
                    fontLookup = call.fontLookup,
                    pictures = pictures,
                )
            }
        val loaded =
            sharedLoadAssets(
                doc = call.document,
                resolver = call.assetResolver,
                decoder = decoder ?: requireNotNull(value = call.imageDecoder) { CUSTOM_DECODER_MESSAGE },
                onIssue = call.onIssue,
            )
        val tree =
            preparation.projectDocument(
                document = loaded,
                projector = treeProjector,
                budget = budget,
                onIssue = call.onIssue,
                store = null,
            )
        drawNested(
            call = call,
            canvas = canvas,
            tree = tree,
        )
        return bitmap
    }

    private suspend fun drawNested(
        call: NestedRenderCall,
        canvas: Canvas,
        tree: List<Renderable>,
    ) {
        val measurer = headlessMeasurer(textHolder = textHolder)
        if (measurer == null && tree.containsText()) {
            call.onIssue(
                SvgIssue(
                    severity = Severity.Warning,
                    message = NO_TEXT_MEASURER_MESSAGE,
                    source = null,
                ),
            )
        }
        val fontLookup = call.fontLookup
        if (fontLookup != null && measurer != null) {
            reportUnresolvedFonts(tree = tree, resolver = fontLookup, onIssue = call.onIssue)
        }
        currentCoroutineContext().ensureActive()
        val fit = nestedFit(document = call.document, width = call.width, height = call.height)
        CanvasDrawScope().draw(
            density = ComposeDensity(density = UNIT_DENSITY),
            layoutDirection = LayoutDirection.Ltr,
            canvas = canvas,
            size = ComposeSize(width = call.width.toFloat(), height = call.height.toFloat()),
        ) {
            treeRenderer.draw(
                scope = this,
                tree = pipeline.toCanvas(tree = tree, fit = fit),
                textMeasurer = measurer,
                fontResolver = call.fontLookup,
                slotPainter = null,
                initialAmbientScale = 1f,
                effects = shaderEffectsOf(),
                onIssue = call.onIssue,
                canvasToDocument = inverseFit(fit = fit),
                timeSeconds = ZERO_TIME,
            )
        }
    }
}

/** A nested SVG raster request. */
internal class NestedRenderCall {
    internal lateinit var document: SvgDocument
    internal var width: Int = 0
    internal var height: Int = 0
    internal var maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS
    internal lateinit var assetResolver: AssetResolver
    internal var fontLookup: FontLookup? = null
    internal var imageDecoder: ImageDecoder? = null
    internal lateinit var onIssue: (SvgIssue) -> Unit
}

private fun headlessMeasurer(textHolder: TextMeasureCache?): TextMeasurer? {
    val holder: TextMeasureCache = textHolder ?: return platformTextMeasurer()
    require(value = holder is RenderTextMeasureCache) { TEXT_MEASURE_CACHE_MESSAGE }
    return holder.measurer
}

private fun List<Renderable>.containsText(): Boolean {
    var hasText = false
    forEachDrawnNode { node ->
        when (node) {
            is TextLike -> {
                hasText = true
            }

            is Container,
            is ImageLike,
            is PathLike,
            is SlotMarker,
            -> {
                Unit
            }
        }
    }
    return hasText
}

private fun nestedFit(document: SvgDocument, width: Int, height: Int): Affine {
    val viewBox = document.root.viewBox ?: return Affine.identity()
    return viewBoxFit(
        viewBox = viewBox,
        canvas = CoreSize(width = width.toFloat(), height = height.toFloat()),
        par = document.root.preserveAspectRatio,
    )
}
