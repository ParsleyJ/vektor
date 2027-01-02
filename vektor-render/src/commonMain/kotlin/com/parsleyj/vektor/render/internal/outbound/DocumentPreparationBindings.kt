package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.core.CreationBudget
import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.ProjectionCache
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.internal.domain.DroppedEffectReporter
import com.parsleyj.vektor.render.internal.domain.TreeProjector

/** [TreeProjector] over [VektorPipeline.renderTree]. */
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
