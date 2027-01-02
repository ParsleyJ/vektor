package knotary.feature.cookbook.presentation.notelist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
public fun NoteListScreen(
    state: NoteListUiState,
    onIntent: (NoteListUiIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        for (title in state.titles) {
            BasicText(
                text = title,
                modifier = Modifier.clickable { onIntent(NoteListUiIntent.Refresh(query = title)) },
            )
        }
    }
}
