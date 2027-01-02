package knotary.app

import kotlinx.coroutines.flow.Flow

/**
 * ## 4. Outbound Adapter Recipes (`:out-*`, Advisory)
 *
 * ### 4.1 Authoritative Persistence (`:out-data`)
 *
 * - **`*Repository`** (implements `:domain` read/write port): coordinates authoritative
 *   `*DataSource`s + optional evictable `*Cache`, owns `Flow<T>` freshness for observable live
 *   stores (`CT-03`) and `suspend fun` for one-shot non-observable fetches, plus write-through
 *   ordering.
 * - **`*DataSource`** (internal helper): single-technology durable driver (file, SQLite, HTTP,
 *   key-value store) translating narrow external exceptions to typed sealed errors (`CT-02`).
 * - **`*Cache`** (internal helper, optional): strictly evictable derived optimization
 *   implementing `EvictableCache.evictAll()`.
 */
public data class NoteRecord(
    public val id: String,
    public val title: String,
)

public interface EvictableCache {
    public fun evictAll()
}

public interface NoteRepository {
    public fun observeAll(): Flow<List<NoteRecord>>

    public suspend fun find(id: String): NoteRecord?

    public suspend fun save(note: NoteRecord)
}
