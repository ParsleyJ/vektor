package knotary.app.notes.savenote

public sealed interface SaveNoteError {
    public data class EmptyTitle(
        public val id: String,
    ) : SaveNoteError

    public data class StorageUnavailable(
        public val detail: String,
    ) : SaveNoteError
}
