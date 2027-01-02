package com.parsleyj.vektor.shared.render.assembly

import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.ProjectionToken
import com.parsleyj.vektor.shared.render.domain.DocProjectionKey as DomainDocProjectionKey
import com.parsleyj.vektor.shared.render.domain.DocumentProjectionCache as DomainDocumentProjectionCache
import com.parsleyj.vektor.shared.render.domain.KeptProjection as DomainKeptProjection
import com.parsleyj.vektor.shared.render.domain.ProjectionStore as DomainProjectionStore
import com.parsleyj.vektor.shared.render.domain.TreeProjector as DomainTreeProjector
import com.parsleyj.vektor.shared.render.inbound.facade.DocProjectionKey
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentProjectionCache
import com.parsleyj.vektor.shared.render.inbound.facade.KeptProjection
import com.parsleyj.vektor.shared.render.inbound.facade.ProjectionStore
import com.parsleyj.vektor.shared.render.inbound.facade.TreeProjector

internal fun DocProjectionKey.toDomain(): DomainDocProjectionKey =
    DomainDocProjectionKey(
        document = document,
        resolverToken = resolverToken,
        viewport = viewport,
        decoderToken = decoderToken,
        maxCreatedElements = maxCreatedElements,
    )

internal fun DomainDocProjectionKey.toFacade(): DocProjectionKey =
    DocProjectionKey(
        document = document,
        resolverToken = resolverToken,
        viewport = viewport,
        decoderToken = decoderToken,
        maxCreatedElements = maxCreatedElements,
    )

internal fun KeptProjection.toDomain(): DomainKeptProjection =
    DomainKeptProjection(
        tree = tree,
        issues = issues,
        dependsOnFonts = dependsOnFonts,
        fontResolver = fontResolver,
    )

internal fun DomainKeptProjection.toFacade(): KeptProjection =
    KeptProjection(
        tree = tree,
        issues = issues,
        dependsOnFonts = dependsOnFonts,
        fontResolver = fontResolver,
    )

internal fun ProjectionStore.toDomain(): DomainProjectionStore =
    DomainProjectionStore(
        cache = cache.toDomain(),
        key = key.toDomain(),
        dependsOnFonts = dependsOnFonts,
        fontResolver = fontResolver,
        loadIssues = loadIssues,
    )

internal fun TreeProjector.toDomain(): DomainTreeProjector =
    DomainTreeProjector { document, budget, onIssue ->
        project(document = document, budget = budget, onIssue = onIssue)
    }

internal fun DocumentProjectionCache.toDomain(): DomainDocumentProjectionCache =
    when (this) {
        is FacadeDocumentProjectionCache -> {
            delegate
        }

        else -> {
            PublicToDomainDocumentProjectionCache(cache = this)
        }
    }

/** Public facade over a domain document projection cache, converting keys and kept projections. */
internal class FacadeDocumentProjectionCache(
    internal val delegate: DomainDocumentProjectionCache,
) : DocumentProjectionCache {
    override val misses: Int
        get() = delegate.misses

    override fun get(
        key: DocProjectionKey,
        fontResolver: ProjectionToken?,
    ): KeptProjection? = delegate.get(key = key.toDomain(), fontResolver = fontResolver)?.toFacade()

    override fun put(
        key: DocProjectionKey,
        projection: KeptProjection,
        drawn: SvgDocument,
    ) {
        delegate.put(key = key.toDomain(), projection = projection.toDomain(), drawn = drawn)
    }

    override fun resetMisses() {
        delegate.resetMisses()
    }
}

/** Domain view over a caller-supplied facade document projection cache. */
internal class PublicToDomainDocumentProjectionCache(
    private val cache: DocumentProjectionCache,
) : DomainDocumentProjectionCache {
    override val misses: Int
        get() = cache.misses

    override fun get(
        key: DomainDocProjectionKey,
        fontResolver: ProjectionToken?,
    ): DomainKeptProjection? = cache.get(key = key.toFacade(), fontResolver = fontResolver)?.toDomain()

    override fun put(
        key: DomainDocProjectionKey,
        projection: DomainKeptProjection,
        drawn: SvgDocument,
    ) {
        cache.put(key = key.toFacade(), projection = projection.toFacade(), drawn = drawn)
    }

    override fun resetMisses() {
        cache.resetMisses()
    }
}
