package knotary.app.counter

public class IncrementCounter {
    public operator fun invoke(by: Int): CounterCommand = CounterCommand.Increment(by = by)
}
