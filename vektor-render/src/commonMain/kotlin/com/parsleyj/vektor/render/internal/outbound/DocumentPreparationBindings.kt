package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.infra.draw.assembly.reportDroppedEffectPrimitives
import com.parsleyj.vektor.render.internal.domain.DroppedEffectReporter
import com.parsleyj.vektor.render.internal.domain.TreeProjector

/** [TreeProjector] over `ProjectAssembly.pipeline().renderTree`. */
internal class PipelineTreeProjector(
    private val pipeline: VektorPipeline,
    private val cache: ProjectionCache? = null,
) : TreeProjector {
    override fun project(
        document: SvgDocument,
        budget: CreationBudget,
        onIssue: (SvgIssue) -> Unit,
    ): List<Renderable> =
        pipeline.renderTree(
            document = document,
            viewport = null,
            budget = budget,
            issues = IssueSink(function = onIssue),
            projectionCache = cache,
        )
}

/** [DroppedEffectReporter] over this platform's [reportDroppedEffectPrimitives]. */
internal object PlatformDroppedEffectReporter : DroppedEffectReporter {
    override fun report(
        tree: List<Renderable>,
        onIssue: (SvgIssue) -> Unit,
    ) {
        reportDroppedEffectPrimitives(tree = tree, onIssue = onIssue)
    }
}
