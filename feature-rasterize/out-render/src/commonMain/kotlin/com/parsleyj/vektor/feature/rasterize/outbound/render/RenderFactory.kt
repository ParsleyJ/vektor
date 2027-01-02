package com.parsleyj.vektor.feature.rasterize.outbound.render

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.shared.render.inbound.facade.EmbeddedPictureCount
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgParser
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgRasterizer
import com.parsleyj.vektor.shared.render.inbound.facade.ResolveNestedSvg

/** Builds a [SvgAwareImageDecoder] over [engine]. */
public fun svgAwareDecoder(
    engine: RasterEngine,
    platform: ImageDecoder,
    resolver: AssetResolver,
    fontLookup: FontLookup?,
    pictures: EmbeddedPictureCount,
    depth: Int = 0,
): SvgAwareImageDecoder =
    SvgAwareImageDecoder(
        engine = engine,
        platform = platform,
        resolver = resolver,
        resolveNestedSvg = ResolveNestedSvg(),
        rasterizerFactory = nestedSvgRasterizerFactory,
        pictures = pictures,
        fontLookup = fontLookup,
        depth = depth,
    )

/** The factory of nested-SVG rasterizer ports. */
public val nestedSvgRasterizerFactory: NestedSvgRasterizerFactory =
    NestedSvgRasterizerFactory(function = ::nestedSvgRasterizer)

/** A [NestedSvgParser] over [engine]'s parser. */
public fun nestedSvgParser(engine: RasterEngine): NestedSvgParser = engine.nestedParser

/** Builds a [NestedSvgRasterizer] over [engine]. */
public fun nestedSvgRasterizer(
    engine: RasterEngine,
    platform: ImageDecoder,
    resolver: AssetResolver,
    fontLookup: FontLookup?,
    pictures: EmbeddedPictureCount,
): NestedSvgRasterizer =
    VektorNestedSvgRasterizer(
        engine = engine,
        resolver = resolver,
        fontLookup = fontLookup,
        pictures = pictures,
    ) { depth ->
        svgAwareDecoder(
            engine = engine,
            platform = platform,
            resolver = resolver,
            fontLookup = fontLookup,
            pictures = pictures,
            depth = depth,
        )
    }
