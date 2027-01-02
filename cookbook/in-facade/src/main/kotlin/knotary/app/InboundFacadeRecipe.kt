package knotary.app

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * ## 3. Inbound Adapter Recipes (`:in-*`, Advisory)
 *
 * ### 3.1 Inter-Supermodule Boundary (`:in-facade`)
 *
 * - **Classes:** Public interface `<Capability>Facade` (returns typed result/error or `Flow`;
 *   exposes zero third-party types and zero raw mutable arrays per `BP-01`/`BP-02`) +
 *   `internal class Default<Capability>Facade` (`BP-04`) delegating to `:domain` use cases.
 * - **Supermodule root `:X`:** Declares `api(project(":X:in-facade"))` and `implementation(...)`
 *   on `:X:domain` and `:X:out-*`.
 * - **The same type on both sides (`SM-05`):** `:domain` and `:in-facade` each have their own,
 *   and the root module converts. A new error in `:domain` then stops the build at the `when`,
 *   not at the callers, and somebody decides what they get to see. This sample has
 *   `SaveNoteError` and `NotesFacadeError`, and `mapSaveError` converts one into the other.
 */
public sealed interface SaveNoteError {
    public data object EmptyTitle : SaveNoteError

    public data class PersistenceFailed(
        public val detail: String,
    ) : SaveNoteError
}

public sealed interface NotesFacadeError {
    public data object EmptyTitle : NotesFacadeError

    public data class StorageUnavailable(
        public val detail: String,
    ) : NotesFacadeError
}

/** What [NotesFacade.save] returns: saved, or the error that kept the note from being saved (`K-06`). */
public sealed interface SaveResult {
    public data object Saved : SaveResult

    public data class Failed(
        public val error: NotesFacadeError,
    ) : SaveResult
}

public interface NotesFacade {
    public fun observeTitles(): Flow<List<String>>

    public fun save(title: String): SaveResult
}

internal fun mapSaveError(error: SaveNoteError): NotesFacadeError =
    when (error) {
        is SaveNoteError.EmptyTitle -> NotesFacadeError.EmptyTitle
        is SaveNoteError.PersistenceFailed -> NotesFacadeError.StorageUnavailable(detail = error.detail)
    }

internal class DefaultNotesFacade(
    private val saveNote: (String) -> SaveNoteError?,
) : NotesFacade {
    override fun observeTitles(): Flow<List<String>> = flowOf(value = emptyList())

    override fun save(title: String): SaveResult {
        val error = saveNote(title)
        return if (error == null) {
            SaveResult.Saved
        } else {
            SaveResult.Failed(error = mapSaveError(error = error))
        }
    }
}
