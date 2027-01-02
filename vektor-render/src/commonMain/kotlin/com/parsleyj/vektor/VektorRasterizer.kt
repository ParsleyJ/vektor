package com.parsleyj.vektor

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly
import com.parsleyj.vektor.shared.render.assembly.loadAssets
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.document.chain
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.infra.draw.assembly.DefaultImageDecoder
import com.parsleyj.vektor.infra.draw.assembly.RenderTextMeasureCache
import com.parsleyj.vektor.infra.draw.assembly.TreeRenderer
import com.parsleyj.vektor.infra.draw.assembly.platformTextMeasurer
import com.parsleyj.vektor.infra.draw.assembly.warningImageDecoder
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.render.PreparedSvg
import com.parsleyj.vektor.render.imageDecoder
import com.parsleyj.vektor.render.internal.di.nestedSvgParser
import com.parsleyj.vektor.render.internal.di.svgAwareDecoder
import com.parsleyj.vektor.render.internal.outbound.MAX_QUALITY
import com.parsleyj.vektor.render.internal.outbound.PlatformDroppedEffectReporter
import com.parsleyj.vektor.render.internal.outbound.RasterImageImpl
import com.parsleyj.vektor.render.internal.outbound.asComposeFontResolver
import com.parsleyj.vektor.render.internal.outbound.asFontLookup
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
import com.parsleyj.vektor.render.prepareSvgUnloaded
import com.parsleyj.vektor.render.projectionCache
import com.parsleyj.vektor.render.reportUnresolvedFonts
import com.parsleyj.vektor.render.textMeasureCache
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.ProjectionToken
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.scene.internal.domain.forEachDrawnNode
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.shaderEffectsOf
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.unit.Density as ComposeDensity
import com.parsleyj.vektor.document.geometry.Size as CoreSize

/**
 * The `:vektor-render` entry points: headless rasterization ([rasterize],
 * [rasterizeTo], [rasterizeToPng], [rasterizeSvg], [rasterizeSvgTo]) and draw
 * preparation ([prepareSvg], [prepareSvgUnloaded]).
 *
 * Use the default instance through the companion,
 * `VektorRasterizer.rasterize(doc, size)`. A constructed rasterizer owns its
 * caches unless the caller supplies holders. The shared `Default` retains no
 * projections or text layouts between calls.
 *
 * A holder bounds the combined document and subtree caches; documents remain
 * referenced until evicted. Only `rasterize` fills the document tier. The trees
 * of SVG pictures inside a document are not kept there, and neither is one with
 * parts left out for `maxCreatedElements`. Concurrent calls are safe provided the
 * documents and the caller-supplied resolvers are. All instances together draw one text at a time, because
 * Compose's text layout is not thread-safe; everything else runs in
 * parallel. On Skiko targets, Compose text that the application lays out
 * on another thread at the same time is outside that protection and can
 * still hang or end the process.
 * The `suspend` entry points run on the caller's coroutine context
 * (asset resolution included); this class installs no dispatcher, so
 * dispatch heavy work yourself.
 */
