package knotary.feature.cookbook.presentation.notelist

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope

@Immutable
public data class NoteListUiState(
    public val titles: List<String> = emptyList(),
)

public sealed interface NoteListUiIntent {
    public data class Refresh(
        public val query: String,
    ) : NoteListUiIntent
}

public fun interface NoteListViewModelFactory {
    public fun create(scope: CoroutineScope): NoteListViewModel
}
