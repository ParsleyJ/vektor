package com.parsleyj.vektor.shared.render.inbound.facade

import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.shared.render.domain.NestedParse as DomainNestedParse
import com.parsleyj.vektor.shared.render.domain.NestedSvgParser as DomainNestedSvgParser
import com.parsleyj.vektor.shared.render.domain.NestedSvgRasterizer as DomainNestedSvgRasterizer
import com.parsleyj.vektor.shared.render.domain.ResolveNestedSvg as DomainResolveNestedSvg

/**
 * Decodes an SVG payload referenced by `<image>`: the bytes are sniffed for
 * SVG markup, parsed through the call's parser, and rasterized through the
 * call's rasterizer at 2.5× their intrinsic size. The reported [DecodedImage]
 * dimensions are the intrinsic user units while the backing raster is the
 * oversampled render.
 *
 * Stateless: the ports arrive as arguments of [resolve], so one instance
 * serves every caller.
 */
public class ResolveNestedSvg {
    private val delegate: DomainResolveNestedSvg = DomainResolveNestedSvg()

    /**
     * Decode [bytes] as a nested SVG image inside [depth] others: the markup parses through [parser]
     * and rasterizes through [rasterizer]. [beforeParse] is called once for markup
     * that is not refused already; what it throws propagates unchanged.
     */
    public suspend fun resolve(
        bytes: ByteArray,
        depth: Int,
        parser: NestedSvgParser,
        rasterizer: NestedSvgRasterizer,
        beforeParse: () -> Unit = {},
    ): DecodedImage? =
        delegate(
            bytes = bytes,
            depth = depth,
            parser = domainParser(parser = parser),
            rasterizer = domainRasterizer(rasterizer = rasterizer),
            beforeParse = beforeParse,
        )
}

private fun domainParser(parser: NestedSvgParser): DomainNestedSvgParser =
    DomainNestedSvgParser { text ->
        when (val parsed = parser.parse(text = text)) {
            is NestedParse.Parsed -> {
                DomainNestedParse.Parsed(doc = parsed.doc)
            }

            NestedParse.Unparseable -> {
                DomainNestedParse.Unparseable
            }
        }
    }

private fun domainRasterizer(rasterizer: NestedSvgRasterizer): DomainNestedSvgRasterizer =
    DomainNestedSvgRasterizer { doc, width, height, depth ->
        rasterizer.rasterize(doc = doc, width = width, height = height, depth = depth)
    }
