package com.parsleyj.vektor.scene
import com.parsleyj.vektor.document.InternalVektorApi

/**
 * Opaque identity token for one cache-key axis, such as the asset resolver, the image decoder
 * or the font resolver a projection was made with.
 *
 * Equality compares the wrapped [value]; wrapping the same instance yields equal tokens.
 */
@InternalVektorApi
public data class ProjectionToken(
    public val value: Any,
)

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
