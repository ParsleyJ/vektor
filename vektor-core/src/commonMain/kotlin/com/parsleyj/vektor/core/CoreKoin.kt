package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.model.SvgDocument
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
 * [VektorPipeline.renderTree], in order: [ExpandUses] → [CascadeStyle] →
 * [ProjectGeometry]. Each is uniformly `(input, IssueSink) -> output`
 * (the default bindings are the real walkers, not identity stubs).
 *
 * [ToCanvas] is deliberately NOT bound here — it is not a projection
 * stage; see [coreToCanvasModule]. `VektorPipeline.Default` takes every
 * stage from this container by constructor; tests build a
 * [VektorPipeline] with mocks instead (ADR-0030).
 */
internal val corePipelineModule: Module =
    module {
        single<ExpandUses> { InliningExpandUses() }
        single<CascadeStyle> { InheritingCascadeStyle() }
        // The per-subtree projection memo (issue #75): a process-lifetime
        // single so its cache survives across renderTree() calls on
        // different SvgDocument instances that share subtrees. Tests
        // inject a counting/disabled cache through
        // BasicShapesProjectGeometry(cache) instead.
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
 * a different call site ([VektorPipeline.toCanvas], not
 * [VektorPipeline.renderTree]), and a different memo lifetime (recomputed per
 * canvas-size change, while the projection tree is memoized per
 * document). It is kept in its own Koin module of the same container
 * so `VektorPipeline.Default` still resolves it from one container.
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
    internal val koin: Koin = koinApplication { modules(corePipelineModule, coreToCanvasModule) }.koin
}
