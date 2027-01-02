package knotary.feature.cookbook.presentation.counter

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import org.koin.compose.viewmodel.koinViewModel

@Composable
public fun CounterDestination(modifier: Modifier = Modifier) {
    val viewModel: CounterViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsState()
    CounterScreen(state = state, onIncrement = viewModel::onIncrement, modifier = modifier)
}
