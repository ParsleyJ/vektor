package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.internal.domain.LoadAssets
import com.parsleyj.vektor.core.internal.outbound.DecoderImageCodec
import com.parsleyj.vektor.core.internal.outbound.ResolverAssetSource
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

/** Koin parameter index of the per-call [AssetResolver] for [LoadAssets]. */
internal const val LOAD_ASSETS_RESOLVER_PARAMETER: Int = 0

/** Koin parameter index of the per-call [ImageDecoder] for [LoadAssets]. */
internal const val LOAD_ASSETS_DECODER_PARAMETER: Int = 1

/**
 * The [LoadAssets] use case, apart from the projection stages and
 * [ToCanvas]: it runs before [VektorPipeline.renderTree], not inside it.
 *
 * A `factory`, because its outbound adapters wrap per-call values: look it
 * up with `parametersOf(resolver, decoder)` (an [AssetResolver] then an
 * [ImageDecoder], at [LOAD_ASSETS_RESOLVER_PARAMETER] and
 * [LOAD_ASSETS_DECODER_PARAMETER]). Indexed, not by type, so one object
 * implementing both ports cannot be picked up in the wrong role.
 */
internal val coreAssetsModule: Module =
    module {
        factory { parameters ->
            LoadAssets(
                ResolverAssetSource(parameters.get<AssetResolver>(LOAD_ASSETS_RESOLVER_PARAMETER)),
                DecoderImageCodec(parameters.get<ImageDecoder>(LOAD_ASSETS_DECODER_PARAMETER)),
            )
        }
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
    internal val koin: Koin = koinApplication { modules(corePipelineModule, coreToCanvasModule, coreAssetsModule) }.koin
}
