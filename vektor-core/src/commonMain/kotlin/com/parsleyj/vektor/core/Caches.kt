package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.projection.internal.domain.SubtreeMemo

/**
 * Consumer-owned projection storage. Instances come from the render module's `projectionCache()` factory;
 * implementations elsewhere are not accepted.
 */
public interface ProjectionCache {
    /** Opaque handle used by the projection pipeline. */
    @InternalVektorApi
    public fun subtreeMemo(): Any
}

/**
 * Consumer-owned text measurement storage. Instances come from the render module's `textMeasureCache()`
 * factory; implementations elsewhere are not accepted.
 */
public interface TextMeasureCache

/** Creates the opaque subtree memo used by a projection cache implementation. */
@InternalVektorApi
public fun createSubtreeMemo(
    maxEntries: Int,
    maxBytes: Long,
    budget: ProjectionCacheBudget,
): Any = SubtreeMemo(maxEntries = maxEntries, maxBytes = maxBytes, budget = budget)

/** Coordination contract for the two projection-cache tiers. */
@InternalVektorApi
public interface ProjectionCacheBudget {
    /** Runs an operation under the shared cache lock. */
    public fun <T> locked(action: () -> T): T

    /** Registers a tier's oldest-entry timestamp and eviction operation. */
    public fun register(
        oldestUse: () -> Long,
        evict: () -> Boolean,
    )

    /** Accounts for a change in retained bytes and evicts until within budget. */
    public fun changed(bytes: Long)

    /** Returns the next use stamp for cross-tier least-recently-used eviction. Called under [locked]. */
    public fun nextUse(): Long
}
