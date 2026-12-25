package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.render.internal.domain.EmbeddedPictureCount
import com.parsleyj.vektor.render.internal.domain.NestedParse
import com.parsleyj.vektor.render.internal.domain.NestedSvgParser
import com.parsleyj.vektor.render.internal.domain.NestedSvgRasterizer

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
 * images through the decoder [nestedDecoder] builds for the grown recursion
 * guard. [pictures] counts what the document creates and gets its issues.
 * The raster rides in a [BitmapKey].
 */
internal class VektorNestedSvgRasterizer(
    rasterizer: VektorRasterizer,
    private val resolver: AssetResolver,
    private val fontResolver: FontResolver?,
    private val pictures: EmbeddedPictureCount,
    private val nestedDecoder: (Set<Int>) -> ImageDecoder,
) : NestedSvgRasterizer {
    private val rasterizer: VektorRasterizer = rasterizer.forPictures(pictures)

    override suspend fun rasterize(
        doc: SvgDocument,
        width: Int,
        height: Int,
        seen: Set<Int>,
    ): ImageRef.Key {
        val failures = LoadFailures()
        return BitmapKey(
            rasterizer
                .rasterize(
                    doc,
                    IntSize(width, height),
                    assetResolver = failures.watch(resolver),
                    fontResolver = fontResolver,
                    maxCreatedElements = pictures.limit,
                    onIssue = { issue ->
                        if (failures.takeUnreported()) {
                            pictures.reportLoadFailure(issue)
                        } else {
                            pictures.report(issue)
                        }
                    },
                    imageDecoder = failures.watch(nestedDecoder(seen)),
                ).bitmap,
        )
    }
}
