package com.parsleyj.vektor.shared.render.assembly

import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.ProjectionToken
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.render.domain.DroppedEffectReporter as DomainDroppedEffectReporter
import com.parsleyj.vektor.shared.render.domain.ProjectDocument as DomainProjectDocument
import com.parsleyj.vektor.shared.render.domain.ReuseProjection as DomainReuseProjection
import com.parsleyj.vektor.shared.render.inbound.facade.DocProjectionKey
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentPreparation
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentProjectionCache
import com.parsleyj.vektor.shared.render.inbound.facade.DroppedEffectReporter
import com.parsleyj.vektor.shared.render.inbound.facade.ProjectionStore
import com.parsleyj.vektor.shared.render.inbound.facade.TreeProjector

/** Wires the projection-reuse and projection-store use cases over the caller's dropped-effect reporter. */
internal class DefaultDocumentPreparation(
    droppedEffects: DroppedEffectReporter,
) : DocumentPreparation {
    private val domainDroppedEffects: DomainDroppedEffectReporter =
        DomainDroppedEffectReporter { tree, onIssue ->
            droppedEffects.report(tree = tree, onIssue = onIssue)
        }
    private val domainProjectDocument: DomainProjectDocument =
        DomainProjectDocument(droppedEffects = domainDroppedEffects)
    private val domainReuseProjection: DomainReuseProjection =
        DomainReuseProjection(droppedEffects = domainDroppedEffects)

    override fun reuseProjection(
        cache: DocumentProjectionCache,
        key: DocProjectionKey,
        fontResolver: ProjectionToken?,
        onIssue: (SvgIssue) -> Unit,
    ): List<Renderable>? =
        domainReuseProjection(
            cache = cache.toDomain(),
            key = key.toDomain(),
            fontResolver = fontResolver,
            onIssue = onIssue,
        )

    override fun projectDocument(
        document: SvgDocument,
        projector: TreeProjector,
        budget: CreationBudget,
        onIssue: (SvgIssue) -> Unit,
        store: ProjectionStore?,
    ): List<Renderable> =
        domainProjectDocument(
            document = document,
            projector = projector.toDomain(),
            budget = budget,
            onIssue = onIssue,
            store = store?.toDomain(),
        )
}
