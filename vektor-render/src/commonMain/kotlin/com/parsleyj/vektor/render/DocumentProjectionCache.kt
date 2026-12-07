package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Renderable
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Memoizes the viewBox-space projection of a whole [SvgDocument] — the
 * `List<Renderable>` produced by asset loading and style/geometry cascade —
 * so that repeated [VektorRasterizer.rasterize] calls on the same document skip that
 * pipeline entirely and proceed directly to the per-call fit and draw.
 *
 * Sibling cache: core's `ProjectionCache` memoizes per-subtree projections
 * inside `renderTree()` and is value-keyed; this one is whole-document and
 * reference-keyed.
 *
 * The cache is keyed on [DocProjectionKey]: document reference identity,
 * asset-resolver token, slot-predicate token, and viewport. One entry
 * serves all output densities and sizes, because the stored tree is in
 * viewBox user-space; per-density scaling is applied downstream after the
 * cache lookup.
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
 * - On a cache hit, any [com.parsleyj.vektor.core.SvgIssue]s the first
 *   projection emitted are NOT re-emitted; callers that need per-call issue
 *   reporting must disable the cache or use a fresh document instance.
 *
 * **Gotchas:**
 * - Keyed on [SvgDocument] REFERENCE identity. Two structurally-identical
 *   but distinct instances are separate entries. If a document is mutated
 *   and the same instance is passed to [VektorRasterizer.rasterize] again, the cache returns
 *   the stale pre-mutation projection — callers that modify a document must
 *   supply a fresh instance (or the structural-sharing copy) to force a miss.
 * - The [DocProjectionKey.resolverToken] and [DocProjectionKey.isSlotToken]
 *   axes are also reference-compared. Pass STABLE token instances (a
 *   singleton, an object, or a hoisted `val`) across calls; a fresh lambda
 *   or `object` literal per call produces a different reference each time
 *   and always misses.
 *
 * @property maxEntries bounded-LRU capacity; `0` disables caching (every
 *   [put] counts as a miss and nothing is stored).
 */
internal class DocumentProjectionCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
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
     * nested SVG, issue #342) hits only when [fontResolver] `equals` the
     * resolver it was stored with; otherwise it is a miss. Other entries
     * ignore [fontResolver], so a resolver change never re-loads them.
     */
    internal fun get(
        key: DocProjectionKey,
        fontResolver: Any? = null,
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
    internal fun put(
        key: DocProjectionKey,
        tree: List<Renderable>,
        dependsOnFonts: Boolean = false,
        fontResolver: Any? = null,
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

/**
 * Composite key identifying one whole-document projection in
 * [DocumentProjectionCache]. Two keys are equal if and only if all four
 * axes match.
 *
 * @property document the [SvgDocument] being projected. Compared by
 *   REFERENCE identity — a structurally-identical but distinct instance is
 *   a different key. Pass the same instance across calls to get a hit;
 *   any mutation that produces a new instance produces a miss.
 * @property resolverToken the asset-resolver identity. Compared by
 *   REFERENCE. A different resolver may load different `<image>` bytes;
 *   pass the same stable instance (e.g. a singleton or hoisted `val`)
 *   across calls to share cache entries.
 * @property isSlotToken the slot-predicate identity. Compared by REFERENCE.
 *   Different predicates produce different cache entries. Pass a stable
 *   instance (e.g. a file-scope `val`) to enable hits.
 * @property viewport the viewport passed to the projection, or `null` for
 *   the no-culling path. Compared by VALUE — two equal [Rect] instances
 *   share one cache entry.
 *
 * The `FontResolver` is deliberately NOT a key axis: only trees whose load
 * rasterized a nested SVG depend on it, which is known after loading, so
 * [DocumentProjectionCache.get] checks it per entry instead (issue #342).
 */
internal data class DocProjectionKey(
    val document: SvgDocument,
    val resolverToken: Any,
    val isSlotToken: Any,
    val viewport: Rect?,
)

/** One cache entry: the tree plus its font dependency (issue #342). */
private class CachedProjection(
    val tree: List<Renderable>,
    val dependsOnFonts: Boolean,
    val fontResolver: Any?,
)
