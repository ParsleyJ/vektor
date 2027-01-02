package com.parsleyj.vektor.compose

import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache

private const val DEFAULT_CACHE_BYTES: Long = 128L * 1024L * 1024L
private const val DEFAULT_MAX_DOCUMENTS: Int = 6
private const val DEFAULT_MAX_SUBTREES: Int = 16_384

/**
 * Creates consumer-owned projection storage with a shared byte budget; the only way to create
 * a [ProjectionCache] for display.
 */
public fun projectionCache(
    maxBytes: Long = DEFAULT_CACHE_BYTES,
    maxDocuments: Int = DEFAULT_MAX_DOCUMENTS,
    maxSubtrees: Int = DEFAULT_MAX_SUBTREES,
): ProjectionCache =
    DisplayAssembly
        .runtime()
        .projectionCache(
            maxBytes = maxBytes,
            maxDocuments = maxDocuments,
            maxSubtrees = maxSubtrees,
        )

/** Creates consumer-owned text measurement storage for display. */
public fun textMeasureCache(): TextMeasureCache = DisplayAssembly.runtime().textMeasureCache()
