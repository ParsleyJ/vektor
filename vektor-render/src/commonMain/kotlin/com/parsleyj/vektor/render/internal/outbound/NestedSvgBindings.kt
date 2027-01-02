package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.ArgbColor
import com.parsleyj.vektor.Density
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.Insets
import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.infra.draw.assembly.BitmapKey
import com.parsleyj.vektor.scene.shaderEffectsOf
import com.parsleyj.vektor.shared.render.inbound.facade.EmbeddedPictureCount
import com.parsleyj.vektor.shared.render.inbound.facade.LoadFailures
import com.parsleyj.vektor.shared.render.inbound.facade.NestedParse
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgParser
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgRasterizer

private const val ASSET_HREF_LABEL: String = " href '"
private const val UNRESOLVED_ASSET_SUFFIX: String = "; leaving unresolved"
private const val DISABLED_PRIMITIVE_SUFFIX: String = "; primitive disabled"

/**
 * [NestedSvgParser] over [parser], a [com.parsleyj.vektor.parse.VektorParser]
 * parse with its default options.
 *
 * **Gotcha:** every exception [parser] throws is reported as
 * [NestedParse.Unparseable], a [kotlinx.coroutines.CancellationException]
 * included; the parser documents no narrower failure. `VektorParser` does
 * not suspend, so a cancelled caller gets its parse and observes the
 * cancellation at its next suspension point.
 */
internal class VektorNestedSvgParser(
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
 * [NestedSvgRasterizer] over a [VektorRasterizer]: assets inside the nested
 * document resolve through [resolver], text through [fontResolver], and
 * images through the decoder [nestedDecoder] builds for their depth. [pictures] holds the limit for what the document creates and gets its
 * issues.
 * The raster rides in a [BitmapKey].
 */
internal class VektorNestedSvgRasterizer(
    rasterizer: VektorRasterizer,
    private val resolver: AssetResolver,
    private val fontResolver: FontResolver?,
    private val pictures: EmbeddedPictureCount,
    private val nestedDecoder: (Int) -> ImageDecoder,
) : NestedSvgRasterizer {
    private val rasterizer: VektorRasterizer = rasterizer.forPictures(budget = pictures.budget)

    override suspend fun rasterize(
        doc: SvgDocument,
        width: Int,
        height: Int,
        depth: Int,
    ): ImageRef.Key {
        val failures = LoadFailures()
        val reportedFailures = mutableSetOf<String>()
        return BitmapKey(
            bitmap =
                rasterizer
                    .rasterizeWithFonts(
                        document = doc,
                        size = PixelSize(width = width, height = height),
                        density = Density(density = 1f),
                        background = ArgbColor.TRANSPARENT,
                        padding = Insets.ZERO,
                        viewId = null,
                        assetResolver = failures.watch(resolver = resolver),
                        fontResolverToken = fontResolver,
                        composeFontResolver = fontResolver,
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
                        timeSeconds = 0f,
                    ).bitmap.composeBitmap,
        )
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
