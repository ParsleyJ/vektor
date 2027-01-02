package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline

internal val defaultPipeline: VektorPipeline =
    VektorPipeline(
        expandUses = InliningExpandUses(),
        cascadeStyle = InheritingCascadeStyle(),
        projectGeometry = BasicShapesProjectGeometry(cache = ProjectionCache(maxEntries = 0)),
        fitToCanvas = RootFitToCanvas(),
    )
