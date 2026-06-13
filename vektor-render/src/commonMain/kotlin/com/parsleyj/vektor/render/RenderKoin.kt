package com.parsleyj.vektor.render

import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * Default bindings for `:vektor-render`: the Compose-canvas
 * [TreeRenderer] and the container-owned [PathTranslator] cache it
 * draws through. Tests substitute the renderer by loading an
 * override module into [RenderKoin.koin] and restoring this module
 * afterwards (see ADR 0001).
 */
internal val renderModule: Module =
    module {
        single { PathTranslator() }
        single<TreeRenderer> { ComposeCanvasRenderer(get()) }
    }

/**
 * Isolated Koin container for `:vektor-render`, per Koin's documented
 * SDK pattern: the library never calls `startKoin`, so a consuming
 * app's own Koin setup cannot collide with VeKTor's bindings.
 *
 * Each VeKTor module holds its own container; nothing is resolved
 * across Gradle-module boundaries (ADR 0001).
 */
internal object RenderKoin {
    val koin: Koin = koinApplication { modules(renderModule) }.koin
}