public open class VektorRasterizer internal constructor(
    internal val parser: VektorParser,
    internal val pipeline: VektorPipeline,
    internal val treeRenderer: TreeRenderer,
    private val projectionCache: DocumentProjectionCache,
    private val sharedBudget: CreationBudget? = null,
    private val projectionHolder: ProjectionCache? = null,
    private val textHolder: TextMeasureCache? = null,
) {
    internal val preparation: DocumentPreparation =
        RenderAssembly.documentPreparation(droppedEffects = PlatformDroppedEffectReporter)

    // Built once per rasterizer, so a cache hit allocates no projector.
    internal val treeProjector: TreeProjector =
        RenderAssembly.treeProjector(pipeline = pipeline, holder = projectionHolder)

    // Built once per rasterizer: the nested-SVG parser port every decoder shares.
    internal val nestedParser: NestedSvgParser = nestedSvgParser(rasterizer = this)

    /**
     * Creates a rasterizer owning its caches unless holders are supplied.
     * Holders must come from [com.parsleyj.vektor.render.projectionCache] and
     * [com.parsleyj.vektor.render.textMeasureCache].
     */
    public constructor(
        projectionCache: ProjectionCache = projectionCache(),
        textMeasureCache: TextMeasureCache = textMeasureCache(),
    ) : this(
        parser = VektorParser.Default,
        pipeline = ProjectAssembly.pipeline(),
        treeRenderer = ComposeCanvasRenderer(),
        projectionCache = documentsOf(projectionCache = projectionCache),
        projectionHolder = projectionCache,
        textHolder = checkedTextMeasureCache(textMeasureCache = textMeasureCache),
    )

    /**
     * Off-screen rasterization entry point.
     *
     * Callable from a plain `main()` without spinning up the Compose runtime —
     * `:vektor-render` is the headless-JVM tier boundary. The `suspend` signature
     * allows future pipeline stages to be offloaded to background dispatchers
     * without breaking callers.
     *
     * @param document the parsed SVG model produced by [VektorParser.parse].
     * @param size the output bitmap dimensions in physical pixels.
     * @param density scales the output bitmap: the physical pixel dimensions become
     *   `round(size × density.density)`.
     * @param background the color the output is filled with before
     *   drawing (defaults to fully transparent).
     * @param padding inset applied around the rendered content, in pixels
     *   (defaults to no padding). Subtracted from each edge of the bitmap to
     *   yield the content fit rect. When padding exceeds the canvas dimensions an
     *   [SvgIssue] warning is emitted and no content is drawn.
     * @param viewId when non-null, the `id` attribute of a `<view>` element in the
     *   document (named viewport). When the id resolves to an [SvgView],
     *   its `viewBox` and `preserveAspectRatio` replace the root's for the
     *   content-fit computation, panning/zooming the canvas to that named viewport.
     *   A missing id or a non-view element with that id is silently ignored (the
     *   root's attributes are used instead). [SvgView] is inert in the default
     *   render tree; this parameter activates it.
     * @param assetResolver maps `<image>` hrefs to encoded bytes before
     *   rendering (via [loadAssets] + [DefaultImageDecoder]). The default
     *   handles `data:` URIs only; [chain] a custom resolver in front or
     *   behind for files/network. When it or the image decoder throws, that
     *   image is left out and a warning says why; the drawing is then not
     *   cached, so the next call tries again. `null` means that there is no such
     *   image: that answer is cached.
     * @param fontResolver supplies blocking fonts by family name, also to text
     *   inside nested-SVG `<image>`s (when nested-SVG images were rasterized, a
     *   different resolver instance misses the projection cache). Without one,
     *   named families are skipped and the first generic keyword (or the default
     *   face) is used. This is the Compose-free counterpart of [FontResolver].
     * @param maxCreatedElements how many elements the references of [document] and of the SVG pictures inside
     *   it may create together; see [DEFAULT_MAX_CREATED_ELEMENTS]. A custom decoder passed as [imageDecoder]
     *   counts its pictures itself.
     * @param onIssue receiver for runtime [SvgIssue]s (unresolved
     *   references, undecodable or reduced images, …). Defaults to dropping them. Still fires
     *   live as each issue is emitted; the same issues are also collected into the
     *   returned [RasterizeResult.issues]. A cached drawing reports its issues again. For an observable channel see
     *   [com.parsleyj.vektor.compose.rememberSvgIssues].
     * @param imageDecoder null, [DefaultImageDecoder] or `withMaxPixels` keeps SVG pictures and warnings; any other decoder replaces them.
     *   Pass a stable decoder: one that is not equal misses the projection cache, and equal decoders must decode alike.
     * @param effects named app-provided shader programs. The default has none; missing or invalid effects report an issue.
     * @param timeSeconds shader time in seconds; defaults to zero without reading a clock.
     * @return a [RasterizeResult] carrying the `size.width × size.height` pixel
     *   image and the issues emitted during the render.
     */
    public suspend fun rasterize(
        document: SvgDocument,
        size: PixelSize,
        density: Density = Density(density = 1f),
        background: ArgbColor = ArgbColor.TRANSPARENT,
        padding: Insets = Insets.ZERO,
        viewId: String? = null,
        assetResolver: AssetResolver = DataUriAssetResolver(),
        fontResolver: RasterFontResolver? = null,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
        onIssue: (SvgIssue) -> Unit = {},
        imageDecoder: ImageDecoder? = null,
        effects: ShaderEffects = shaderEffectsOf(),
        timeSeconds: Float = 0f,
    ): RasterizeResult =
        rasterizeWithFonts(
            document = document,
            size = size,
            density = density,
            background = background,
            padding = padding,
            viewId = viewId,
            assetResolver = assetResolver,
            fontResolverToken = fontResolver,
            composeFontResolver = fontResolver?.asComposeFontResolver(),
            maxCreatedElements = maxCreatedElements,
            onIssue = onIssue,
            imageDecoder = imageDecoder,
            effects = effects,
            timeSeconds = timeSeconds,
        )

    /**
     * Rasterize with a Compose-side [FontResolver] and a separate cache token.
     *
     * The public [rasterize] adapts its [RasterFontResolver] to [composeFontResolver]
     * and passes the original resolver as [fontResolverToken]. Nested SVG pictures
     * inside [prepareSvg] keep using the Compose resolver directly.
     */
    @Suppress("LongParameterList")
    internal suspend fun rasterizeWithFonts(
        document: SvgDocument,
        size: PixelSize,
        density: Density,
        background: ArgbColor,
        padding: Insets,
        viewId: String?,
        assetResolver: AssetResolver,
        fontResolverToken: Any?,
        composeFontResolver: FontResolver?,
        maxCreatedElements: Int,
        onIssue: (SvgIssue) -> Unit,
        imageDecoder: ImageDecoder?,
        effects: ShaderEffects,
        timeSeconds: Float,
    ): RasterizeResult {
        val budget = sharedBudget ?: CreationBudget(maxCreatedElements = maxCreatedElements)
        val collector = IssueCollector(forward = onIssue)
        val geo = computeOutputGeometry(size = size, density = density, padding = padding)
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
            paint = Paint().apply { color = ComposeColor(color = background.argb) },
        )
        if (geo.fitWidth <= 0f || geo.fitHeight <= 0f) {
            collector.report(
                issue =
                    SvgIssue(
                        severity = Severity.Warning,
                        message = "padding exceeds canvas dimensions; no content drawn",
                        source = null,
                    ),
            )
            return RasterizeResult(bitmap = RasterImageImpl(bitmap = bitmap), issues = collector.issues)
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
                                rasterizer = this,
                                platform = it,
                                resolver = assetResolver,
                                fontResolver = composeFontResolver,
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
                                            ?: requireNotNull(value = imageDecoder) { "custom decoder is required" },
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
                        message =
                            "no headless TextMeasurer on this platform; text elements are skipped " +
                                "(the Vektor composable renders them via rememberTextMeasurer)",
                        source = null,
                    ),
            )
        }
        if (composeFontResolver != null && measurer != null) {
            reportUnresolvedFonts(tree = tree, fontResolver = composeFontResolver, onIssue = collector::report)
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
            density = ComposeDensity(density = density.density),
            layoutDirection = LayoutDirection.Ltr,
            canvas = canvas,
            size = Size(width = geo.pixelWidth.toFloat(), height = geo.pixelHeight.toFloat()),
        ) {
            treeRenderer.draw(
                scope = this,
                tree = pipeline.toCanvas(tree = tree, fit = fit),
                textMeasurer = measurer,
                fontResolver = composeFontResolver?.asFontLookup(),
                slotPainter = null,
                initialAmbientScale = 1f,
                effects = effects,
                onIssue = collector::report,
                canvasToDocument = inverseFit(fit = fit),
                timeSeconds = timeSeconds,
            )
        }
        return RasterizeResult(bitmap = RasterImageImpl(bitmap = bitmap), issues = collector.issues)
    }

    /**
     * Rasterize [document] (see [rasterize] for parameter semantics) and
     * encode the resulting bitmap to [format] bytes.
     *
     * Convenience for callers (CI, snapshot tests, file-emitting tools) that
     * want bytes instead of an `ImageBitmap`, for any format. Equivalent to
     * `rasterize(...).encode(format, quality)` and pays one render-pipeline
     * pass plus one encode per call. [quality] (0..100, default 100) applies
     * to the lossy formats (WEBP, JPEG) and is ignored for PNG.
     *
     * @param fontResolver supplies blocking fonts by name, also to text inside nested-SVG `<image>`s (when nested-SVG images were rasterized, a different resolver instance misses the projection cache). Without one, named families are skipped and the first generic keyword (or the default face) is used.
     * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings; any other decoder replaces them.
     *
     * @param timeSeconds shader time in seconds; defaults to zero without reading a clock.
     * @throws IllegalArgumentException if [quality] is outside `0..100`.
     */
    public suspend fun rasterizeTo(
        document: SvgDocument,
        size: PixelSize,
        format: ImageFormat,
        quality: Int = MAX_QUALITY,
        density: Density = Density(density = 1f),
        background: ArgbColor = ArgbColor.TRANSPARENT,
        padding: Insets = Insets.ZERO,
        assetResolver: AssetResolver = DataUriAssetResolver(),
        fontResolver: RasterFontResolver? = null,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
        imageDecoder: ImageDecoder? = null,
        effects: ShaderEffects = shaderEffectsOf(),
        timeSeconds: Float = 0f,
        onIssue: (SvgIssue) -> Unit = {},
    ): ByteArray =
        rasterize(
            document = document,
            size = size,
            density = density,
            background = background,
            padding = padding,
            assetResolver = assetResolver,
            fontResolver = fontResolver,
            maxCreatedElements = maxCreatedElements,
            onIssue = onIssue,
            imageDecoder = imageDecoder,
            effects = effects,
            timeSeconds = timeSeconds,
        ).bitmap.encode(format = format, quality = quality).toByteArray()

    /**
     * Rasterize [document] (see [rasterize] for parameter semantics) and
     * encode the resulting bitmap as a PNG byte stream.
     *
     * Uses a platform-specific PNG encoder (Skiko targets and Android each
     * have their own implementation).
     *
     * Convenience for callers (CI, snapshot tests, file-emitting tools)
     * that want bytes instead of an `ImageBitmap`. Equivalent to
     * `rasterize(...).encode(ImageFormat.PNG)` and pays one render-pipeline
     * pass plus one PNG encode per call.
     *
     * @param fontResolver supplies blocking fonts by name, also to text inside nested-SVG `<image>`s (when nested-SVG images were rasterized, a different resolver instance misses the projection cache). Without one, named families are skipped and the first generic keyword (or the default face) is used.
     * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings; any other decoder replaces them.
     * @param timeSeconds shader time in seconds; defaults to zero without reading a clock.
     */
    public suspend fun rasterizeToPng(
        document: SvgDocument,
        size: PixelSize,
        density: Density = Density(density = 1f),
        background: ArgbColor = ArgbColor.TRANSPARENT,
        padding: Insets = Insets.ZERO,
        assetResolver: AssetResolver = DataUriAssetResolver(),
        fontResolver: RasterFontResolver? = null,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
        imageDecoder: ImageDecoder? = null,
        effects: ShaderEffects = shaderEffectsOf(),
        timeSeconds: Float = 0f,
        onIssue: (SvgIssue) -> Unit = {},
    ): ByteArray =
        rasterize(
            document = document,
            size = size,
            density = density,
            background = background,
            padding = padding,
            assetResolver = assetResolver,
            fontResolver = fontResolver,
            maxCreatedElements = maxCreatedElements,
            onIssue = onIssue,
            imageDecoder = imageDecoder,
            effects = effects,
            timeSeconds = timeSeconds,
        ).bitmap.encode(format = ImageFormat.PNG).toByteArray()

    /**
     * Fold parse and rasterize into a single call — the shortest path from raw SVG markup
     * to a rendered [RasterizeResult] without managing a [com.parsleyj.vektor.document.model.SvgDocument]
     * lifetime.
     *
     * Parses [xml] and immediately rasterizes the resulting document. All rasterization
     * parameters ([size], [density], [background], [padding], [assetResolver]) have the
     * same semantics as [rasterize]. Parse diagnostics are prepended to render diagnostics
     * in [RasterizeResult.issues] (causal order); [onIssue] co-fires for every issue from
     * both phases as each is produced.
     *
     * **Gotcha:** [RasterizeResult.issues] contains issues from *both* parse and render
     * phases. When [strict] is `false` (the default), a partially invalid document renders
     * best-effort and the parse issues describe what was dropped; callers that need to
     * distinguish phases must inspect [com.parsleyj.vektor.document.SvgIssue.severity] or
     * parse separately.
     *
     * The media conditions in [xml] are checked against a screen in light mode. For dark mode, print or a size
     * of your own, call [VektorParser.parse] with `css = CssPolicy.Inline(media = …)` and pass its document to
     * [rasterize].
     *
     * @param xml the SVG source markup to parse and render.
     * @param size the output bitmap dimensions in logical pixels (scaled by [density]).
     * @param density scales the output bitmap; see [rasterize].
     * @param background the color the output bitmap is filled with before drawing;
     *   see [rasterize].
     * @param padding inset applied around the rendered content in pixels; see [rasterize].
     * @param assetResolver maps `<image>` hrefs to encoded bytes; see [rasterize].
     * @param fontResolver supplies blocking fonts by name; see [rasterize].
     * @param strict if `true`, throws [IllegalArgumentException] on the first parse error
     *   (not caught here — propagates to the caller).
     * @param unknown policy for elements outside the supported SVG subset
     *   (default [UnknownPolicy.Drop]).
     * @param maxCreatedElements how many elements references may create; see [rasterize].
     * @param onIssue receiver for parse and render [com.parsleyj.vektor.document.SvgIssue]s
     *   as they are emitted. Defaults to dropping them.
     * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings; any other decoder replaces them.
     * @param timeSeconds shader time in seconds; defaults to zero without reading a clock.
     * @return a [RasterizeResult] whose [RasterizeResult.issues] lists parse issues
     *   followed by render issues in causal order.
     * @see rasterize
     */
    public suspend fun rasterizeSvg(
        xml: String,
        size: PixelSize,
        density: Density = Density(density = 1f),
        background: ArgbColor = ArgbColor.TRANSPARENT,
        padding: Insets = Insets.ZERO,
        assetResolver: AssetResolver = DataUriAssetResolver(),
        fontResolver: RasterFontResolver? = null,
        strict: Boolean = false,
        unknown: UnknownPolicy = UnknownPolicy.Drop,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
        imageDecoder: ImageDecoder? = null,
        effects: ShaderEffects = shaderEffectsOf(),
        timeSeconds: Float = 0f,
        onIssue: (SvgIssue) -> Unit = {},
    ): RasterizeResult {
        val parsed = parser.parse(xml = xml, strict = strict, unknown = unknown)
        // Replay parse issues into onIssue in causal order, before any render
        // issue fires. Do NOT pass these through rasterize's IssueCollector —
        // that would double-report them.
        parsed.issues.forEach(action = onIssue)
        val rendered =
            rasterize(
                document = parsed.doc,
                size = size,
                density = density,
                background = background,
                padding = padding,
                assetResolver = assetResolver,
                fontResolver = fontResolver,
                maxCreatedElements = maxCreatedElements,
                onIssue = onIssue,
                imageDecoder = imageDecoder,
                effects = effects,
                timeSeconds = timeSeconds,
            )
        // Parse issues prepend render issues (causal order).
        return RasterizeResult(bitmap = rendered.bitmap, issues = parsed.issues + rendered.issues)
    }

    /**
     * Parse, rasterize, and encode [xml] to [format] bytes in one call — the shortest
     * path from raw SVG markup to an encoded image file without managing intermediate
     * objects.
     *
     * Equivalent to `rasterizeSvg(...).bitmap.encode(format, quality).toByteArray()`. All parse and
     * rasterization parameters have the same semantics as [rasterizeSvg].
     * For dark mode, print or a size of your own in media conditions, parse first and use [rasterizeTo].
     *
     * **Gotcha:** diagnostics emitted during parse and render are accessible only through
     * [onIssue]; the `ByteArray` return carries no issue list. If you need the issues as
     * a value, call [rasterizeSvg] instead and read [RasterizeResult.issues].
     *
     * @param xml the SVG source markup to parse and render.
     * @param size the output bitmap dimensions in logical pixels (scaled by [density]).
     * @param format the output image container ([ImageFormat.PNG], [ImageFormat.WEBP],
     *   [ImageFormat.JPEG]).
     * @param quality lossy-format quality in `0..100` (default 100); ignored for PNG.
     * @param density scales the output bitmap; see [rasterize].
     * @param background the color the output bitmap is filled with before drawing;
     *   see [rasterize].
     * @param padding inset applied around the rendered content in pixels; see [rasterize].
     * @param assetResolver maps `<image>` hrefs to encoded bytes; see [rasterize].
     * @param fontResolver supplies blocking fonts by name; see [rasterize].
     * @param strict if `true`, throws [IllegalArgumentException] on the first parse error.
     * @param unknown policy for elements outside the supported SVG subset
     *   (default [UnknownPolicy.Drop]).
     * @param maxCreatedElements how many elements references may create; see [rasterize].
     * @param onIssue receiver for parse and render [com.parsleyj.vektor.document.SvgIssue]s.
     *   Defaults to dropping them.
     * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings; any other decoder replaces them.
     * @return the encoded image as a byte array.
     * @throws IllegalArgumentException if [quality] is outside `0..100`.
     * @see rasterizeSvg
     * @see rasterizeTo
     * @param timeSeconds shader time in seconds; defaults to zero without reading a clock.
     */
    public suspend fun rasterizeSvgTo(
        xml: String,
        size: PixelSize,
        format: ImageFormat,
        quality: Int = MAX_QUALITY,
        density: Density = Density(density = 1f),
        background: ArgbColor = ArgbColor.TRANSPARENT,
        padding: Insets = Insets.ZERO,
        assetResolver: AssetResolver = DataUriAssetResolver(),
        fontResolver: RasterFontResolver? = null,
        strict: Boolean = false,
        unknown: UnknownPolicy = UnknownPolicy.Drop,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
        imageDecoder: ImageDecoder? = null,
        effects: ShaderEffects = shaderEffectsOf(),
        timeSeconds: Float = 0f,
        onIssue: (SvgIssue) -> Unit = {},
    ): ByteArray =
        rasterizeSvg(
            xml = xml,
            size = size,
            density = density,
            background = background,
            padding = padding,
            assetResolver = assetResolver,
            fontResolver = fontResolver,
            strict = strict,
            unknown = unknown,
            maxCreatedElements = maxCreatedElements,
            onIssue = onIssue,
            imageDecoder = imageDecoder,
            effects = effects,
            timeSeconds = timeSeconds,
        ).bitmap.encode(format = format, quality = quality).toByteArray()

    /**
     * Prepare [document] for drawing: resolve `<image>` assets through [resolver]
     * (using [imageDecoder] or the built-in decoder) and project to a viewBox-space
     * renderable tree.
     *
     * Lenient: asset problems report through [onIssue] and never throw. `suspend`
     * because asset resolution is asynchronous.
     *
     * [fontResolver] reaches only the SVG-in-image decoder: text
     * inside a nested-SVG `<image>` is rasterized at load time with it, and
     * [PreparedSvg.dependsOnFontResolver] reports whether that happened. Text in
     * [document] itself resolves fonts at draw time ([PreparedSvg.draw]). Font
     * misses inside a nested SVG are not reported (of the inner rasterize's issues
     * only the errors and the warning for an image whose loading threw are passed on).
     *
     * [maxCreatedElements] limits what references create, as in [rasterize].
     * [imageDecoder]: `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings; any other decoder replaces them.
     *
     * Also the seam where the platform's silent filter degradation is surfaced:
     * [reportDroppedEffectPrimitives] names any filter primitive the
     * backend will drop, once per projection instead of once per frame.
     *
     * @see PreparedSvg.draw
     * @see prepareSvgUnloaded
     */
    public suspend fun prepareSvg(
        document: SvgDocument,
        resolver: AssetResolver,
        onIssue: (SvgIssue) -> Unit = {},
        fontResolver: FontResolver? = null,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
        imageDecoder: ImageDecoder? = null,
    ): PreparedSvg {
        val budget = CreationBudget(maxCreatedElements = maxCreatedElements)
        val pictures = EmbeddedPictureCount(budget = budget, onIssue = onIssue)
        val builtIn = warningImageDecoder(onIssue = onIssue, decoder = imageDecoder)
        val decoder =
            builtIn?.let {
                svgAwareDecoder(
                    rasterizer = this,
                    platform = it,
                    resolver = resolver,
                    fontResolver = fontResolver,
                    pictures = pictures,
                )
            }
        val loaded =
            loadAssets(
                doc = document,
                resolver = resolver,
                decoder =
                    decoder ?: requireNotNull(value = imageDecoder) { "custom decoder is required" },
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
        return PreparedSvg(
            rasterizer = this,
            viewBox = loaded.root.viewBox,
            tree = tree,
            resolved = loaded,
            dependsOnFontResolver =
                decoder?.decodedSvg == true,
        )
    }

    /**
     * The decoder that [prepareSvg] loads pictures with: raster images through
     * [DefaultImageDecoder], and SVG pictures drawn off-screen, for a caller that runs
     * [loadAssets] itself. With a custom [imageDecoder], returns it unchanged and ignores the other
     * parameters. The built-in path throws when an SVG picture cannot be drawn, and [loadAssets] says why.
     *
     * @param resolver supplies the images inside an SVG picture.
     * @param onIssue receives the errors of the SVG pictures, and a warning for each image inside one
     *   whose loading threw.
     * @param fontResolver supplies blocking fonts by name to the text inside an SVG picture.
     * @param maxCreatedElements limits what the references inside the SVG pictures create, as in
     *   [rasterize]. One decoder counts all pictures that it ever decodes, so make one for each load: one that
     *   is kept leaves out every repeated picture once the limit is reached.
     * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings; any other decoder replaces them.
     */
    public fun imageDecoder(
        resolver: AssetResolver,
        onIssue: (SvgIssue) -> Unit = {},
        fontResolver: FontResolver? = null,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
        imageDecoder: ImageDecoder? = null,
    ): ImageDecoder =
        imageDecoder(
            resolver = resolver,
            budget = CreationBudget(maxCreatedElements = maxCreatedElements),
            onIssue = onIssue,
            fontResolver = fontResolver,
            imageDecoder = imageDecoder,
        )

    /**
     * Synchronous projection of [document] as it is, without an asset load:
     * unresolved `<image>` nodes reserve their bounds and paint nothing. The Compose
     * surfaces draw a new document with it at once, before its asset load completes.
     *
     * [maxCreatedElements] limits what references create, as in [rasterize].
     *
     * @see prepareSvg
     */
    public fun prepareSvgUnloaded(
        document: SvgDocument,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
        onIssue: (SvgIssue) -> Unit = {},
    ): PreparedSvg =
        prepareSvgUnloaded(
            document = document,
            budget = CreationBudget(maxCreatedElements = maxCreatedElements),
            onIssue = onIssue,
        )

    /** This rasterizer for the pictures inside a document: they use up its [budget], whatever limit a call names, and are not cached. */
    internal fun forPictures(budget: CreationBudget): VektorRasterizer =
        VektorRasterizer(
            parser = parser,
            pipeline = pipeline,
            treeRenderer = treeRenderer,
            projectionCache = NoProjectionCache,
            sharedBudget = budget,
            projectionHolder = projectionHolder,
            textHolder = textHolder,
        )

    private fun textMeasurer(): TextMeasurer? {
        val holder: TextMeasureCache = textHolder ?: return platformTextMeasurer()
        require(value = holder is RenderTextMeasureCache) {
            "textMeasureCache must come from the render module's textMeasureCache() factory"
        }
        return holder.measurer
    }

    /** The default rasterizer retains no cache between calls. */
    public companion object Default : VektorRasterizer(
        parser = VektorParser.Default,
        pipeline = ProjectAssembly.pipeline(),
        treeRenderer = ComposeCanvasRenderer(),
        projectionCache = NoProjectionCache,
    )
}

