package knotary.app.notes.loadnote

import knotary.app.notes.NotesRepository

/**
 * ## 6. Entry-Point Package Layout (`FP-02`, `FP-04`)
 *
 * Inside any module with several entry points, each one lives in its own subpackage with its
 * exclusive collaborators (depth ≤ 2). What several share moves to the module's root package or,
 * when there is a lot of it, to foundation packages named in the `knotary { }` block of the root
 * `build.gradle.kts` (`foundation(...)`). The package that picks the right entry point for its
 * caller, if there is one, is the module's front door and is named there too:
 *
 * ```text
 * shared-notes/domain/src/commonMain/kotlin/knotary/shared/notes/domain/
 * ├── NotesRepository.kt              # shared outbound port used by ≥2 entry-point subpackages
 * ├── NoteRecord.kt                   # shared domain type
 * ├── loadnote/
 * │   ├── LoadNote.kt                 # stateless use case (operator fun invoke)
 * │   ├── LoadNoteResult.kt           # sealed result: found, or the error (K-06)
 * │   └── LoadNoteError.kt            # error used exclusively by LoadNote
 * └── savenote/
 *     ├── SaveNote.kt                 # stateless use case (operator fun invoke)
 *     ├── SaveNoteRequest.kt          # input model used exclusively by SaveNote
 *     └── SaveNoteError.kt            # error used exclusively by SaveNote
 * ```
 */
public class LoadNote(
    private val repository: NotesRepository,
) {
    public operator fun invoke(id: String): LoadNoteResult =
        repository.find(id = id)?.let { note -> LoadNoteResult.Found(note = note) }
            ?: LoadNoteResult.Failed(error = LoadNoteError.NotFound(id = id))
}
