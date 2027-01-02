package knotary.app

/**
 * ### 4.4 Business Events vs Operational Telemetry
 *
 * - **`*Tracker`** (`:out-tracking` → `shared-tracking`): records domain-significant business
 *   events decided by `:domain`.
 * - **`*Sink`** (inside `infra-logging` / `infra-metrics`): writes operational logs/traces/metrics;
 *   never imported by `:domain`.
 */
public data class NoteSaved(
    public val id: String,
)

public interface NoteTracker {
    public fun track(event: NoteSaved)
}

public interface LogSink {
    public fun write(
        tag: String,
        message: String,
    )
}

public class ConsoleLogSink : LogSink {
    override fun write(
        tag: String,
        message: String,
    ) = Unit
}
