package knotary.feature.cookbook.presentation.counter

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * ## 8. AndroidX ViewModels and Destinations
 *
 * Applies to projects that use Koin with AndroidX lifecycle; without DI, see recipe 3.3.
 *
 * - In this sample, `CounterViewModel` extends `androidx.lifecycle.ViewModel` and works on
 *   `viewModelScope`; a scope a ViewModel opens itself and never cancels is `CT-09`'s harm.
 * - **The ViewModel never builds a command.** Each user action calls its own use case
 *   (`renameItem(id, name)`), and the use case in `:domain` builds the command. Here
 *   `CounterActions` holds the counter's use cases and returns their `CounterCommand`s.
 * - **When a ViewModel needs more use cases than K-18's `LongParameterList` allows in a
 *   constructor**, group them into collaborator classes in the same `:in-presentation`, one per
 *   group of related actions (`ItemActions(rename, move, delete)`), each holding a few use cases;
 *   the ViewModel takes the collaborators. This sample shows one collaborator, `CounterActions`.
 * - **Work that outlives the screen** goes to an injected app-lifetime scope (`UI-05`): the
 *   holder that lives as long as that scope owns the state and the `Job`, and the ViewModel
 *   observes it.
 * - In this sample, `CounterDestination` is a `@Composable` that gets its ViewModel with
 *   `koinViewModel()` and shows the screen.
 * - **Only Destinations call `koinViewModel()`** (`LP-06`). Screens take a ViewModel or state,
 *   so they stay testable.
 */
public class CounterViewModel(
    private val worker: CounterWorker,
    private val actions: CounterActions,
) : ViewModel() {
    public val uiState: StateFlow<CounterUiState> = worker.uiState

    public fun onIncrement() {
        viewModelScope.launch {
            worker.apply(command = actions.increment(by = 1))
        }
    }

    public fun onDecrement() {
        viewModelScope.launch {
            worker.apply(command = actions.decrement(by = 1))
        }
    }

    public fun onReset() {
        viewModelScope.launch {
            worker.apply(command = actions.reset(to = 0))
        }
    }

    public fun onRename(label: String) {
        viewModelScope.launch {
            worker.apply(command = actions.rename(label = label))
        }
    }

    public fun onStartLongWork() {
        worker.startLongWork()
    }
}
