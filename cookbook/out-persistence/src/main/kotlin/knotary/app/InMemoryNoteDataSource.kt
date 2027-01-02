package knotary.app

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

internal class InMemoryNoteDataSource {
    private val state: MutableStateFlow<Map<String, NoteRecord>> = MutableStateFlow(value = emptyMap())

    public fun observeAll(): Flow<List<NoteRecord>> = state.map { notes -> notes.values.toList() }

    public fun find(id: String): NoteRecord? = state.value[id]

    public fun upsert(note: NoteRecord) {
        state.update { notes -> notes + (note.id to note) }
    }
}
