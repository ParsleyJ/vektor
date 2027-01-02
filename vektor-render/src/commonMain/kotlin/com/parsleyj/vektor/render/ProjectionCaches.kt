package com.parsleyj.vektor.render

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.render.internal.outbound.RenderProjectionCache
import com.parsleyj.vektor.render.internal.outbound.RenderTextMeasureCache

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
    return RenderProjectionCache(maxBytes = maxBytes, maxDocuments = maxDocuments, maxSubtrees = maxSubtrees)
}

/** Creates consumer-owned text measurement storage; the only way to create a [TextMeasureCache]. */
public fun textMeasureCache(): TextMeasureCache = RenderTextMeasureCache()

/** Returns the holder's measurer for the current Compose environment. */
@InternalVektorApi
public fun TextMeasureCache.measurer(
    resolver: FontFamily.Resolver,
    density: Density,
    direction: LayoutDirection,
): TextMeasurer {
    require(value = this is RenderTextMeasureCache) {
        "textMeasureCache must come from the render module's textMeasureCache() factory"
    }
    return this.measurer(resolver = resolver, density = density, direction = direction)
}
