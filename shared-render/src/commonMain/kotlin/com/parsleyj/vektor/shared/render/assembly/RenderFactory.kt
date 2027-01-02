package com.parsleyj.vektor.shared.render.assembly

import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.ProjectionCacheBudget
import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentPreparation
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentProjectionCache
import com.parsleyj.vektor.shared.render.inbound.facade.DroppedEffectReporter
import com.parsleyj.vektor.shared.render.inbound.facade.TreeProjector
import com.parsleyj.vektor.shared.render.outbound.cache.InMemoryDocumentProjectionCache as DomainInMemoryDocumentProjectionCache
import com.parsleyj.vektor.shared.render.outbound.cache.RenderProjectionCache
import com.parsleyj.vektor.shared.render.outbound.project.PipelineTreeProjector

/** Plain-constructor wiring of the shared render pieces; every object is caller-owned. */
internal object RenderFactory {
    internal fun projectionCache(
        maxBytes: Long,
        maxDocuments: Int,
        maxSubtrees: Int,
    ): ProjectionCache =
        RenderProjectionCache(
            maxBytes = maxBytes,
            maxDocuments = maxDocuments,
            maxSubtrees = maxSubtrees,
        )

    internal fun documentsOf(holder: ProjectionCache): DocumentProjectionCache {
        require(value = holder is RenderProjectionCache) {
            "projectionCache must come from the render module's projectionCache() factory"
        }
        return FacadeDocumentProjectionCache(delegate = holder.documents)
    }

    internal fun retainedBytesOf(holder: ProjectionCache): Long {
        require(value = holder is RenderProjectionCache) {
            "projectionCache must come from the render module's projectionCache() factory"
        }
        return holder.retainedBytes
    }

    internal fun inMemoryDocumentProjectionCache(
        maxEntries: Int,
        maxBytes: Long,
        budget: ProjectionCacheBudget?,
    ): DocumentProjectionCache =
        FacadeDocumentProjectionCache(
            delegate =
                DomainInMemoryDocumentProjectionCache(
                    maxEntries = maxEntries,
                    maxBytes = maxBytes,
                    budget = budget,
                ),
        )

    internal fun documentPreparation(droppedEffects: DroppedEffectReporter): DocumentPreparation =
        DefaultDocumentPreparation(droppedEffects = droppedEffects)

    internal fun treeProjector(
        pipeline: VektorPipeline,
        holder: ProjectionCache?,
    ): TreeProjector {
        val projector = PipelineTreeProjector(pipeline = pipeline, cache = holder)
        return TreeProjector { document, budget, onIssue ->
            projector.project(
                document = document,
                budget = budget,
                onIssue = onIssue,
            )
        }
    }
}
