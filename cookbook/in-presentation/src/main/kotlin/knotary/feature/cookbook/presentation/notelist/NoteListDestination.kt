package knotary.feature.cookbook.presentation.notelist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier

/**
 * ### 3.3 Interactive UI (`:in-presentation`, when `packs/compose-ui` is enabled)
 *
 * - **Classes:** `<Name>ViewModel` (owns ephemeral Interaction State, collects domain Flows,
 *   invokes `:domain` use cases), `<Name>UiState` (deeply immutable UI state + intents),
 *   `<Name>Screen` / `<Name>Panel` / `<Name>Sheet` (pure Compose views, given state, or a
 *   ViewModel, and `onIntent`), `<Name>Destination` (the one place that names its ViewModel:
 *   takes it from the object graph, collects `uiState`, hands intents on, and turns one-shot
 *   events from a bounded `Channel` into calls of its navigation callbacks; `:app` only calls
 *   Destinations and never names a ViewModel, `ST-01`). Without DI the feature's root module
 *   builds a factory, and `:app` passes it to the Destination unopened. This recipe applies
 *   without DI: with Koin and AndroidX lifecycle, see recipe 8.
 * - **Navigation:** Never reference sibling features or global `AppRoute`; accept typed exit
 *   callbacks wired by `:app` to `infra-navigation`.
 */
@Composable
public fun NoteListDestination(
    factory: NoteListViewModelFactory,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val viewModel = remember(key1 = factory) { factory.create(scope = scope) }
    val state by viewModel.uiState.collectAsState()
    NoteListScreen(state = state, onIntent = viewModel::onIntent, modifier = modifier)
}
