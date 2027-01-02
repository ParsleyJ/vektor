package knotary.app

internal class NotesSnapshotCache : EvictableCache {
    private val entries: MutableMap<String, NoteRecord> = mutableMapOf()

    public fun get(id: String): NoteRecord? = entries[id]

    public fun put(note: NoteRecord) {
        entries[note.id] = note
    }

    override fun evictAll() {
        entries.clear()
    }
}
