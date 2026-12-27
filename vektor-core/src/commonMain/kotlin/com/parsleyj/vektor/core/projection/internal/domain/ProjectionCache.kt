package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.projection.Renderable
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Memoizes per-subtree projection results so unchanged subtrees — those
 * structurally shared after a `doc.set` — skip re-projection entirely.
 *
 * Keys on [ProjectionKey] (post-cascade subtree value + definition epoch +
 * viewport-cull bucket + parent CTM when the walk reads it + nearest viewport + root viewBox)
 * → the `Renderable?` that subtree produces.
 *
 * **Invariant:** an entry is reused only when every input its result
 * depends on is equal. The subtree carries its own state (post-cascade, so
 * inherited style too); the other axes carry the state that lives outside
 * it: referenced definitions, the cull bucket, the accumulated parent CTM,
 * the nearest viewport and the root viewBox. A single instance survives across `renderTree()` calls;
 * different `SvgDocument` instances sharing subtrees reuse each other's
 * entries — the structural-sharing win the immutable model depends on.
 *
 * Sibling cache: the render module's `DocumentProjectionCache` memoizes the
 * whole-document projection and is keyed by document REFERENCE identity;
 * this one is per-subtree and value-keyed.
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
 * - A new projection input read from outside the subtree (an ancestor, the
 *   root, another element) needs its own key axis, or the cache serves a
 *   stale result when only that input changes.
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
    internal val misses: Int
        get() = synchronized(lock) { missCount }

    /**
     * Reset [misses] to zero. Call after the warm-up projection and before
     * the post-mutation projection so the asserted count reflects only the
     * incremental pass.
     */
    internal fun resetMisses() {
        synchronized(lock) { missCount = 0 }
    }

    /**
     * Return the cached `Renderable?` for [key], or invoke [compute], cache
     * its result (including `null`), and return it. Increments [misses] on
     * every real computation. When [maxEntries] is `0`, always computes and
     * always increments [misses]; the result is never stored.
     */
    internal fun getOrComputeNullable(
        key: ProjectionKey,
        compute: () -> Renderable?,
    ): Renderable? {
        if (maxEntries == 0) {
            synchronized(lock) { missCount++ }
            return compute()
        }
        val existing = synchronized(lock) { touch(key) }
        if (existing != null) {
            return existing.result
        }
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

    internal companion object {
        /**
         * Default bounded-LRU capacity. Sized for a few large documents'
         * node counts; override via the [ProjectionCache] constructor when
         * tuning for shallower or denser document graphs.
         */
        internal const val DEFAULT_MAX_ENTRIES: Int = 16_384
    }
}

