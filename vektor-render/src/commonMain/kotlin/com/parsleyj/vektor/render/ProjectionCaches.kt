package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.ProjectionCache
import com.parsleyj.vektor.core.ProjectionCacheBudget
import com.parsleyj.vektor.core.TextMeasureCache
import com.parsleyj.vektor.core.createSubtreeMemo
import com.parsleyj.vektor.render.internal.outbound.InMemoryDocumentProjectionCache
import com.parsleyj.vektor.render.internal.outbound.KEPT_TEXT_LAYOUTS
import com.parsleyj.vektor.render.internal.outbound.platformTextMeasurer
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.core.InternalVektorApi
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** How many Compose text environments one [TextMeasureCache] keeps measurers for. */
internal const val KEPT_TEXT_ENVIRONMENTS: Int = 4

/** Creates consumer-owned projection storage with a shared byte budget; the only way to create a [ProjectionCache]. */
public fun projectionCache(
    maxBytes: Long = 128L * 1024L * 1024L,
    maxDocuments: Int = 6,
    maxSubtrees: Int = 16_384,
): ProjectionCache {
    require(maxBytes >= 0 && maxDocuments >= 0 && maxSubtrees >= 0) { "Cache limits must be non-negative" }
    return RenderProjectionCache(maxBytes, maxDocuments, maxSubtrees)
}

/** Creates consumer-owned text measurement storage; the only way to create a [TextMeasureCache]. */
public fun textMeasureCache(): TextMeasureCache = RenderTextMeasureCache()

internal class RenderProjectionCache(maxBytes: Long, maxDocuments: Int, maxSubtrees: Int) : ProjectionCache {
    internal val budget = SharedProjectionBudget(maxBytes)
    private val memo: Any = createSubtreeMemo(maxSubtrees, maxBytes, budget)
    internal val documents: InMemoryDocumentProjectionCache = InMemoryDocumentProjectionCache(maxDocuments, maxBytes, budget)

    override fun subtreeMemo(): Any = memo
}

internal class RenderTextMeasureCache : TextMeasureCache {
    internal val measurer: TextMeasurer? by lazy { platformTextMeasurer() }
    private val lock = SynchronizedObject()
    private val measurers: LinkedHashMap<Triple<FontFamily.Resolver, Density, LayoutDirection>, TextMeasurer> = LinkedHashMap()

    internal fun measurer(resolver: FontFamily.Resolver, density: Density, direction: LayoutDirection): TextMeasurer =
        synchronized(lock) {
            val key = Triple(resolver, density, direction)
            val existing: TextMeasurer? = measurers.remove(key)
            if (existing != null) {
                measurers[key] = existing
                return@synchronized existing
            }
            val created = TextMeasurer(resolver, density, direction, cacheSize = KEPT_TEXT_LAYOUTS)
            if (measurers.size >= KEPT_TEXT_ENVIRONMENTS) {
                val eldest: Triple<FontFamily.Resolver, Density, LayoutDirection> = measurers.keys.first()
                measurers.remove(eldest)
            }
            measurers[key] = created
            created
        }
}

/** Returns the holder's measurer for the current Compose environment. */
@InternalVektorApi
public fun TextMeasureCache.measurer(
    resolver: FontFamily.Resolver,
    density: Density,
    direction: LayoutDirection,
): TextMeasurer {
    require(this is RenderTextMeasureCache) {
        "textMeasureCache must come from the render module's textMeasureCache() factory"
    }
    return this.measurer(resolver, density, direction)
}

internal class SharedProjectionBudget(private val maxBytes: Long) : ProjectionCacheBudget {
    private class RegisteredEvictor(
        val oldestUse: () -> Long,
        val evict: () -> Boolean,
    )

    private val lock = SynchronizedObject()
    private val evictors = mutableListOf<RegisteredEvictor>()
    private var bytes: Long = 0
    private var use: Long = 0
    internal val retainedBytes: Long
        get() = locked { bytes }

    override fun <T> locked(action: () -> T): T = synchronized(lock, action)

    override fun register(oldestUse: () -> Long, evict: () -> Boolean) {
        locked { evictors.add(RegisteredEvictor(oldestUse, evict)) }
    }

    override fun nextUse(): Long = ++use

    override fun changed(bytes: Long) {
        this.bytes += bytes
        if (bytes > 0) {
            while (this.bytes > maxBytes) {
                val evictor: RegisteredEvictor = evictors.minByOrNull { it.oldestUse() } ?: break
                if (!evictor.evict()) {
                    break
                }
            }
        }
    }
}
