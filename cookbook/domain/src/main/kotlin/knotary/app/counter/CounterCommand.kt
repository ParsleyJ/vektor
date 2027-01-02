package knotary.app.counter

public sealed interface CounterCommand {
    public data class Increment(
        public val by: Int,
    ) : CounterCommand

    public data class Decrement(
        public val by: Int,
    ) : CounterCommand

    public data class Reset(
        public val to: Int,
    ) : CounterCommand

    public data class Rename(
        public val label: String,
    ) : CounterCommand
}
