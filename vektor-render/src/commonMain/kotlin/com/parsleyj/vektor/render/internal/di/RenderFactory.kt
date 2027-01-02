package com.parsleyj.vektor.render.internal.di

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.ImageDecoder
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

internal fun projectDocument(): ProjectDocument = ProjectDocument(PlatformDroppedEffectReporter)

internal fun reuseProjection(): ReuseProjection = ReuseProjection(PlatformDroppedEffectReporter)

internal fun svgAwareDecoder(
    rasterizer: VektorRasterizer,
    platform: ImageDecoder,
    resolver: AssetResolver,
    fontResolver: FontResolver?,
    pictures: EmbeddedPictureCount,
    depth: Int = 0,
): SvgAwareImageDecoder =
    SvgAwareImageDecoder(
        rasterizer,
        platform,
        resolver,
        ResolveNestedSvg(),
        nestedSvgRasterizerFactory,
        pictures,
        fontResolver = fontResolver,
        depth = depth,
    )

internal val nestedSvgRasterizerFactory: NestedSvgRasterizerFactory = NestedSvgRasterizerFactory(::nestedSvgRasterizer)

internal fun nestedSvgParser(rasterizer: VektorRasterizer): NestedSvgParser =
    VektorNestedSvgParser { text -> rasterizer.parser.parse(text).doc }

internal fun nestedSvgRasterizer(
    rasterizer: VektorRasterizer,
    platform: ImageDecoder,
    resolver: AssetResolver,
    fontResolver: FontResolver?,
    pictures: EmbeddedPictureCount,
): NestedSvgRasterizer =
    VektorNestedSvgRasterizer(rasterizer, resolver, fontResolver, pictures) { depth ->
        svgAwareDecoder(rasterizer, platform, resolver, fontResolver, pictures, depth)
    }
