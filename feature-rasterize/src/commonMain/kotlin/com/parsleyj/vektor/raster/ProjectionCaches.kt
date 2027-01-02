package com.parsleyj.vektor.raster

import com.parsleyj.vektor.infra.draw.assembly.RenderTextMeasureCache
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly

private const val DEFAULT_CACHE_BYTES: Long = 128L * 1024L * 1024L
private const val DEFAULT_MAX_DOCUMENTS: Int = 6
private const val DEFAULT_MAX_SUBTREES: Int = 16_384

/** Creates consumer-owned projection storage with a shared byte budget; the only way to create a [ProjectionCache]. */
public fun projectionCache(
    maxBytes: Long = DEFAULT_CACHE_BYTES,
    maxDocuments: Int = DEFAULT_MAX_DOCUMENTS,
    maxSubtrees: Int = DEFAULT_MAX_SUBTREES,
): ProjectionCache {
    require(value = maxBytes >= 0 && maxDocuments >= 0 && maxSubtrees >= 0) { "Cache limits must be non-negative" }
    return RenderAssembly.projectionCache(maxBytes = maxBytes, maxDocuments = maxDocuments, maxSubtrees = maxSubtrees)
}

/** Creates consumer-owned text measurement storage; the only way to create a [TextMeasureCache]. */
public fun textMeasureCache(): TextMeasureCache = RenderTextMeasureCache()