private fun documentsOf(projectionCache: ProjectionCache): DocumentProjectionCache =
    RenderAssembly.documentsOf(holder = projectionCache)

private fun checkedTextMeasureCache(textMeasureCache: TextMeasureCache): TextMeasureCache {
    require(value = textMeasureCache is RenderTextMeasureCache) {
        "textMeasureCache must come from the render module's textMeasureCache() factory"
    }
    return textMeasureCache
}

// Intentionally a separate, cheap pre-pass from the draw walk: it
// decides whether to emit the "no headless TextMeasurer" warning BEFORE
// drawing, in the very case (measurer == null) where drawTextNode returns
// at its guard and so the draw pass cannot itself report that it saw text.
private fun List<Renderable>.containsText(): Boolean {
    var hasText = false
    forEachDrawnNode { node ->
        when (node) {
            is TextLike -> {
                hasText = true
            }

            is Container,
            is PathLike,
            is ImageLike,
            // Slots never carry text to the headless path — rasterize
            // ignores them and draws nothing in their place.
            is SlotMarker,
            -> {
                Unit
            }
        }
    }
    return hasText
}

/**
 * Physical layout of the output bitmap and content fit rect for a single
 * [rasterize] call, after applying [density] scaling and [padding] insets.
 *
 * @property pixelWidth physical bitmap width in pixels.
 * @property pixelHeight physical bitmap height in pixels.
 * @property fitLeft left offset of the content fit rect (padding.left in px).
 * @property fitTop top offset of the content fit rect (padding.top in px).
 * @property fitWidth width of the content fit rect (bitmap width minus horizontal padding).
 * @property fitHeight height of the content fit rect (bitmap height minus vertical padding).
 */
