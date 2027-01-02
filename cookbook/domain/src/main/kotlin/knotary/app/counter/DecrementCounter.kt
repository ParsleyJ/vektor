package knotary.app.counter

public class DecrementCounter {
    public operator fun invoke(by: Int): CounterCommand = CounterCommand.Decrement(by = by)
}
