package knotary.app.notes

public data class NoteRecord(
    public val id: String,
    public val title: String,
)

public interface NotesRepository {
    public fun find(id: String): NoteRecord?

    public fun put(note: NoteRecord)
}
