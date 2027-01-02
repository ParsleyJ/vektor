package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.ProjectionCacheBudget
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

internal class RenderProjectionCache(
    maxBytes: Long,
    maxDocuments: Int,
    maxSubtrees: Int,
) : ProjectionCache {
    internal val budget: SharedProjectionBudget = SharedProjectionBudget(maxBytes = maxBytes)
    private val memo: Any =
        ProjectAssembly.createSubtreeMemo(
            maxEntries = maxSubtrees,
            maxBytes = maxBytes,
            budget = budget,
        )
    internal val documents: InMemoryDocumentProjectionCache =
        InMemoryDocumentProjectionCache(maxEntries = maxDocuments, maxBytes = maxBytes, budget = budget)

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
    internal val retainedBytes: Long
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
