package com.parsleyj.vektor.render.internal.di

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.render.internal.domain.EmbeddedPictureCount
import com.parsleyj.vektor.render.internal.domain.NestedSvgParser
import com.parsleyj.vektor.render.internal.domain.NestedSvgRasterizer
import com.parsleyj.vektor.render.internal.domain.ProjectDocument
import com.parsleyj.vektor.render.internal.domain.ResolveNestedSvg
import com.parsleyj.vektor.render.internal.domain.ReuseProjection
import com.parsleyj.vektor.render.internal.inbound.NestedSvgRasterizerFactory
import com.parsleyj.vektor.render.internal.inbound.SvgAwareImageDecoder
import com.parsleyj.vektor.render.internal.outbound.PlatformDroppedEffectReporter
import com.parsleyj.vektor.render.internal.outbound.VektorNestedSvgParser
import com.parsleyj.vektor.render.internal.outbound.VektorNestedSvgRasterizer

internal fun projectDocument(): ProjectDocument = ProjectDocument(droppedEffects = PlatformDroppedEffectReporter)

internal fun reuseProjection(): ReuseProjection = ReuseProjection(droppedEffects = PlatformDroppedEffectReporter)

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
