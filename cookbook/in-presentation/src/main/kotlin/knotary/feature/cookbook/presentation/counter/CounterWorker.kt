package knotary.feature.cookbook.presentation.counter

import knotary.app.counter.CounterCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** App-lifetime holder: its state and `Job` belong to the injected scope, not to a ViewModel. */
public class CounterWorker(
    private val appScope: CoroutineScope,
) {
    private val state: CounterState = CounterState()
    private var job: Job = Job()

    public val uiState: StateFlow<CounterUiState> = state.uiState

    public fun increment() {
        state.increment(by = 1)
    }

    public fun apply(command: CounterCommand) {
        when (command) {
            is CounterCommand.Increment -> state.increment(by = command.by)
            is CounterCommand.Decrement -> state.increment(by = -command.by)
            is CounterCommand.Reset -> state.reset(to = command.to)
            is CounterCommand.Rename -> state.rename(label = command.label)
        }
    }

    public fun startLongWork() {
        job.cancel()
        job = appScope.launch { increment() }
    }

    private class CounterState {
        private val state: MutableStateFlow<CounterUiState> = MutableStateFlow(value = CounterUiState())

        public val uiState: StateFlow<CounterUiState> = state.asStateFlow()

        public fun increment(by: Int) {
            state.update { current -> current.copy(count = current.count + by) }
        }

        public fun reset(to: Int) {
            state.update { current -> current.copy(count = to) }
        }

        public fun rename(label: String) {
            state.update { current -> current.copy(label = label) }
        }
    }
}
