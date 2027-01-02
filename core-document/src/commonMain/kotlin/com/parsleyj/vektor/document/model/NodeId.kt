@file:OptIn(ExperimentalAtomicApi::class)

package com.parsleyj.vektor.document.model

import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.jvm.JvmInline

private val nodeIdCounter = AtomicLong(value = 0L)

/**
 * Opaque internal identity for a node in the VeKTor SVG model.
 *
 * Distinct from SVG's `id=` attribute (which is a string and may be
 * absent or duplicated across documents). A `NodeId` is minted by
 * the model itself and is guaranteed unique within a single process
 * run. Stored as an inline `Long` so identity comparisons and lookups
 * stay allocation-free in hot paths.
 *
 * @property raw the packed identity value; treat as opaque.
 */
@JvmInline
public value class NodeId(
    public val raw: Long,
) {
    /** Mints fresh, process-unique [NodeId]s (see [mint]). */
    public companion object {
        /**
         * Allocate a fresh [NodeId] that has never been minted before.
         *
         * Backed by an atomic counter, so concurrent callers on
         * multi-threaded targets get distinct IDs without coordination.
         * IDs are strictly increasing within a single process run, but
         * the numeric ordering carries no semantic meaning beyond that.
         */
        public fun mint(): NodeId = NodeId(raw = nodeIdCounter.addAndFetch(delta = 1L))
    }
}
