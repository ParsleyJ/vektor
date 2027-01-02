package com.parsleyj.vektor.shared.render.outbound.cache

import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.ProjectionCacheBudget
import com.parsleyj.vektor.scene.ProjectionToken
import com.parsleyj.vektor.shared.render.domain.DocProjectionKey
import com.parsleyj.vektor.shared.render.domain.DocumentProjectionCache
import com.parsleyj.vektor.shared.render.domain.KeptProjection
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
 * - Bounded LRU: once [maxEntries] entries are resident, or their drawings
 *   take [maxBytes] together, the least-recently used entries are evicted on
 *   the next [put], bounding memory for workloads that cycle through many
 *   distinct documents.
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
 * @property maxBytes how much the kept drawings may take together, as
 *   [drawingSizeInBytes] counts it.
 */
public class InMemoryDocumentProjectionCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val budget: ProjectionCacheBudget? = null,
) : DocumentProjectionCache {
    private val map: LinkedHashMap<DocProjectionKey, CachedProjection> = LinkedHashMap()
    private val lock = SynchronizedObject()
    private var missCount: Int = 0
    private var keptBytes: Long = 0L

    init {
        budget?.register(oldestUse = ::oldestUse, evict = ::evictOldest)
    }

    /**
     * Number of projections actually computed (missed) since construction or
     * the last [resetMisses] call. See class-level miss-counting contract.
     */
    public override val misses: Int
        get() = locked { missCount }

    /** Reset [misses] to zero. */
    public override fun resetMisses() {
        locked { missCount = 0 }
    }

    /**
     * Return the cached projection for [key], or `null`
     * on a miss. A hit marks [key] as most-recently-used and does not
     * increment [misses]. A miss (key absent) increments [misses]. When
     * [maxEntries] is 0, always returns `null` without incrementing [misses]
     * (the disabled path counts the miss in [put] instead).
     *
     * A projection that depends on fonts (its load rasterized a
     * nested SVG) hits only when [fontResolver] `equals` the
     * resolver it was made with; otherwise it is a miss. Other entries
     * ignore [fontResolver], so a resolver change never re-loads them.
     */
    override fun get(
        key: DocProjectionKey,
        fontResolver: ProjectionToken?,
    ): KeptProjection? {
        if (maxEntries == 0 || maxBytes == 0L) {
            return null
        }
        return locked {
            val entry =
                touchEntry(key = key)?.projection?.let {
                    if (!it.dependsOnFonts || it.fontResolver == fontResolver) {
                        it
                    } else {
                        null
                    }
                }
            if (entry == null) {
                missCount++
            }
            entry
        }
    }

    /**
     * Store [projection] under [key], evicting the least-recently-used entries while
     * the cache is over one of its limits. A drawing larger than [maxBytes] is
     * not stored: it would push out all others and then itself. When
     * [maxEntries] is 0, increments [misses] and stores nothing.
     */
    override fun put(
        key: DocProjectionKey,
        projection: KeptProjection,
        drawn: SvgDocument,
    ) {
        if (maxEntries == 0 || maxBytes == 0L) {
            locked { missCount++ }
            return
        }
        val entry =
            CachedProjection(
                projection = projection,
                bytes = drawingSizeInBytes(drawn = drawn, projection = projection),
            )
        locked {
            val before = keptBytes
            removeEntry(key = key)
            if (entry.bytes <= maxBytes) {
                entry.lastUse = nextUse()
                map[key] = entry
                keptBytes += entry.bytes
                evictEldest()
            }
            budget?.changed(bytes = keptBytes - before)
        }
    }

    private fun <T> locked(action: () -> T): T =
        if (budget == null) {
            synchronized(lock = lock, block = action)
        } else {
            budget.locked(action = action)
        }

    private fun nextUse(): Long = budget?.nextUse() ?: 0L

    private fun oldestUse(): Long = map.values.firstOrNull()?.lastUse ?: Long.MAX_VALUE

    private fun evictOldest(): Boolean {
        val eldest = map.keys.firstOrNull() ?: return false
        val before = keptBytes
        removeEntry(key = eldest)
        budget?.changed(bytes = keptBytes - before)
        return true
    }

    private fun touchEntry(key: DocProjectionKey): CachedProjection? {
        val entry = map.remove(key) ?: return null
        entry.lastUse = nextUse()
        map[key] = entry
        return entry
    }

    private fun removeEntry(key: DocProjectionKey) {
        map.remove(key)?.let { entry -> keptBytes -= entry.bytes }
    }

    private fun evictEldest() {
        while (map.size > maxEntries || keptBytes > maxBytes) {
            removeEntry(key = map.keys.first())
        }
    }

    /** Defaults for the in-memory document tier. */
    public companion object {
        /** Default bounded-LRU capacity. Override via constructor when tuning. */
        public const val DEFAULT_MAX_ENTRIES: Int = 64

        /**
         * 64 MB: about three pages, each with a picture of 2,400 by 2,350 pixels. Enough to draw a
         * document again in several sizes without decoding, and little beside what one such page
         * takes while it is drawn. The kept drawings cannot be released on demand, so more
         * would stay in every app that has ever drawn a few large pictures.
         */
        public const val DEFAULT_MAX_BYTES: Long = 64L * 1024L * 1024L
    }
}

/** One cache entry: the projection and its size. */
private class CachedProjection(
    val projection: KeptProjection,
    val bytes: Long,
) {
    var lastUse: Long = 0L
}