private data class OutputGeometry(
    val pixelWidth: Int,
    val pixelHeight: Int,
    val fitLeft: Float,
    val fitTop: Float,
    val fitWidth: Float,
    val fitHeight: Float,
)

/**
 * Compute the [OutputGeometry] for a rasterize call given the logical [size],
 * [density] and [padding] (already in pixels).
 *
 * Bitmap dimensions scale with density: `round(size * density.density)`.
 * Padding is subtracted from each edge to give the content fit rect.
 */
private fun computeOutputGeometry(
    size: PixelSize,
    density: Density,
    padding: Insets,
): OutputGeometry {
    val d = density.density
    val pixelWidth = (size.width * d).roundToInt()
    val pixelHeight = (size.height * d).roundToInt()
    return OutputGeometry(
        pixelWidth = pixelWidth,
        pixelHeight = pixelHeight,
        fitLeft = padding.left,
        fitTop = padding.top,
        fitWidth = pixelWidth - padding.left - padding.right,
        fitHeight = pixelHeight - padding.top - padding.bottom,
    )
}

/**
 * Build the content-fit [Affine] for the given [document] and [geo].
 *
 * Counterpart: `composeContentFit` in `vektor-compose`'s `internal/inbound/ContentFit.kt`,
 * which deliberately IGNORES the document's `preserveAspectRatio` and fits by
 * the caller's `ContentScale`/`Alignment` instead. The two policies differ by
 * design — a fit-behaviour change usually needs a look at both.
 *
 * For documents with a viewBox: `translate(fitLeft, fitTop) * viewBoxFit(viewBox, Size(fitW, fitH), par)`.
 * For documents without a viewBox: `translate(fitLeft, fitTop) * scale(D, D)` so that density
 * is honoured on the no-viewBox path (where the enlarged canvas would otherwise not scale content).
 *
 * When [viewOverride] is non-null (render-by-view-id path), its [SvgView.viewBox] and
 * [SvgView.preserveAspectRatio] replace the root's for the fit computation. A null
 * [SvgView.viewBox] on the override falls back to the density scale, same as the no-viewBox
 * root path.
 *
 * At `density=1, padding=0` both paths collapse to the same result as the pre-density code:
 *  - viewBox path: `translate(0,0) * viewBoxFit(vb, Size(W,H), par)` == `viewBoxFit(...)`.
 *  - no-viewBox path: `translate(0,0) * scale(1,1)` == `identity`.
 */
