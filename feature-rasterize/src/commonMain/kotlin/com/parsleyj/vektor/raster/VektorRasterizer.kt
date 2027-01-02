package com.parsleyj.vektor.raster

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.feature.rasterize.outbound.render.RasterEngine
import com.parsleyj.vektor.feature.rasterize.outbound.render.RasterImageImpl
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.infra.draw.assembly.TreeRenderer
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.scene.shaderEffectsOf
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentPreparation
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentProjectionCache
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgParser
import com.parsleyj.vektor.shared.render.inbound.facade.NoProjectionCache
import com.parsleyj.vektor.shared.render.inbound.facade.TreeProjector

private const val DEFAULT_QUALITY: Int = 100
private const val TEXT_MEASURE_CACHE_MESSAGE: String =
    "textMeasureCache must come from the render module's textMeasureCache() factory"

/**
 * The `:feature-rasterize` entry points: headless rasterization ([rasterize],
 * [rasterizeTo], [rasterizeToPng]) and draw preparation ([prepareSvg],
 * [prepareSvgUnloaded]).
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
    internal val pipeline: VektorPipeline,
    internal val treeRenderer: TreeRenderer,
    private val projectionCache: DocumentProjectionCache,
    private val sharedBudget: CreationBudget? = null,
    private val projectionHolder: ProjectionCache? = null,
    private val textHolder: TextMeasureCache? = null,
) {
    internal val engine: RasterEngine =
        RasterEngine(
            pipeline = pipeline,
            treeRenderer = treeRenderer,
            projectionCache = projectionCache,
            sharedBudget = sharedBudget,
            projectionHolder = projectionHolder,
            textHolder = textHolder,
        )

    internal val preparation: DocumentPreparation
        get() = engine.preparation

    internal val treeProjector: TreeProjector
        get() = engine.treeProjector

    internal val nestedParser: NestedSvgParser
        get() = engine.nestedParser

    /**
     * Creates a rasterizer owning its caches unless holders are supplied.
     * Holders must come from [projectionCache] and [textMeasureCache].
     */
    public constructor(
        projectionCache: ProjectionCache = projectionCache(),
        textMeasureCache: TextMeasureCache = textMeasureCache(),
    ) : this(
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
     * `:feature-rasterize` is the headless-JVM tier boundary. The `suspend` signature
     * allows future pipeline stages to be offloaded to background dispatchers
     * without breaking callers.
     *
     * @param document the parsed SVG model produced by [com.parsleyj.vektor.parse.VektorParser.parse].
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
     *   document (named viewport). When the id resolves to an [com.parsleyj.vektor.document.model.SvgView],
     *   its `viewBox` and `preserveAspectRatio` replace the root's for the
     *   content-fit computation, panning/zooming the canvas to that named viewport.
     *   A missing id or a non-view element with that id is silently ignored (the
     *   root's attributes are used instead).
     * @param assetResolver maps `<image>` hrefs to encoded bytes before
     *   rendering (via loadAssets + DefaultImageDecoder). The default
     *   handles `data:` URIs only; [com.parsleyj.vektor.document.chain] a custom resolver in front or
     *   behind for files/network. When it or the image decoder throws, that
     *   image is left out and a warning says why; the drawing is then not
     *   cached, so the next call tries again. `null` means that there is no such
     *   image: that answer is cached.
     * @param fontResolver supplies blocking fonts by family name, also to text
     *   inside nested-SVG `<image>`s (when nested-SVG images were rasterized, a
     *   different resolver instance misses the projection cache). Without one,
     *   named families are skipped and the first generic keyword (or the default
     *   face) is used.
     * @param maxCreatedElements how many elements the references of [document] and of the SVG pictures inside
     *   it may create together; see [DEFAULT_MAX_CREATED_ELEMENTS]. A custom decoder passed as [imageDecoder]
     *   counts its pictures itself.
     * @param onIssue receiver for runtime [SvgIssue]s (unresolved
     *   references, undecodable or reduced images, …). Defaults to dropping them. Still fires
     *   live as each issue is emitted; the same issues are also collected into the
     *   returned [RasterizeResult.issues]. A cached drawing reports its issues again.
     * @param imageDecoder null, [com.parsleyj.vektor.infra.draw.assembly.DefaultImageDecoder] or `withMaxPixels` keeps SVG pictures and warnings; any other decoder replaces them.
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
    ): RasterizeResult {
        val collector = IssueCollector(forward = onIssue)
        val backing =
            engine.rasterize(
                document = document,
                width = size.width,
                height = size.height,
                density = density.density,
                background = background.argb,
                paddingLeft = padding.left,
                paddingTop = padding.top,
                paddingRight = padding.right,
                paddingBottom = padding.bottom,
                viewId = viewId,
                assetResolver = assetResolver,
                fontLookup = fontResolver?.let(::rasterFontLookup),
                fontResolverToken = fontResolver,
                maxCreatedElements = maxCreatedElements,
                onIssue = collector::report,
                imageDecoder = imageDecoder,
                effects = effects,
                timeSeconds = timeSeconds,
            )
        return RasterizeResult(bitmap = RasterImageAdapter(backing = backing), issues = collector.issues)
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
        quality: Int = DEFAULT_QUALITY,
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
        val prepared =
            engine.prepare(
                document = document,
                resolver = resolver,
                onIssue = onIssue,
                fontLookup = fontResolver?.asFontLookup(),
                maxCreatedElements = maxCreatedElements,
                imageDecoder = imageDecoder,
            )
        return preparedSvg(
            viewBox = prepared.viewBox,
            tree = prepared.tree,
            resolved = prepared.resolved,
            dependsOnFontResolver = prepared.dependsOnFontResolver,
        )
    }

    /**
     * The decoder that [prepareSvg] loads pictures with: raster images through
     * [DefaultImageDecoder], and SVG pictures drawn off-screen, for a caller that runs
     * `loadAssets` itself. With a custom [imageDecoder], returns it unchanged and ignores the other
     * parameters. The built-in path throws when an SVG picture cannot be drawn, and `loadAssets` says why.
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
        engine.imageDecoder(
            resolver = resolver,
            budget = CreationBudget(maxCreatedElements = maxCreatedElements),
            onIssue = onIssue,
            fontLookup = fontResolver?.asFontLookup(),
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
            pipeline = pipeline,
            treeRenderer = treeRenderer,
            projectionCache = NoProjectionCache,
            sharedBudget = budget,
            projectionHolder = projectionHolder,
            textHolder = textHolder,
        )

    /** The default rasterizer retains no cache between calls. */
    public companion object Default : VektorRasterizer(
        pipeline = ProjectAssembly.pipeline(),
        treeRenderer = ComposeCanvasRenderer(),
        projectionCache = NoProjectionCache,
    )
}

