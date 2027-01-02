package com.parsleyj.vektor.shared.render.outbound.project

import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline
import com.parsleyj.vektor.shared.render.domain.TreeProjector

/** [TreeProjector] over `VektorPipeline.renderTree`. */
public class PipelineTreeProjector(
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
