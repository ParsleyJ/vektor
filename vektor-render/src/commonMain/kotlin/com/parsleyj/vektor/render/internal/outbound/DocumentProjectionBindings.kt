package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.internal.domain.DocProjectionKey
import com.parsleyj.vektor.render.internal.domain.DocumentProjectionCache
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * [DocumentProjectionCache] held in memory: a bounded LRU map behind one
 * monitor lock.
 *
 * Sibling cache: core's `ProjectionCache` memoizes per-subtree projections
 * inside `renderTree()` and is value-keyed; this one is whole-document and
 * reference-keyed.
 *
 * **Behaviour:**
 * - Bounded LRU: once [maxEntries] entries are resident the least-recently
 *   used entry is evicted on the next [put], bounding memory for workloads
 *   that cycle through many distinct documents.
 * - [misses] counts projections actually computed: incremented by [get]
 *   on a cache miss, or by [put] when the cache is disabled
 *   ([maxEntries] == 0). A [get] on a present key (a hit) does not
 *   increment [misses].
 * - Thread-safe: concurrent calls on the same instance are safe.
 *
 * **Gotchas:**
 * - Keyed on [SvgDocument] REFERENCE identity. Two structurally-identical
 *   but distinct instances are separate entries. If a document is mutated
 *   and the same instance is rasterized again, the cache returns the stale
 *   pre-mutation projection — callers that modify a document must supply a
 *   fresh instance (or the structural-sharing copy) to force a miss.
 * - The [DocProjectionKey.resolverToken] axis is compared with `equals`
 *   (by reference unless the resolver overrides it).
 *   Pass a STABLE token instance (a singleton, an object, or a hoisted
 *   `val`) across calls; a fresh lambda or `object` literal per call
 *   produces a different reference each time and always misses.
 *
 * @property maxEntries bounded-LRU capacity; `0` disables caching (every
 *   [put] counts as a miss and nothing is stored).
 */
internal class InMemoryDocumentProjectionCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) : DocumentProjectionCache {
    private val map: LinkedHashMap<DocProjectionKey, CachedProjection> = LinkedHashMap()
    private val lock = SynchronizedObject()
    private var missCount: Int = 0

    /**
     * Number of projections actually computed (missed) since construction or
     * the last [resetMisses] call. See class-level miss-counting contract.
     */
    internal val misses: Int
        get() = synchronized(lock) { missCount }

    /** Reset [misses] to zero. */
    internal fun resetMisses() {
        synchronized(lock) { missCount = 0 }
    }

    /**
     * Return the cached viewBox-space `List<Renderable>` for [key], or `null`
     * on a miss. A hit marks [key] as most-recently-used and does not
     * increment [misses]. A miss (key absent) increments [misses]. When
     * [maxEntries] is 0, always returns `null` without incrementing [misses]
     * (the disabled path counts the miss in [put] instead).
     *
     * An entry stored with `dependsOnFonts = true` (its load rasterized a
     * nested SVG) hits only when [fontResolver] `equals` the
     * resolver it was stored with; otherwise it is a miss. Other entries
     * ignore [fontResolver], so a resolver change never re-loads them.
     */
    override fun get(
        key: DocProjectionKey,
        fontResolver: Any?,
    ): List<Renderable>? {
        if (maxEntries == 0) {
            return null
        }
        return synchronized(lock) {
            val entry =
                touchEntry(key)?.let {
                    if (!it.dependsOnFonts || it.fontResolver == fontResolver) {
                        it
                    } else {
                        null
                    }
                }
            if (entry == null) {
                missCount++
            }
            entry?.tree
        }
    }

    /**
     * Store [tree] under [key], evicting the least-recently-used entry if the
     * cache is now over capacity. When [maxEntries] is 0, increments [misses]
     * and stores nothing. [dependsOnFonts] marks a tree holding nested-SVG
     * bitmaps drawn with [fontResolver] (see [get]).
     */
    override fun put(
        key: DocProjectionKey,
        tree: List<Renderable>,
        dependsOnFonts: Boolean,
        fontResolver: Any?,
    ) {
        if (maxEntries == 0) {
            synchronized(lock) { missCount++ }
            return
        }
        synchronized(lock) {
            map[key] = CachedProjection(tree, dependsOnFonts, fontResolver)
            evictEldest()
        }
    }

    private fun touchEntry(key: DocProjectionKey): CachedProjection? {
        val entry = map.remove(key) ?: return null
        map[key] = entry
        return entry
    }

    private fun evictEldest() {
        while (map.size > maxEntries) {
            map.remove(map.keys.first())
        }
    }

    internal companion object {
        /** Default bounded-LRU capacity. Override via constructor when tuning. */
        internal const val DEFAULT_MAX_ENTRIES: Int = 64
    }
}

/** One cache entry: the tree plus its font dependency. */
private class CachedProjection(
    val tree: List<Renderable>,
    val dependsOnFonts: Boolean,
    val fontResolver: Any?,
)
