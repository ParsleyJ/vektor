package com.parsleyj.vektor.core

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Memoizes per-subtree projection results across [BasicShapesProjectGeometry]
 * calls, so unchanged subtrees — those structurally shared after a `doc.set` —
 * skip re-projection entirely.
 *
 * Maps a [ProjectionKey] (post-cascade subtree value + definition epoch +
 * slot-predicate token) to the `Renderable?` that subtree produces.
 * A single instance survives across `renderTree()` calls; different
 * `SvgDocument` instances that share subtrees reuse each other's entries —
 * the structural-sharing win the immutable model depends on.
 *
 * **Behaviour:**
 * - Bounded LRU: evicts the least-recently-used entry once capacity
 *   reaches [maxEntries], bounding memory across many `doc.set` mutations.
 * - `null` results ARE cached: a node that projects to nothing (definitional
 *   container, degenerate shape) must not recompute on every hit.
 * - `maxEntries = 0`: the cache is fully disabled — every call computes
 *   and every call counts as a miss. Used by differential tests to produce
 *   a reference "no-memo" baseline.
 * - Thread-safe: concurrent `renderTree()` calls on the same instance are safe.
 *
 * **Gotchas:**
 * - Key hashing is O(subtree size): [ProjectionKey.subtree] is hashed by
 *   value equality, which traverses the subtree. The win materialises only
 *   when projection cost exceeds hashing cost (non-trivial clip-path
 *   resolution, gradient lookup, etc.).
 * - Correctness depends on [ProjectionKey.defsEpoch] changing whenever a
 *   referenced definition (`<clipPath>`, gradient) changes, even when the
 *   referencing subtree's value is stable. See [computeDefsEpochForDoc].
 *
 * @property maxEntries bounded-LRU capacity; `0` disables caching.
 */
internal class ProjectionCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    /**
     * Distinguishes "cached null result" from "key absent" in the backing map.
     */
    private class CacheEntry(
        val result: Renderable?,
    )

    /**
     * Backing insertion-ordered map. Access-order LRU is emulated manually
     * (the JVM-only access-ordered `LinkedHashMap` constructor is unavailable
     * in the common stdlib): a HIT re-inserts the entry to make it the most
     * recently used (last in iteration order), and an INSERT evicts the
     * eldest — `map.keys.first()`, the least recently used — until the size is
     * back within [maxEntries].
     */
    private val map: LinkedHashMap<ProjectionKey, CacheEntry> = LinkedHashMap()

    /**
     * Monitor guarding [map] and [missCount]. A real OS monitor on JVM and
     * Native; a no-op on single-threaded JS/Wasm — exactly the semantics the
     * "thread-safe" contract needs on each target.
     */
    private val lock = SynchronizedObject()

    /** Backing counter incremented on every real cache miss. */
    private var missCount: Int = 0

    /**
     * Number of times the `compute` lambda was actually invoked since
     * construction or the last [resetMisses] call. Test spy: after a
     * single-knob `doc.set` + re-project, this equals the rebuilt-spine
     * length — unchanged siblings produce hits, not misses.
     */
    val misses: Int
        get() = synchronized(lock) { missCount }

    /**
     * Reset [misses] to zero. Call after the warm-up projection and before
     * the post-mutation projection so the asserted count reflects only the
     * incremental pass.
     */
    fun resetMisses() {
        synchronized(lock) { missCount = 0 }
    }

    /**
     * Return the cached `Renderable?` for [key], or invoke [compute], cache
     * its result (including `null`), and return it. Increments [misses] on
     * every real computation. When [maxEntries] is `0`, always computes and
     * always increments [misses]; the result is never stored.
     */
    fun getOrComputeNullable(
        key: ProjectionKey,
        compute: () -> Renderable?,
    ): Renderable? {
        if (maxEntries == 0) {
            synchronized(lock) { missCount++ }
            return compute()
        }
        val existing = synchronized(lock) { touch(key) }
        if (existing != null) return existing.result
        val result = compute()
        synchronized(lock) {
            if (!map.containsKey(key)) {
                missCount++
                map[key] = CacheEntry(result)
                evictEldest()
            }
        }
        return result
    }

    /**
     * Look [key] up and, on a hit, mark it most-recently-used by re-inserting
     * it at the tail of the insertion order — emulating the access-order move
     * the JVM-only access-ordered map did on read. Must be called under [lock].
     */
    private fun touch(key: ProjectionKey): CacheEntry? {
        val entry = map.remove(key) ?: return null
        map[key] = entry
        return entry
    }

    /**
     * Evict the least-recently-used entries — the head of the insertion order
     * — until the size is within [maxEntries]. Must be called under [lock].
     */
    private fun evictEldest() {
        while (map.size > maxEntries) {
            val eldest = map.keys.firstOrNull() ?: break
            map.remove(eldest)
        }
    }

    companion object {
        /**
         * Default bounded-LRU capacity. Sized for a few large documents'
         * node counts; override via the [ProjectionCache] constructor when
         * tuning for shallower or denser document graphs.
         */
        const val DEFAULT_MAX_ENTRIES: Int = 16_384
    }
}

/**
 * Cache key for one `project(node, ∅)` call in [ProjectionCache].
 *
 * Three axes together determine whether a cached result is valid:
 *
 * - [subtree] — the post-cascade node, compared by VALUE equality.
 *   Because every [SvgNode] carries a globally-unique [NodeId], two nodes
 *   are value-equal only when they are the same value at the same structural
 *   position. A `doc.set` produces a new field value → different key → miss.
 *   The deterministic cascade means an unmodified node always produces the
 *   same post-cascade value → hit across document instances that share it.
 *
 * - [defsEpoch] — a document-wide integer that changes whenever any
 *   `<clipPath>`, `<linearGradient>`, or `<radialGradient>` definition
 *   changes (see [computeDefsEpochForDoc]). Guards cross-subtree
 *   dependencies: a referencing subtree stays value-equal when only its
 *   referenced definition changes, so this axis forces a miss in that case.
 *   Over-invalidation (epoch bumps when unrelated defs change) is safe.
 *
 * - [isSlotToken] — the slot-predicate identity, compared by REFERENCE.
 *   Prevents entries being shared across `renderTree()` calls that use
 *   different `isSlot` predicates, which would project the same subtree
 *   into different trees.
 *
 * **Gotcha:** hashing [subtree] is O(subtree size). The cache win
 * materialises only when projection work (clip resolution, gradient lookup,
 * etc.) outweighs hashing cost.
 *
 * @property subtree post-cascade node being projected (value-equality axis).
 * @property defsEpoch document-wide definition version (value axis).
 * @property isSlotToken slot-predicate identity token (reference axis).
 */
internal data class ProjectionKey(
    val subtree: SvgNode,
    val defsEpoch: Int,
    val isSlotToken: Any,
)
