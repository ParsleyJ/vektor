package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.scene.ProjectionCacheBudget
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.sizeInBytes
import com.parsleyj.vektor.scene.projection.Renderable
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import com.parsleyj.vektor.document.InternalVektorApi

/**
 * Memoizes per-subtree projection results so unchanged subtrees — those
 * structurally shared after a `doc.set` — skip re-projection entirely.
 *
 * Keys on [ProjectionKey] (post-cascade subtree value + definition epoch +
 * viewport-cull bucket + parent CTM when the walk reads it + nearest viewport)
 * → the `Renderable?` that subtree produces.
 *
 * **Invariant:** an entry is reused only when every input its result
 * depends on is equal. The subtree carries its own state (post-cascade, so
 * inherited style too); the other axes carry the state that lives outside
 * it: referenced definitions, the cull bucket, the accumulated parent CTM
 * and the nearest viewport. A single instance survives across `renderTree()` calls;
 * different `SvgDocument` instances sharing subtrees reuse each other's
 * entries — the structural-sharing win the immutable model depends on.
 *
 * Sibling cache: the render module's `DocumentProjectionCache` memoizes the
 * whole-document projection and is keyed by document REFERENCE identity;
 * this one is per-subtree and value-keyed.
 *
 * **Behaviour:**
 * - Bounded LRU: evicts the least-recently-used entries above [maxEntries]
 *   or [maxBytes], bounding memory across many `doc.set` mutations.
 * - Keeps the issues of a part with its projection, so a projection gives all
 *   its issues, whether a part was computed for it or not.
 * - Keeps no picture: the walk does not ask for a part that holds one
 *   ([PictureParts]).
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
 * - Correctness depends on [ProjectionKey.defsEpoch] changing whenever a node
 *   that the subtree refers to by id changes, even when the subtree's own value
 *   is stable. A new kind of reference must be added to [computeDefsEpochForDoc].
 * - A new projection input read from outside the subtree (an ancestor, the
 *   root, another element) needs its own key axis, or the cache serves a
 *   stale result when only that input changes.
 *
 * @property maxEntries bounded-LRU capacity; `0` disables caching.
 * @property maxBytes how much the parts and definitions in the keys may take together, as [sizeInBytes] counts them.
 */
internal typealias ProjectionCache = SubtreeMemo

@InternalVektorApi
public class SubtreeMemo(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val budget: ProjectionCacheBudget? = null,
) {
    /**
     * Distinguishes "cached null result" from "key absent" in the backing map.
     */
    private class CacheEntry(
        val key: ProjectionKey,
        val result: Renderable?,
        val issues: List<WalkIssue>,
        val part: KeptPart,
    ) {
        var lastUse: Long = 0L
    }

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

    /** What the entries of [map] take together; guarded by [lock]. */
    private var keptBytes: Long = 0L

    init {
        budget?.register(oldestUse = ::oldestUse, evict = ::evictOldest)
    }

    /**
     * Number of times the `compute` lambda was actually invoked since
     * construction or the last [resetMisses] call. Test spy: after a
     * single-knob `doc.set` + re-project, this equals the rebuilt-spine
     * length — unchanged siblings produce hits, not misses.
     */
    internal val misses: Int
        get() = locked { missCount }

    /**
     * Reset [misses] to zero. Call after the warm-up projection and before
     * the post-mutation projection so the asserted count reflects only the
     * incremental pass.
     */
    internal fun resetMisses() {
        locked { missCount = 0 }
    }

    /**
     * Return the cached `Renderable?` for [key], or invoke [compute], cache
     * its result (including `null`), and return it. Increments [misses] on
     * every real computation. When [maxEntries] is `0`, always computes and
     * always increments [misses]; the result is never stored.
     *
     * What [compute] reports to [issues] is kept too, and reported there again
     * with every result that comes from the cache.
     */
    internal fun getOrComputeNullable(
        key: ProjectionKey,
        issues: WalkIssues,
        compute: () -> Renderable?,
    ): Renderable? {
        if (maxEntries == 0 || maxBytes == 0L) {
            locked { missCount++ }
            return compute()
        }
        val existing = locked { touch(key = key) }
        if (existing != null) {
            existing.issues.forEach(action = issues::report)
            return existing.result
        }
        val issuesBefore = issues.count
        val partsBefore = issues.partCount
        val result = compute()
        val ownIssues = issues.after(count = issuesBefore)
        // No part with a picture comes here (see PictureParts).
        val bytes = key.subtree.sizeInBytes(pictureBytes = { 0L }) + ownIssues.sumOf { it.issue.sizeInBytes() }
        val part = KeptPart(size = bytes)
        locked {
            if (!map.containsKey(key)) {
                missCount++
                keep(
                    entry = CacheEntry(key = key, result = result, issues = ownIssues, part = part),
                    inside = issues.partsAfter(count = partsBefore),
                )
                if (part.isKept) {
                    issues.stored(part = part, count = partsBefore)
                }
            }
        }
        return result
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
        map.remove(eldest)?.let(block = ::release)
        budget?.changed(bytes = keptBytes - before)
        return true
    }

    /**
     * Look [key] up and, on a hit, mark it most-recently-used by re-inserting
     * it at the tail of the insertion order — emulating the access-order move
     * the JVM-only access-ordered map did on read. The entry stays under its own
     * key: an equal one holds another copy of the part, which [KeptPart] doesn't
     * count. Must be called under [lock].
     */
    private fun touch(key: ProjectionKey): CacheEntry? {
        val entry = map.remove(key) ?: return null
        entry.lastUse = nextUse()
        map[entry.key] = entry
        return entry
    }

    /**
     * Store [entry], then evict the least-recently-used entries — the head of
     * the insertion order — until both limits hold. An entry larger than
     * [maxBytes] is not stored: it would push out all others and then itself.
     * It counts without the parts [inside] it that this walk stored. The
     * definitions count once for each walk that has entries: they are a part of
     * the root, but that is not here when it holds a picture.
     * Must be called under [lock], for a key that is absent.
     */
    private fun keep(
        entry: CacheEntry,
        inside: List<KeptPart>,
    ) {
        val before = keptBytes
        val epoch = entry.key.defsEpoch
        if (entry.part.size + epoch.size > maxBytes) {
            return
        }
        map[entry.key] = entry
        entry.lastUse = nextUse()
        keptBytes += entry.part.keepAround(inside = inside)
        if (epoch.entries++ == 0) {
            keptBytes += epoch.size
        }
        while (map.size > maxEntries || keptBytes > maxBytes) {
            val eldest = map.keys.firstOrNull() ?: break
            map.remove(eldest)?.let(block = ::release)
        }
        budget?.changed(bytes = keptBytes - before)
    }

    /** Take [evicted] off [keptBytes]. Must be called under [lock], after its removal. */
    private fun release(evicted: CacheEntry) {
        val epoch = evicted.key.defsEpoch
        keptBytes -= evicted.part.drop()
        if (--epoch.entries == 0) {
            keptBytes -= epoch.size
        }
    }

    internal companion object {
        /**
         * Default bounded-LRU capacity. Sized for a few large documents'
         * node counts; override via the [ProjectionCache] constructor when
         * tuning for shallower or denser document graphs.
         */
        internal const val DEFAULT_MAX_ENTRIES: Int = 16_384

        /**
         * 64 MB. An edited document leaves the old version of its root behind, and that
         * holds the whole old document: about 100 versions of one with a thousand
         * elements fit.
         */
        internal const val DEFAULT_MAX_BYTES: Long = 64L * 1024L * 1024L
    }
}

