package knotary.app

public interface NoteRepository {
    public fun all(): List<String>
}

internal class SqlNoteRepository(
    private val database: String,
) : NoteRepository {
    override fun all(): List<String> = listOf(element = database)
}
