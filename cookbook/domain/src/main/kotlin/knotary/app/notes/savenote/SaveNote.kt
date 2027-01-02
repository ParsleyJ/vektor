package knotary.app.notes.savenote

import knotary.app.notes.NoteRecord
import knotary.app.notes.NotesRepository

public class SaveNote(
    private val repository: NotesRepository,
) {
    public operator fun invoke(request: SaveNoteRequest): NoteRecord {
        val note = NoteRecord(id = request.id, title = request.title)
        repository.put(note = note)
        return note
    }
}
