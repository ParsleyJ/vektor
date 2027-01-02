package com.parsleyj.vektor.infra.draw.assembly

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.scene.TextMeasureCache
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** How many Compose text environments one [TextMeasureCache] keeps measurers for. */
public const val KEPT_TEXT_ENVIRONMENTS: Int = 4

/** Consumer-owned [TextMeasureCache] holding one headless measurer and a bounded set of environment measurers. */
public class RenderTextMeasureCache : TextMeasureCache {
    /** The headless measurer, or null when the platform has none. */
    public val measurer: TextMeasurer? by lazy { platformTextMeasurer() }
    private val lock = SynchronizedObject()
    private val measurers: LinkedHashMap<Triple<FontFamily.Resolver, Density, LayoutDirection>, TextMeasurer> =
        LinkedHashMap()

    /** Returns or creates the measurer for the Compose text environment given by [resolver], [density] and [direction]. */
    public fun measurer(
        resolver: FontFamily.Resolver,
        density: Density,
        direction: LayoutDirection,
    ): TextMeasurer =
        synchronized(lock = lock) {
            val key = Triple(first = resolver, second = density, third = direction)
            val existing: TextMeasurer? = measurers.remove(key)
            if (existing != null) {
                measurers[key] = existing
                return@synchronized existing
            }
            val created =
                TextMeasurer(
                    defaultFontFamilyResolver = resolver,
                    defaultDensity = density,
                    defaultLayoutDirection = direction,
                    cacheSize = KEPT_TEXT_LAYOUTS,
                )
            if (measurers.size >= KEPT_TEXT_ENVIRONMENTS) {
                val eldest: Triple<FontFamily.Resolver, Density, LayoutDirection> = measurers.keys.first()
                measurers.remove(eldest)
            }
            measurers[key] = created
            created
        }
}
