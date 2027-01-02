package knotary.app.notes.loadnote

public sealed interface LoadNoteError {
    public data class NotFound(
        public val id: String,
    ) : LoadNoteError

    public data class StorageUnavailable(
        public val detail: String,
    ) : LoadNoteError
}
