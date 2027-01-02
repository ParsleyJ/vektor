package com.parsleyj.vektor.feature.display.outbound.render

import androidx.compose.ui.graphics.ImageBitmap
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.infra.draw.assembly.BitmapKey
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.shared.render.inbound.facade.EmbeddedPictureCount
import com.parsleyj.vektor.shared.render.inbound.facade.LoadFailures
import com.parsleyj.vektor.shared.render.inbound.facade.NestedParse
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgParser
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgRasterizer
import com.parsleyj.vektor.shared.render.inbound.facade.ResolveNestedSvg
import kotlin.concurrent.Volatile

/**
 * [NestedSvgParser] over [parser]. Parse failures become [NestedParse.Unparseable].
 */
internal class DisplayNestedSvgParser(
    private val parser: suspend (String) -> SvgDocument,
) : NestedSvgParser {
    override suspend fun parse(text: String): NestedParse =
        try {
            NestedParse.Parsed(doc = parser(text))
        } catch (_: IllegalArgumentException) {
            NestedParse.Unparseable
        }
}

/**
 * [NestedSvgRasterizer] over a [DisplayEngine]: assets inside the nested document resolve through
 * [resolver], text through [fontLookup], and images through the decoder [nestedDecoder] builds for
 * their depth. [pictures] holds the limit for what the document creates and gets its issues.
 */
internal class DisplayNestedSvgRasterizer(
    engine: DisplayEngine,
    private val resolver: AssetResolver,
    private val fontLookup: FontLookup?,
    private val pictures: EmbeddedPictureCount,
    private val nestedDecoder: (Int) -> ImageDecoder,
) : NestedSvgRasterizer {
    private val engine: DisplayEngine = engine.forPictures(budget = pictures.budget)

    override suspend fun rasterize(
        doc: SvgDocument,
        width: Int,
        height: Int,
        depth: Int,
    ): ImageRef.Key {
        val failures = LoadFailures()
        val reportedFailures = mutableSetOf<String>()
        val call =
            NestedRenderCall().also {
                it.document = doc
                it.width = width
                it.height = height
                it.maxCreatedElements = DEFAULT_MAX_CREATED_ELEMENTS
                it.assetResolver = failures.watch(resolver = resolver)
                it.fontLookup = fontLookup
                it.onIssue = { issue ->
                    val problem = assetProblem(issue = issue)
                    val firstFailure = failures.takeUnreported()
                    if (firstFailure && problem != null) {
                        reportedFailures += problem
                    }
                    if (firstFailure || problem in reportedFailures) {
                        pictures.reportLoadFailure(issue = issue)
                    } else {
                        pictures.report(issue = issue)
                    }
                }
                it.imageDecoder = failures.watch(decoder = nestedDecoder(depth))
            }
        val rendered = engine.rasterizeNested(call = call)
        return BitmapKey(bitmap = rendered)
    }
}

private const val UNRESOLVED_ASSET_SUFFIX: String = "; leaving unresolved"
private const val DISABLED_PRIMITIVE_SUFFIX: String = "; primitive disabled"
private const val ASSET_HREF_LABEL: String = " href '"

/** Match repeated load warnings independent of whether the reference was an image or an feImage. */
private fun assetProblem(issue: com.parsleyj.vektor.document.SvgIssue): String? {
    val message = issue.message
    if (!message.endsWith(suffix = UNRESOLVED_ASSET_SUFFIX) && !message.endsWith(suffix = DISABLED_PRIMITIVE_SUFFIX)) {
        return null
    }
    return message.substringAfter(delimiter = ASSET_HREF_LABEL).substringBeforeLast(delimiter = ';')
}

/**
 * An [ImageDecoder] that decodes SVG documents referenced by `<image>` on top of a [platform]
 * raster codec, through the shared [ResolveNestedSvg] use case.
 */
internal class DisplaySvgAwareImageDecoder(
    private val engine: DisplayEngine,
    private val platform: ImageDecoder,
    private val resolver: AssetResolver,
    private val resolveNestedSvg: ResolveNestedSvg,
    private val rasterizerFactory: DisplayNestedSvgRasterizerFactory,
    private val pictures: EmbeddedPictureCount,
    private val fontLookup: FontLookup? = null,
    private val depth: Int = 0,
) : ImageDecoder {
    @Volatile
    internal var decodedSvg: Boolean = false
        private set

    private var nestedRasterizer: NestedSvgRasterizer? = null

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        platform.decode(bytes = bytes)?.let { return it }
        return resolveNestedSvg.resolve(
            bytes = bytes,
            depth = depth,
            parser = engine.nestedParser,
            rasterizer = rasterizerPort(),
        ) {
            decodedSvg = true
            pictures.count(bytes = bytes)
        }
    }

    private fun rasterizerPort(): NestedSvgRasterizer {
        val built =
            nestedRasterizer
                ?: rasterizerFactory.create(
                    engine = engine,
                    platform = platform,
                    resolver = resolver,
                    fontLookup = fontLookup,
                    pictures = pictures,
                )
        nestedRasterizer = built
        return built
    }
}

/** Builds the [NestedSvgRasterizer] port of one [DisplaySvgAwareImageDecoder]. */
internal fun interface DisplayNestedSvgRasterizerFactory {
    public fun create(
        engine: DisplayEngine,
        platform: ImageDecoder,
        resolver: AssetResolver,
        fontLookup: FontLookup?,
        pictures: EmbeddedPictureCount,
    ): NestedSvgRasterizer
}

/** Builds a [DisplaySvgAwareImageDecoder] over [engine]. */
internal fun displaySvgAwareDecoder(
    engine: DisplayEngine,
    platform: ImageDecoder,
    resolver: AssetResolver,
    fontLookup: FontLookup?,
    pictures: EmbeddedPictureCount,
    depth: Int = 0,
): DisplaySvgAwareImageDecoder =
    DisplaySvgAwareImageDecoder(
        engine = engine,
        platform = platform,
        resolver = resolver,
        resolveNestedSvg = ResolveNestedSvg(),
        rasterizerFactory = displayNestedSvgRasterizerFactory,
        pictures = pictures,
        fontLookup = fontLookup,
        depth = depth,
    )

/** The factory of nested-SVG rasterizer ports. */
internal val displayNestedSvgRasterizerFactory: DisplayNestedSvgRasterizerFactory =
    DisplayNestedSvgRasterizerFactory(function = ::displayNestedSvgRasterizer)

/** Builds a [NestedSvgRasterizer] over [engine]. */
internal fun displayNestedSvgRasterizer(
    engine: DisplayEngine,
    platform: ImageDecoder,
    resolver: AssetResolver,
    fontLookup: FontLookup?,
    pictures: EmbeddedPictureCount,
): NestedSvgRasterizer =
    DisplayNestedSvgRasterizer(
        engine = engine,
        resolver = resolver,
        fontLookup = fontLookup,
        pictures = pictures,
    ) { depth ->
        displaySvgAwareDecoder(
            engine = engine,
            platform = platform,
            resolver = resolver,
            fontLookup = fontLookup,
            pictures = pictures,
            depth = depth,
        )
    }
