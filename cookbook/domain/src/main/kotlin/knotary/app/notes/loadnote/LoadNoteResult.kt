package knotary.app.notes.loadnote

import knotary.app.notes.NoteRecord

/** What [LoadNote] returns: the note it found, or the error that kept it from returning one. */
public sealed interface LoadNoteResult {
    public data class Found(
        public val note: NoteRecord,
    ) : LoadNoteResult

    public data class Failed(
        public val error: LoadNoteError,
    ) : LoadNoteResult
}
