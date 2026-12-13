package com.parsleyj.vektor.render

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.render.internal.domain.DocumentProjectionCache
import com.parsleyj.vektor.render.internal.domain.ResolveNestedSvg
import com.parsleyj.vektor.render.internal.inbound.SvgAwareImageDecoder
import com.parsleyj.vektor.render.internal.outbound.InMemoryDocumentProjectionCache
import com.parsleyj.vektor.render.internal.outbound.VektorNestedSvgParser
import com.parsleyj.vektor.render.internal.outbound.VektorNestedSvgRasterizer
import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * Default bindings for `:vektor-render`: every constructor dependency of
 * [com.parsleyj.vektor.VektorRasterizer] — the default parser and pipeline,
 * the Compose-canvas [TreeRenderer] and the process-lifetime
 * [DocumentProjectionCache], served by an [InMemoryDocumentProjectionCache].
 * Path translation is per-`draw` — each [TreeRenderer.draw]
 * pass allocates its own [PathTranslator] cache — so nothing path-related
 * is container-owned or shared across concurrent renders.
 * Tests substitute collaborators by constructing the rasterizer with mocks
 * (ADR-0030), not by overriding this module.
 */
internal val renderModule: Module =
    module {
        single<VektorParser> { VektorParser.Default }
        single<VektorPipeline> { VektorPipeline.Default }
        single<TreeRenderer> { ComposeCanvasRenderer() }
        single<DocumentProjectionCache> { InMemoryDocumentProjectionCache() }
    }

/** Koin parameter index of the per-call [VektorRasterizer] for [ResolveNestedSvg]. */
internal const val RESOLVE_NESTED_SVG_RASTERIZER_PARAMETER: Int = 0

/** Koin parameter index of the per-call platform [ImageDecoder] for [ResolveNestedSvg]. */
internal const val RESOLVE_NESTED_SVG_PLATFORM_PARAMETER: Int = 1

/** Koin parameter index of the per-call [AssetResolver] for [ResolveNestedSvg]. */
internal const val RESOLVE_NESTED_SVG_RESOLVER_PARAMETER: Int = 2

/** Koin parameter index of the per-call, nullable [FontResolver] for [ResolveNestedSvg]. */
internal const val RESOLVE_NESTED_SVG_FONT_RESOLVER_PARAMETER: Int = 3

/**
 * The [ResolveNestedSvg] use case behind [SvgAwareImageDecoder].
 *
 * A `factory`, because its outbound adapters wrap per-call values: look it
 * up with `parametersOf(rasterizer, platform, resolver, fontResolver)` (a
 * [VektorRasterizer], the platform [ImageDecoder], an [AssetResolver] and a
 * nullable [FontResolver], at [RESOLVE_NESTED_SVG_RASTERIZER_PARAMETER],
 * [RESOLVE_NESTED_SVG_PLATFORM_PARAMETER],
 * [RESOLVE_NESTED_SVG_RESOLVER_PARAMETER] and
 * [RESOLVE_NESTED_SVG_FONT_RESOLVER_PARAMETER]). Indexed, not by type, so
 * one object implementing both decoding and resolving cannot be picked up
 * in the wrong role. Images inside a nested document decode through a new
 * [SvgAwareImageDecoder] over the same values and the grown recursion guard.
 */
internal val renderNestedSvgModule: Module =
    module {
        factory { parameters ->
            val rasterizer = parameters.get<VektorRasterizer>(RESOLVE_NESTED_SVG_RASTERIZER_PARAMETER)
            val platform = parameters.get<ImageDecoder>(RESOLVE_NESTED_SVG_PLATFORM_PARAMETER)
            val resolver = parameters.get<AssetResolver>(RESOLVE_NESTED_SVG_RESOLVER_PARAMETER)
            val fontResolver = parameters.get<FontResolver?>(RESOLVE_NESTED_SVG_FONT_RESOLVER_PARAMETER)
            ResolveNestedSvg(
                VektorNestedSvgParser { text -> rasterizer.parser.parse(text).doc },
                VektorNestedSvgRasterizer(rasterizer, resolver, fontResolver) { seen ->
                    SvgAwareImageDecoder(rasterizer, platform, resolver, seen, fontResolver)
                },
            )
        }
    }

/**
 * Isolated Koin container for `:vektor-render`, per Koin's documented
 * SDK pattern: the library never calls `startKoin`, so a consuming
 * app's own Koin setup cannot collide with VeKTor's bindings.
 *
 * Each VeKTor module holds its own container; nothing is resolved
 * across Gradle-module boundaries.
 */
internal object RenderKoin {
    internal val koin: Koin = koinApplication { modules(renderModule, renderNestedSvgModule) }.koin
}
