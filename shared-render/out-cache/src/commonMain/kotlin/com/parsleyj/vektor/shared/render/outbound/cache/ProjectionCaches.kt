package com.parsleyj.vektor.shared.render.outbound.cache

import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.ProjectionCacheBudget
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Consumer-owned projection cache with two tiers over one shared byte budget: a bounded LRU
 * document tier ([documents]) and the projection pipeline's subtree memo.
 */
public class RenderProjectionCache(
    maxBytes: Long,
    maxDocuments: Int,
    maxSubtrees: Int,
) : ProjectionCache {
    private val budget: SharedProjectionBudget = SharedProjectionBudget(maxBytes = maxBytes)
    private val memo: Any =
        ProjectAssembly.createSubtreeMemo(
            maxEntries = maxSubtrees,
            maxBytes = maxBytes,
            budget = budget,
        )
    /** The whole-document projection tier. */
    public val documents: InMemoryDocumentProjectionCache =
        InMemoryDocumentProjectionCache(maxEntries = maxDocuments, maxBytes = maxBytes, budget = budget)

    /** Bytes retained by both tiers together. */
    public val retainedBytes: Long
        get() = budget.retainedBytes

    override fun subtreeMemo(): Any = memo
}

internal class SharedProjectionBudget(
    private val maxBytes: Long,
) : ProjectionCacheBudget {
    private class RegisteredEvictor(
        val oldestUse: () -> Long,
        val evict: () -> Boolean,
    )

    private val lock = SynchronizedObject()
    private val evictors = mutableListOf<RegisteredEvictor>()
    private var bytes: Long = 0
    private var use: Long = 0
    public val retainedBytes: Long
        get() = locked { bytes }

    override fun <T> locked(action: () -> T): T = synchronized(lock = lock, block = action)

    override fun register(
        oldestUse: () -> Long,
        evict: () -> Boolean,
    ) {
        locked { evictors.add(element = RegisteredEvictor(oldestUse = oldestUse, evict = evict)) }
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
