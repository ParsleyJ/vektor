package knotary.app.counter

public class ResetCounter {
    public operator fun invoke(to: Int): CounterCommand = CounterCommand.Reset(to = to)
}
