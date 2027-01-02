package com.parsleyj.vektor.compose

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.infra.draw.assembly.RenderTextMeasureCache
import com.parsleyj.vektor.scene.TextMeasureCache

private const val TEXT_MEASURE_CACHE_MESSAGE: String =
    "textMeasureCache must come from the render module's textMeasureCache() factory"

/** Returns the holder's measurer for the current Compose environment. */
@InternalVektorApi
public fun TextMeasureCache.measurer(
    resolver: FontFamily.Resolver,
    density: Density,
    direction: LayoutDirection,
): TextMeasurer {
    require(value = this is RenderTextMeasureCache) { TEXT_MEASURE_CACHE_MESSAGE }
    return this.measurer(resolver = resolver, density = density, direction = direction)
}
