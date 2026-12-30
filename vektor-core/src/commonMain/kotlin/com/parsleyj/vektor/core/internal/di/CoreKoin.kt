package com.parsleyj.vektor.core.internal.di

import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.internal.domain.LoadAssets
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.ExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionCache
import com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas
import com.parsleyj.vektor.core.projection.internal.domain.ToCanvas
import com.parsleyj.vektor.core.style.internal.domain.CascadeStyle
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * Default bindings for the three [SvgDocument] projection stages run by
 * [VektorPipeline.renderTree], in order: [ExpandUses] → [CascadeStyle] →
 * [ProjectGeometry]. The limit on references before the last one is a function
 * without collaborators and has no binding. Each is uniformly `(input, IssueSink) -> output`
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
        // The per-subtree projection memo: a process-lifetime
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
 * The [LoadAssets] use case, apart from the projection stages and
 * [ToCanvas]: it runs before [VektorPipeline.renderTree], not inside it.
 * A stateless `single`, looked up once as [CoreKoin.loadAssets]; the
 * source and codec ports arrive per call.
 */
internal val coreAssetsModule: Module =
    module {
        single { LoadAssets() }
    }

/**
 * Isolated Koin container for `:vektor-core`, per Koin's documented
 * SDK pattern: the library never calls `startKoin`, so a consuming
 * app's own Koin setup cannot collide with VeKTor's bindings.
 *
 * Each VeKTor module holds its own container; nothing is resolved
 * across Gradle-module boundaries. [LoadAssets] is looked up here once,
 * so no asset load resolves anything from [koin].
 */
internal object CoreKoin {
    internal val koin: Koin = koinApplication { modules(corePipelineModule, coreToCanvasModule, coreAssetsModule) }.koin

    internal val loadAssets: LoadAssets = koin.get()
}