/**
 * What one entry of a [ProjectionCache] counts for. All of it is guarded by the lock of the cache.
 *
 * The cascade copies the elements for every walk, and the parts of one walk share that copy: a group holds
 * the parts inside it. So the bytes of a part count for its own entry, and once that is gone for the nearest
 * kept group around it. A part that an earlier walk stored is another copy.
 *
 * @property size how many bytes the part takes with all that is inside it.
 */
internal class KeptPart(
    internal val size: Long,
) {
    internal var isKept: Boolean = false
        private set
    private var counted: Long = 0L
    private var holder: KeptPart? = null

    /** Keep this part, the holder of those [inside] it from now on; returns how many bytes it adds. */
    internal fun keepAround(inside: List<KeptPart>): Long {
        counted = size
        for (part in inside) {
            if (part.isKept) {
                part.holder = this
                counted -= part.size
            }
        }
        val around = keptHolder()
        isKept = true
        if (around != null) {
            around.counted -= counted
            return 0L
        }
        return counted
    }

    /** Drop this part; returns how many bytes that frees. */
    internal fun drop(): Long {
        val around = keptHolder()
        isKept = false
        if (around != null) {
            around.counted += counted
            return 0L
        }
        return counted
    }

    private fun keptHolder(): KeptPart? {
        var around = holder
        while (around != null && !around.isKept) {
            around = around.holder
        }
        return around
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
 * - [defsEpoch] — every node that the projection of another node may read by
 *   id (see [computeDefsEpochForDoc]), compared by VALUE, not by its hash.
 *   Ensures a referencing subtree that stays value-equal misses when only a
 *   node it refers to changed. Over-invalidation (a change of an unrelated
 *   definition) is safe.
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
 *   percentages of a `transform-origin`, a filter region, a `textLength` and a
 *   `view-box` clip shape measure. It belongs to an ancestor, so an edit of it
 *   leaves [subtree] value-equal.
 *
 * **Float equality:** [parentCtm] and [viewport] compare by data-class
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
 * @property defsEpoch the nodes of the document that others may read by id (value axis).
 * @property viewportBucket viewport-cull bucket (value axis);
 *   defaults to [ViewportBucket.None] so construction sites predating the
 *   cull stay on the no-cull path unchanged.
 * @property parentCtm accumulated parent CTM when the walk reads it, else `null` (value axis).
 * @property viewport nearest viewport around [subtree], `null` when the document states none (value axis).
 */
internal data class ProjectionKey(
    val subtree: SvgNode,
    val defsEpoch: DefsEpoch,
    val viewportBucket: ViewportBucket = ViewportBucket.None,
    val parentCtm: Affine?,
    val viewport: Size?,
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