private fun headlessContentFit(
    document: SvgDocument,
    geo: OutputGeometry,
    density: Density,
    viewOverride: SvgView? = null,
): Affine {
    val origin = Affine.translate(tx = geo.fitLeft, ty = geo.fitTop)
    val viewBox = viewOverride?.viewBox ?: document.root.viewBox
    val par = viewOverride?.preserveAspectRatio ?: document.root.preserveAspectRatio
    return if (viewBox != null) {
        origin *
            viewBoxFit(
                viewBox = viewBox,
                canvas = CoreSize(width = geo.fitWidth, height = geo.fitHeight),
                par = par,
            )
    } else {
        origin * Affine.scale(sx = density.density, sy = density.density)
    }
}

/**
 * Resolve the [SvgView] named by [viewId] within [document], or `null` when
 * [viewId] is `null`, the id is absent in the document, or the element with that
 * id is not an [SvgView].
 *
 * Uses an exhaustive `when` over the sealed [SvgNode] hierarchy so a new
 * subtype added to the sealed set breaks this branch at compile time rather
 * than falling through silently.
 *
 * A file-level `private fun` per house rules; no mutable closed-over state.
 */
private fun resolveViewById(
    document: SvgDocument,
    viewId: String?,
): SvgView? {
    viewId ?: return null
    return when (val target = document.getElementById(svgId = viewId)) {
        is SvgView -> target

        is SvgStylable,
        is SvgGradient,
        is SvgSolidColor,
        is SvgFilter,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        null,
        -> null
    }
}

/**
 * Accumulates [SvgIssue]s emitted during a [rasterize] call while simultaneously
 * forwarding each to the caller's [forward] callback (co-fire).
 *
 * Holds the mutable list as instance state — no closure over a mutable `var`.
 */
private class IssueCollector(
    private val forward: (SvgIssue) -> Unit,
) {
    private val collected = mutableListOf<SvgIssue>()
    val issues: List<SvgIssue> get() = collected.toList()

    fun report(issue: SvgIssue) {
        collected += issue
        forward(issue)
    }
}
