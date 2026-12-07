package com.parsleyj.vektor.render

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.VektorPipeline
import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * Default bindings for `:vektor-render`: every constructor dependency of
 * [com.parsleyj.vektor.VektorRasterizer] — the default parser and pipeline,
 * the Compose-canvas [TreeRenderer] and the [DocumentProjectionCache].
 * Path translation is per-`draw` — each [TreeRenderer.draw]
 * pass allocates its own [PathTranslator] cache — so nothing path-related
 * is container-owned or shared across concurrent renders (issue #39).
 * Tests substitute collaborators by constructing the rasterizer with mocks
 * (ADR-0030), not by overriding this module.
 */
internal val renderModule: Module =
    module {
        single<VektorParser> { VektorParser.Default }
        single<VektorPipeline> { VektorPipeline.Default }
        single<TreeRenderer> { ComposeCanvasRenderer() }
        single { DocumentProjectionCache() }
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
    internal val koin: Koin = koinApplication { modules(renderModule) }.koin
}
