package com.parsleyj.vektor.render

import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * Default bindings for `:vektor-render`: the Compose-canvas
 * [TreeRenderer]. Path translation is per-`draw` — each [TreeRenderer.draw]
 * pass allocates its own [PathTranslator] cache — so nothing path-related
 * is container-owned or shared across concurrent renders (issue #39).
 * Tests substitute the renderer by loading an override module into
 * [RenderKoin.koin] and restoring this module afterwards.
 */
internal val renderModule: Module =
    module {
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
    val koin: Koin = koinApplication { modules(renderModule) }.koin
}
