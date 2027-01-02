package com.parsleyj.vektor.render.internal.di

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.render.internal.inbound.NestedSvgRasterizerFactory
import com.parsleyj.vektor.render.internal.inbound.SvgAwareImageDecoder
import com.parsleyj.vektor.render.internal.outbound.VektorNestedSvgParser
import com.parsleyj.vektor.render.internal.outbound.VektorNestedSvgRasterizer
import com.parsleyj.vektor.shared.render.inbound.facade.EmbeddedPictureCount
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgParser
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgRasterizer
import com.parsleyj.vektor.shared.render.inbound.facade.ResolveNestedSvg

internal fun svgAwareDecoder(
    rasterizer: VektorRasterizer,
    platform: ImageDecoder,
    resolver: AssetResolver,
    fontResolver: FontResolver?,
    pictures: EmbeddedPictureCount,
    depth: Int = 0,
): SvgAwareImageDecoder =
    SvgAwareImageDecoder(
        rasterizer = rasterizer,
        platform = platform,
        resolver = resolver,
        resolveNestedSvg = ResolveNestedSvg(),
        rasterizerFactory = nestedSvgRasterizerFactory,
        pictures = pictures,
        fontResolver = fontResolver,
        depth = depth,
    )

internal val nestedSvgRasterizerFactory: NestedSvgRasterizerFactory =
    NestedSvgRasterizerFactory(function = ::nestedSvgRasterizer)

internal fun nestedSvgParser(rasterizer: VektorRasterizer): NestedSvgParser =
    VektorNestedSvgParser { text -> rasterizer.parser.parse(xml = text).doc }

internal fun nestedSvgRasterizer(
    rasterizer: VektorRasterizer,
    platform: ImageDecoder,
    resolver: AssetResolver,
    fontResolver: FontResolver?,
    pictures: EmbeddedPictureCount,
): NestedSvgRasterizer =
    VektorNestedSvgRasterizer(
        rasterizer = rasterizer,
        resolver = resolver,
        fontResolver = fontResolver,
        pictures = pictures,
    ) { depth ->
        svgAwareDecoder(
            rasterizer = rasterizer,
            platform = platform,
            resolver = resolver,
            fontResolver = fontResolver,
            pictures = pictures,
            depth = depth,
        )
    }
