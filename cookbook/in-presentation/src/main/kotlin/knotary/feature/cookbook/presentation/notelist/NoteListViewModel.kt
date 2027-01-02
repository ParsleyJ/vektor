package knotary.feature.cookbook.presentation.notelist

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

public class NoteListViewModel(
    private val scope: CoroutineScope,
) {
    private val state: MutableStateFlow<NoteListUiState> = MutableStateFlow(value = NoteListUiState())

    public val uiState: StateFlow<NoteListUiState> = state.asStateFlow()

    public fun onIntent(intent: NoteListUiIntent) {
        when (intent) {
            is NoteListUiIntent.Refresh -> {
                state.value = NoteListUiState(titles = listOf(element = intent.query))
            }
        }
    }

    public fun close() {
        scope.cancel()
    }
}
