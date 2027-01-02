package knotary.app

/**
 * ### 4.2 Inter-Supermodule Collaboration (`:out-<upstream>`)
 *
 * - **`*Gateway`** (stateless): implements local `:domain` outbound port by calling upstream
 *   `<Upstream>Facade` (exposed by `:shared-<upstream>`) and translating boundary types and
 *   typed errors into local domain contracts.
 */
public data class Note(
    public val id: String,
    public val title: String,
)

public sealed interface NoteLoadError {
    public data class NotFound(
        public val id: String,
    ) : NoteLoadError

    public data class UpstreamUnavailable(
        public val detail: String,
    ) : NoteLoadError
}

public sealed interface NoteLoadResult {
    public data class Loaded(
        public val note: Note,
    ) : NoteLoadResult

    public data class Failed(
        public val error: NoteLoadError,
    ) : NoteLoadResult
}

public interface NotePort {
    public suspend fun load(id: String): NoteLoadResult
}

public data class UpstreamNote(
    public val id: String,
    public val title: String,
)

public sealed interface UpstreamReadResult {
    public data class Found(
        public val note: UpstreamNote,
    ) : UpstreamReadResult

    public data class Unavailable(
        public val detail: String,
    ) : UpstreamReadResult
}

public interface UpstreamNotesFacade {
    public suspend fun read(id: String): UpstreamReadResult
}

public class NoteGateway(
    private val upstream: UpstreamNotesFacade,
) : NotePort {
    override suspend fun load(id: String): NoteLoadResult =
        when (val result = upstream.read(id = id)) {
            is UpstreamReadResult.Found -> {
                NoteLoadResult.Loaded(note = Note(id = result.note.id, title = result.note.title))
            }

            is UpstreamReadResult.Unavailable -> {
                NoteLoadResult.Failed(error = NoteLoadError.UpstreamUnavailable(detail = result.detail))
            }
        }
}
