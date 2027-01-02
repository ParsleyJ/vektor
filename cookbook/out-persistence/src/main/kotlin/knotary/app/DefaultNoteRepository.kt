package knotary.app

import kotlinx.coroutines.flow.Flow

internal class DefaultNoteRepository(
    private val dataSource: InMemoryNoteDataSource,
    private val cache: NotesSnapshotCache,
) : NoteRepository {
    override fun observeAll(): Flow<List<NoteRecord>> = dataSource.observeAll()

    override suspend fun find(id: String): NoteRecord? =
        cache.get(id = id) ?: dataSource.find(id = id)?.also { note -> cache.put(note = note) }

    override suspend fun save(note: NoteRecord) {
        dataSource.upsert(note = note)
        cache.put(note = note)
    }
}
