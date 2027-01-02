package com.parsleyj.vektor.feature.display.outbound.render

import com.parsleyj.vektor.infra.draw.assembly.RenderTextMeasureCache
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly

/** Creates consumer-owned projection storage with a shared byte budget for display. */
public fun displayProjectionCache(
    maxBytes: Long,
    maxDocuments: Int,
    maxSubtrees: Int,
): ProjectionCache =
    RenderAssembly.projectionCache(
        maxBytes = maxBytes,
        maxDocuments = maxDocuments,
        maxSubtrees = maxSubtrees,
    )

/** Creates consumer-owned text measurement storage for display. */
public fun displayTextMeasureCache(): TextMeasureCache = RenderTextMeasureCache()
