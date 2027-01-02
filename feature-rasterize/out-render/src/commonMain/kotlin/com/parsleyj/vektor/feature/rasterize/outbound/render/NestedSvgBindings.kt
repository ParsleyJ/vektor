package com.parsleyj.vektor.feature.rasterize.outbound.render

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.infra.draw.assembly.BitmapKey
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.scene.shaderEffectsOf
import com.parsleyj.vektor.shared.render.inbound.facade.EmbeddedPictureCount
import com.parsleyj.vektor.shared.render.inbound.facade.LoadFailures
import com.parsleyj.vektor.shared.render.inbound.facade.NestedParse
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgParser
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgRasterizer

private const val ASSET_HREF_LABEL: String = " href '"
private const val UNRESOLVED_ASSET_SUFFIX: String = "; leaving unresolved"
private const val DISABLED_PRIMITIVE_SUFFIX: String = "; primitive disabled"
private const val TRANSPARENT_ARGB: Int = 0
private const val NO_PADDING: Float = 0f
private const val UNIT_DENSITY: Float = 1f
private const val ZERO_TIME: Float = 0f

/**
 * [NestedSvgParser] over [parser], a parse with the default options.
 *
 * **Gotcha:** every exception [parser] throws is reported as
 * [NestedParse.Unparseable], a [kotlinx.coroutines.CancellationException]
 * included; the parser documents no narrower failure. Parsing does not
 * suspend, so a cancelled caller gets its parse and observes the cancellation
 * at its next suspension point.
 */
public class VektorNestedSvgParser(
    private val parser: suspend (String) -> SvgDocument,
) : NestedSvgParser {
    override suspend fun parse(text: String): NestedParse =
        try {
            NestedParse.Parsed(doc = parser(text))
        } catch (_: Exception) {
            NestedParse.Unparseable
        }
}

/**
 * [NestedSvgRasterizer] over a [RasterEngine]: assets inside the nested
 * document resolve through [resolver], text through [fontLookup], and
 * images through the decoder [nestedDecoder] builds for their depth. [pictures] holds the limit for what the document creates and gets its
 * issues.
 * The raster rides in a [BitmapKey].
 */
public class VektorNestedSvgRasterizer(
    engine: RasterEngine,
    private val resolver: AssetResolver,
    private val fontLookup: FontLookup?,
    private val pictures: EmbeddedPictureCount,
    private val nestedDecoder: (Int) -> ImageDecoder,
) : NestedSvgRasterizer {
    private val engine: RasterEngine = engine.forPictures(budget = pictures.budget)

    override suspend fun rasterize(
        doc: SvgDocument,
        width: Int,
        height: Int,
        depth: Int,
    ): ImageRef.Key {
        val failures = LoadFailures()
        val reportedFailures = mutableSetOf<String>()
        val rendered =
            engine.rasterize(
                document = doc,
                width = width,
                height = height,
                density = UNIT_DENSITY,
                background = TRANSPARENT_ARGB,
                paddingLeft = NO_PADDING,
                paddingTop = NO_PADDING,
                paddingRight = NO_PADDING,
                paddingBottom = NO_PADDING,
                viewId = null,
                assetResolver = failures.watch(resolver = resolver),
                fontLookup = fontLookup,
                fontResolverToken = fontLookup,
                maxCreatedElements = DEFAULT_MAX_CREATED_ELEMENTS,
                onIssue = { issue ->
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
                },
                imageDecoder = failures.watch(decoder = nestedDecoder(depth)),
                effects = shaderEffectsOf(),
                timeSeconds = ZERO_TIME,
            )
        return BitmapKey(bitmap = rendered.asImageBitmap())
    }
}

/** Match repeated load warnings independent of whether the reference was an image or an feImage. */
private fun assetProblem(issue: SvgIssue): String? {
    val message = issue.message
    if (!message.endsWith(suffix = UNRESOLVED_ASSET_SUFFIX) && !message.endsWith(suffix = DISABLED_PRIMITIVE_SUFFIX)) {
        return null
    }
    return message.substringAfter(delimiter = ASSET_HREF_LABEL).substringBeforeLast(delimiter = ';')
}
