package com.parsleyj.vektor.core.internal.di

import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.ExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionCache
import com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas
import com.parsleyj.vektor.core.projection.internal.domain.ToCanvas
import com.parsleyj.vektor.core.style.internal.domain.CascadeStyle
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle

internal fun coreExpandUses(): ExpandUses = InliningExpandUses()

internal fun coreCascadeStyle(): CascadeStyle = InheritingCascadeStyle()

internal fun coreProjectGeometry(): ProjectGeometry =
    BasicShapesProjectGeometry(cache = ProjectionCache(maxEntries = 0))

internal fun coreToCanvas(): ToCanvas = RootFitToCanvas()

internal fun corePipeline(): VektorPipeline =
    VektorPipeline(
        expandUses = coreExpandUses(),
        cascadeStyle = coreCascadeStyle(),
        projectGeometry = coreProjectGeometry(),
        fitToCanvas = coreToCanvas(),
    )
