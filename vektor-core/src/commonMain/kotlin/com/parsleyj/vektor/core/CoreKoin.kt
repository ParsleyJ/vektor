package com.parsleyj.vektor.core

import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * Default bindings for the four projection-pipeline stages —
 * identity stubs everywhere except projection. Tests substitute a
 * stage by loading an override module into [CoreKoin.koin] and
 * restoring this module afterwards (see ADR 0001).
 */
internal val corePipelineModule: Module =
    module {
        single<ExpandUses> { InliningExpandUses() }
        single<CascadeStyle> { InheritingCascadeStyle() }
        single<ProjectGeometry> { BasicShapesProjectGeometry() }
        single<ToCanvas> { RootFitToCanvas() }
    }

/**
 * Isolated Koin container for `:vektor-core`, per Koin's documented
 * SDK pattern: the library never calls `startKoin`, so a consuming
 * app's own Koin setup cannot collide with VeKTor's bindings.
 *
 * Each VeKTor module holds its own container; nothing is resolved
 * across Gradle-module boundaries (ADR 0001).
 */
internal object CoreKoin {
    val koin: Koin = koinApplication { modules(corePipelineModule) }.koin
}
