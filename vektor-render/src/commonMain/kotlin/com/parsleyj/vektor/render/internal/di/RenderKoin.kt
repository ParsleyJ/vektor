package com.parsleyj.vektor.render.internal.di

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.render.TreeRenderer
import com.parsleyj.vektor.render.internal.domain.DocumentProjectionCache
import com.parsleyj.vektor.render.internal.domain.EmbeddedPictureCount
import com.parsleyj.vektor.render.internal.domain.NestedSvgParser
import com.parsleyj.vektor.render.internal.domain.NestedSvgRasterizer
import com.parsleyj.vektor.render.internal.domain.ProjectDocument
import com.parsleyj.vektor.render.internal.domain.ResolveNestedSvg
import com.parsleyj.vektor.render.internal.domain.ReuseProjection
import com.parsleyj.vektor.render.internal.inbound.NestedSvgRasterizerFactory
import com.parsleyj.vektor.render.internal.inbound.SvgAwareImageDecoder
import com.parsleyj.vektor.render.internal.outbound.ComposeCanvasRenderer
import com.parsleyj.vektor.render.internal.outbound.HeadlessTextMeasurement
import com.parsleyj.vektor.render.internal.outbound.InMemoryDocumentProjectionCache
import com.parsleyj.vektor.render.internal.outbound.PathTranslator
import com.parsleyj.vektor.render.internal.outbound.PlatformDroppedEffectReporter
import com.parsleyj.vektor.render.internal.outbound.VektorNestedSvgParser
import com.parsleyj.vektor.render.internal.outbound.VektorNestedSvgRasterizer
import com.parsleyj.vektor.render.internal.outbound.platformTextMeasurer
import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * Default bindings for `:vektor-render`: every constructor dependency of
 * [com.parsleyj.vektor.VektorRasterizer] — the default parser and pipeline,
 * the Compose-canvas [TreeRenderer] and the process-lifetime
 * [DocumentProjectionCache], served by an [InMemoryDocumentProjectionCache],
 * and the [HeadlessTextMeasurement] behind the default text measurer.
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
        single { HeadlessTextMeasurement(::platformTextMeasurer) }
    }

/**
 * The [ResolveNestedSvg] use case behind [SvgAwareImageDecoder]: a stateless
 * `single`, looked up once as [RenderKoin.resolveNestedSvg]. The parser and
 * rasterizer ports arrive per call; [nestedSvgParser] and
 * [nestedSvgRasterizer] build them.
 */
internal val renderNestedSvgModule: Module =
    module {
        single { ResolveNestedSvg() }
    }

/**
 * The preparation use cases behind [VektorRasterizer] (`rasterize`,
 * `prepareSvg`, `prepareSvgUnloaded`): [ReuseProjection] and
 * [ProjectDocument], stateless `single`s looked up once as
 * [RenderKoin.reuseProjection] and [RenderKoin.projectDocument], each
 * holding only the platform's dropped-effect reporter. The cache, the
 * projector and the store arrive per call, so a rasterizer built with other
 * collaborators keeps them.
 */
internal val renderPreparationModule: Module =
    module {
        single { ReuseProjection(PlatformDroppedEffectReporter) }
        single { ProjectDocument(PlatformDroppedEffectReporter) }
    }

/**
 * Isolated Koin container for `:vektor-render`, per Koin's documented
 * SDK pattern: the library never calls `startKoin`, so a consuming
 * app's own Koin setup cannot collide with VeKTor's bindings.
 *
 * Each VeKTor module holds its own container; nothing is resolved
 * across Gradle-module boundaries. The per-call use cases are looked up
 * here once, so no rasterize or decode resolves anything from [koin].
 */
internal object RenderKoin {
    internal val koin: Koin = koinApplication { modules(renderModule, renderNestedSvgModule, renderPreparationModule) }.koin

    internal val resolveNestedSvg: ResolveNestedSvg = koin.get()

    internal val reuseProjection: ReuseProjection = koin.get()

    internal val projectDocument: ProjectDocument = koin.get()

    internal val headlessTextMeasurement: HeadlessTextMeasurement = koin.get()
}

/**
 * An [SvgAwareImageDecoder] over [platform] whose nested documents parse
 * with [rasterizer]'s parser and rasterize through [nestedSvgRasterizer],
 * with [seen] as the recursion guard; [pictures] counts what they create and
 * passes on their issues. It runs the shared
 * [RenderKoin.resolveNestedSvg] and builds its rasterizer port through
 * [nestedSvgRasterizerFactory].
 */
internal fun svgAwareDecoder(
    rasterizer: VektorRasterizer,
    platform: ImageDecoder,
    resolver: AssetResolver,
    fontResolver: FontResolver?,
    pictures: EmbeddedPictureCount,
    seen: Set<Int> = emptySet(),
): SvgAwareImageDecoder =
    SvgAwareImageDecoder(
        rasterizer,
        platform,
        resolver,
        RenderKoin.resolveNestedSvg,
        nestedSvgRasterizerFactory,
        pictures,
        fontResolver = fontResolver,
        seen = seen,
    )

/** The one stateless [NestedSvgRasterizerFactory]: every decoder builds its port through [nestedSvgRasterizer]. */
internal val nestedSvgRasterizerFactory: NestedSvgRasterizerFactory = NestedSvgRasterizerFactory(::nestedSvgRasterizer)

/** The [NestedSvgParser] port over [rasterizer]'s parser. */
internal fun nestedSvgParser(rasterizer: VektorRasterizer): NestedSvgParser =
    VektorNestedSvgParser { text -> rasterizer.parser.parse(text).doc }

/**
 * The [NestedSvgRasterizer] port over [rasterizer]: assets of the nested
 * document resolve through [resolver], text through [fontResolver], and its
 * images decode through a new [svgAwareDecoder] over [platform] carrying the
 * grown recursion guard. [pictures] counts what all of them create.
 */
internal fun nestedSvgRasterizer(
    rasterizer: VektorRasterizer,
    platform: ImageDecoder,
    resolver: AssetResolver,
    fontResolver: FontResolver?,
    pictures: EmbeddedPictureCount,
): NestedSvgRasterizer =
    VektorNestedSvgRasterizer(rasterizer, resolver, fontResolver, pictures) { seen ->
        svgAwareDecoder(rasterizer, platform, resolver, fontResolver, pictures, seen)
    }
