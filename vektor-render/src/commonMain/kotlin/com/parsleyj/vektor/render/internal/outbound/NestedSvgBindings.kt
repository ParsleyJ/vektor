package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.ArgbColor
import com.parsleyj.vektor.Density
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.Insets
import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.render.internal.domain.EmbeddedPictureCount
import com.parsleyj.vektor.render.internal.domain.NestedParse
import com.parsleyj.vektor.render.internal.domain.NestedSvgParser
import com.parsleyj.vektor.render.internal.domain.NestedSvgRasterizer
import com.parsleyj.vektor.render.shaderEffectsOf

private const val ASSET_HREF_LABEL: String = " href '"
private const val UNRESOLVED_ASSET_SUFFIX: String = "; leaving unresolved"
private const val DISABLED_PRIMITIVE_SUFFIX: String = "; primitive disabled"

/**
 * [NestedSvgParser] over [parser], a [com.parsleyj.vektor.VektorParser]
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
            NestedParse.Parsed(parser(text))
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
    private val rasterizer: VektorRasterizer = rasterizer.forPictures(pictures.budget)

    override suspend fun rasterize(
        doc: SvgDocument,
        width: Int,
        height: Int,
        depth: Int,
    ): ImageRef.Key {
        val failures = LoadFailures()
        val reportedFailures = mutableSetOf<String>()
        return BitmapKey(
            rasterizer
                .rasterizeWithFonts(
                    document = doc,
                    size = PixelSize(width, height),
                    density = Density(1f),
                    background = ArgbColor.TRANSPARENT,
                    padding = Insets.ZERO,
                    viewId = null,
                    assetResolver = failures.watch(resolver),
                    fontResolverToken = fontResolver,
                    composeFontResolver = fontResolver,
                    maxCreatedElements = DEFAULT_MAX_CREATED_ELEMENTS,
                    onIssue = { issue ->
                        val problem = assetProblem(issue)
                        val firstFailure = failures.takeUnreported()
                        if (firstFailure && problem != null) {
                            reportedFailures += problem
                        }
                        if (firstFailure || problem in reportedFailures) {
                            pictures.reportLoadFailure(issue)
                        } else {
                            pictures.report(issue)
                        }
                    },
                    imageDecoder = failures.watch(nestedDecoder(depth)),
                    effects = shaderEffectsOf(),
                    timeSeconds = 0f,
                ).bitmap.composeBitmap,
        )
    }
}

/** Match repeated load warnings independent of whether the reference was an image or an feImage. */
private fun assetProblem(issue: SvgIssue): String? {
    val message = issue.message
    if (!message.endsWith(UNRESOLVED_ASSET_SUFFIX) && !message.endsWith(DISABLED_PRIMITIVE_SUFFIX)) {
        return null
    }
    return message.substringAfter(ASSET_HREF_LABEL).substringBeforeLast(';')
}