/**
 * Cache key for one `project(node, ∅)` call in [ProjectionCache].
 *
 * Six axes together determine whether a cached result is valid:
 *
 * - [subtree] — the post-cascade node, compared by VALUE equality.
 *   A `doc.set` produces a new field value → different key → miss.
 *   An unmodified node always produces the same post-cascade value → hit
 *   across document instances that share it.
 *
 * - [defsEpoch] — a document-wide integer that changes whenever any
 *   `<clipPath>`, `<linearGradient>`, or `<radialGradient>` definition
 *   changes (see [computeDefsEpochForDoc]). Ensures a referencing subtree
 *   that stays value-equal misses when only its referenced definition
 *   changed. Over-invalidation (epoch bumps for unrelated defs) is safe.
 *
 * - [viewportBucket] — the viewport-cull bucket, compared by VALUE.
 *   [ViewportBucket.None] for the no-cull path (a stable constant, so the key shape is
 *   identical to the pre-culling one and the incremental-projection tests are unaffected);
 *   a value-equal [ViewportBucket.Cell] for the cull path, so a subtree culled to `null`
 *   against one bucket is recomputed under a different bucket — never served a stale culled `null`.
 *   The bucket is a coarse, outward-rounded superset of the raw viewport
 *   (`bucket ⊇ viewport`): small pans preserve the incremental win;
 *   a node visible in the real viewport is never wrongly culled.
 *
 * - [parentCtm] — the accumulated parent CTM the subtree is projected
 *   under, or `null` when the walk reads no parent CTM
 *   ([ProjectionContext.readsParentCtm]). Two inputs read it: the cull test
 *   under a [ViewportBucket.Cell], and the `vector-effect:
 *   non-scaling-stroke` width, which divides by `√|det(parentCtm)|`. Every
 *   descendant's parent CTM is this one composed with value-equal node
 *   transforms, so this one matrix covers the whole subtree. When neither
 *   input applies the axis is `null` and an ancestor transform edit still
 *   reuses unchanged descendants.
 *
 * - [viewport] — the size of the nearest viewport around [subtree], which the
 *   percentages of a `transform-origin` measure. It belongs to an ancestor, so
 *   an edit of it leaves [subtree] value-equal.
 *
 * - [rootViewBox] — the root `<svg>` viewBox, the reference box for marker
 *   lengths and filter regions anywhere in the tree. A root viewBox edit
 *   leaves descendants value-equal, so it needs its own axis.
 *
 * **Float equality:** [parentCtm], [viewport] and [rootViewBox] compare by data-class
 * equality on their `Float` fields (`Float.compare`, so `NaN == NaN` and
 * `-0f != 0f`). Equal keys hold the exact operands the projection consumes,
 * so a hit always replays the same arithmetic: no false hit. Values that are
 * numerically equal but differ in sign of zero only cost a miss.
 *
 * **Gotcha:** hashing [subtree] is O(subtree size). The cache win
 * materialises only when projection work (clip resolution, gradient lookup,
 * etc.) outweighs hashing cost.
 *
 * @property subtree post-cascade node being projected (value-equality axis).
 * @property defsEpoch document-wide definition version (value axis).
 * @property viewportBucket viewport-cull bucket (value axis);
 *   defaults to [ViewportBucket.None] so construction sites predating the
 *   cull stay on the no-cull path unchanged.
 * @property parentCtm accumulated parent CTM when the walk reads it, else `null` (value axis).
 * @property viewport nearest viewport around [subtree], `null` when the document states none (value axis).
 * @property rootViewBox root `<svg>` viewBox, `null` when none is declared (value axis).
 */
internal data class ProjectionKey(
    val subtree: SvgNode,
    val defsEpoch: Int,
    val viewportBucket: ViewportBucket = ViewportBucket.None,
    val parentCtm: Affine?,
    val viewport: Size?,
    val rootViewBox: Rect?,
)

/**
 * The viewport-cull axis of [ProjectionKey].
 *
 * A closed sum of two cull states:
 * - [None] — no viewport supplied; culling is off. A stable constant, so a
 *   no-cull key is value-identical to a pre-culling key and the per-subtree memo
 *   behaves exactly as it did before this axis existed.
 * - [Cell] — a viewport is active; carries the coarse, outward-rounded
 *   bucket rectangle (a superset of the raw viewport) that the cull test
 *   runs against. Two raw viewports that quantise to the same [Cell] share
 *   cache entries; a meaningfully different viewport produces a different
 *   [Cell] → different key → recompute.
 *
 * **Invariant:** a [Cell]'s [Cell.rect] always contains the raw viewport it
 * was derived from (`bucket.rect ⊇ viewport`). This ensures the cull can
 * only over-include, never wrongly drop a node that is visible in the real
 * viewport.
 *
 * Modelled as a `sealed interface` so the cull dispatch is an exhaustive
 * `when` with no `else`: a future bucket variant breaks every branch site at
 * compile time rather than silently falling through.
 */
internal sealed interface ViewportBucket {
    /** No-cull sentinel: culling is off; this walk's cache key has the pre-culling shape. */
    public data object None : ViewportBucket

    /**
     * Active cull bucket: [rect] is the coarse, outward-rounded superset of
     * the raw viewport in user/viewBox space. It is BOTH the [ProjectionKey]
     * axis value AND the operand the cull intersect test must use — the
     * key ⟺ cull-decision mapping is a function (no two raw viewports in the
     * same bucket can produce different cull outcomes under the same key).
     *
     * **Contract:** `rect ⊇ raw viewport` — the bucket can only over-include,
     * never exclude a node that is actually visible.
     *
     * @property rect bucket rectangle (outward-rounded superset of the raw viewport).
     */
    public data class Cell(
        val rect: Rect,
    ) : ViewportBucket
}
