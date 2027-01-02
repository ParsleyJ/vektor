package com.parsleyj.vektor.shared.project.assembly

import com.parsleyj.vektor.scene.ProjectionCacheBudget
import com.parsleyj.vektor.shared.project.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.shared.project.domain.InheritingCascadeStyle
import com.parsleyj.vektor.shared.project.domain.InliningExpandUses
import com.parsleyj.vektor.shared.project.domain.RootFitToCanvas
import com.parsleyj.vektor.shared.project.domain.SubtreeMemo
import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline

/** The wiring of the shared projection engine: builds the pipeline and subtree memo over the domain. */
public object ProjectAssembly {
    private val defaultPipeline: VektorPipeline =
        VektorPipeline(
            expandUses = InliningExpandUses(),
            cascadeStyle = InheritingCascadeStyle(),
            projectGeometry = BasicShapesProjectGeometry(cache = SubtreeMemo(maxEntries = 0)),
            fitToCanvas = RootFitToCanvas(),
        )

    /** The default pipeline, without a retained memo. */
    public fun pipeline(): VektorPipeline = defaultPipeline

    /** Creates the opaque subtree memo used by a projection cache implementation. */
    public fun createSubtreeMemo(
        maxEntries: Int,
        maxBytes: Long,
        budget: ProjectionCacheBudget,
    ): Any = SubtreeMemo(maxEntries = maxEntries, maxBytes = maxBytes, budget = budget)
}
