package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.get
import com.parsleyj.vektor.core.projection.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.ExpandUses
import com.parsleyj.vektor.core.projection.InliningExpandUses
import com.parsleyj.vektor.core.projection.ProjectGeometry
import com.parsleyj.vektor.core.projection.ProjectionCache
import com.parsleyj.vektor.core.projection.RootFitToCanvas
import com.parsleyj.vektor.core.projection.ToCanvas
import com.parsleyj.vektor.core.style.CascadeStyle
import com.parsleyj.vektor.core.style.InheritingCascadeStyle
import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * Default bindings for the three [SvgDocument] projection stages run by
 * [renderTree], in order: [ExpandUses] → [CascadeStyle] →
 * [ProjectGeometry]. Each is uniformly `(input, IssueSink) -> output`
 * (the default bindings are the real walkers, not identity stubs).
 *
 * [ToCanvas] is deliberately NOT bound here — it is not a projection
 * stage; see [coreToCanvasModule]. Tests substitute a stage by loading
 * an override module into [CoreKoin.koin] and restoring this module
 * afterwards.
 */
internal val corePipelineModule: Module =
    module {
        single<ExpandUses> { InliningExpandUses() }
        single<CascadeStyle> { InheritingCascadeStyle() }
        // The per-subtree projection memo (issue #75): a process-lifetime
        // single so its cache survives across renderTree() calls on
        // different SvgDocument instances that share subtrees. Tests
        // substitute a counting/disabled cache by overriding this binding.
        single { ProjectionCache() }
        single<ProjectGeometry> { BasicShapesProjectGeometry(get()) }
    }

/**
 * [ToCanvas] is bound here, apart from the [corePipelineModule]
 * projection stages, so that grouping stays honest.
 *
 * ToCanvas is NOT a projection stage: it maps an already-projected
 * viewBox-space [Renderable] tree into canvas space via a fit affine.
 * It differs from the three projection stages on every axis —
 * a different input type (`List<Renderable>`, not [SvgDocument]),
 * a different call site (the [List.toCanvas] extension, not
 * [renderTree]), and a different memo lifetime (recomputed per
 * canvas-size change, while the projection tree is memoized per
 * document). It is kept in its own Koin module of the same container
 * so [List.toCanvas]'s `get<ToCanvas>()` still resolves while the
 * binding remains substitutable per environment.
 */
internal val coreToCanvasModule: Module =
    module {
        single<ToCanvas> { RootFitToCanvas() }
    }

/**
 * Isolated Koin container for `:vektor-core`, per Koin's documented
 * SDK pattern: the library never calls `startKoin`, so a consuming
 * app's own Koin setup cannot collide with VeKTor's bindings.
 *
 * Each VeKTor module holds its own container; nothing is resolved
 * across Gradle-module boundaries.
 */
internal object CoreKoin {
    val koin: Koin = koinApplication { modules(corePipelineModule, coreToCanvasModule) }.koin
}
