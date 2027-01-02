package knotary.feature.cookbook.presentation.counter

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
public fun CounterScreen(
    state: CounterUiState,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        BasicText(text = state.label)
        BasicText(text = "Count: ${state.count}")
        BasicText(text = "Increment", modifier = Modifier.clickable { onIncrement() })
    }
}
