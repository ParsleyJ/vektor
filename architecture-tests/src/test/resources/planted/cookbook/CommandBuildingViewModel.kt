package knotary.feature.cookbook.presentation.counter

import androidx.lifecycle.ViewModel

public sealed interface CounterCommand {
    public data class Increment(public val by: Int) : CounterCommand
}

/** Counterexample: a ViewModel builds a sealed command subtype itself instead of calling its use case. */
public class CommandBuildingViewModel : ViewModel() {
    public fun onIncrement() {
        val command: CounterCommand = CounterCommand.Increment(by = 1)
        send(command = command)
    }

    private fun send(command: CounterCommand) {
        command.hashCode()
    }
}
