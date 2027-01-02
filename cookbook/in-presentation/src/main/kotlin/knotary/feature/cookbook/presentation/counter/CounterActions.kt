package knotary.feature.cookbook.presentation.counter

import knotary.app.counter.CounterCommand
import knotary.app.counter.DecrementCounter
import knotary.app.counter.IncrementCounter
import knotary.app.counter.RenameCounter
import knotary.app.counter.ResetCounter

/** Groups the counter's use cases so the ViewModel's constructor stays within K-18's limit. */
public class CounterActions(
    private val incrementCounter: IncrementCounter,
    private val decrementCounter: DecrementCounter,
    private val resetCounter: ResetCounter,
    private val renameCounter: RenameCounter,
) {
    public fun increment(by: Int): CounterCommand = incrementCounter(by = by)

    public fun decrement(by: Int): CounterCommand = decrementCounter(by = by)

    public fun reset(to: Int): CounterCommand = resetCounter(to = to)

    public fun rename(label: String): CounterCommand = renameCounter(label = label)
}
