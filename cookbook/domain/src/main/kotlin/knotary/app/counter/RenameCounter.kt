package knotary.app.counter

public class RenameCounter {
    public operator fun invoke(label: String): CounterCommand = CounterCommand.Rename(label = label)
}
