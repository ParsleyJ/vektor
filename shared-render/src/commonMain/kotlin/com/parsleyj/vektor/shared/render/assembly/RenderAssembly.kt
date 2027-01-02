package com.parsleyj.vektor.shared.render.assembly

import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.ProjectionCacheBudget
import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentPreparation
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentProjectionCache
import com.parsleyj.vektor.shared.render.inbound.facade.DroppedEffectReporter
import com.parsleyj.vektor.shared.render.inbound.facade.TreeProjector
import com.parsleyj.vektor.shared.render.outbound.cache.InMemoryDocumentProjectionCache as DomainInMemoryDocumentProjectionCache

private const val DEFAULT_CACHE_BYTES: Long = 128L * 1024L * 1024L
private const val DEFAULT_MAX_DOCUMENTS: Int = 6
private const val DEFAULT_MAX_SUBTREES: Int = 16_384

/** The wiring of the shared render documents: projection, assets and cache over the domain pieces. */
public object RenderAssembly {
    /**
     * Creates consumer-owned projection storage with a shared byte budget; the only way to create a
     * [ProjectionCache]. `0` turns a tier off.
     */
    public fun projectionCache(
        maxBytes: Long = DEFAULT_CACHE_BYTES,
        maxDocuments: Int = DEFAULT_MAX_DOCUMENTS,
        maxSubtrees: Int = DEFAULT_MAX_SUBTREES,
    ): ProjectionCache {
        require(value = maxBytes >= 0 && maxDocuments >= 0 && maxSubtrees >= 0) {
            "Cache limits must be non-negative"
        }
        return RenderFactory.projectionCache(
            maxBytes = maxBytes,
            maxDocuments = maxDocuments,
            maxSubtrees = maxSubtrees,
        )
    }

    /** The document tier of a [ProjectionCache] made by [projectionCache]. */
    public fun documentsOf(holder: ProjectionCache): DocumentProjectionCache = RenderFactory.documentsOf(holder = holder)

    /** Bytes the projection cache retains across both tiers. */
    public fun retainedBytesOf(holder: ProjectionCache): Long = RenderFactory.retainedBytesOf(holder = holder)

    /** An in-memory document projection cache, for callers that want a document tier alone. */
    public fun inMemoryDocumentProjectionCache(
        maxEntries: Int = DomainInMemoryDocumentProjectionCache.DEFAULT_MAX_ENTRIES,
        maxBytes: Long = DomainInMemoryDocumentProjectionCache.DEFAULT_MAX_BYTES,
        budget: ProjectionCacheBudget? = null,
    ): DocumentProjectionCache =
        RenderFactory.inMemoryDocumentProjectionCache(
            maxEntries = maxEntries,
            maxBytes = maxBytes,
            budget = budget,
        )

    /** The reuse/store use cases of whole-document projections, reporting dropped effects through [droppedEffects]. */
    public fun documentPreparation(droppedEffects: DroppedEffectReporter): DocumentPreparation =
        RenderFactory.documentPreparation(droppedEffects = droppedEffects)

    /** A tree projector over [pipeline], optionally sharing [holder]'s subtree memo. */
    public fun treeProjector(
        pipeline: VektorPipeline,
        holder: ProjectionCache? = null,
    ): TreeProjector = RenderFactory.treeProjector(pipeline = pipeline, holder = holder)
}
