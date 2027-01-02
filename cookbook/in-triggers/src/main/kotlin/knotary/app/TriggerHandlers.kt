package knotary.app

/**
 * ### 3.2 Discrete Trigger Actors (`:in-agent`, `:in-cli`, `:in-worker`, `:in-deeplink`, `:in-http`)
 *
 * - `:in-agent` → `<Name>ToolHandler` (AI agent / MCP tool harness)
 * - `:in-cli` → `<Name>CommandHandler` (CLI subcommand dispatcher)
 * - `:in-worker` / `:in-service` → `<Name>WorkHandler` (OS background service / queue consumer)
 * - `:in-deeplink` / `:in-url` → `<Name>LinkHandler` (URL / deep-link payload entry)
 * - `:in-http` → `<Name>RouteHandler` (HTTP/RPC endpoint adapter)
 */
public interface NoteToolHandler {
    public fun call(input: String): String
}

public interface NoteCommandHandler {
    public fun run(arguments: List<String>): String
}

public interface NoteWorkHandler {
    public fun work(): Unit
}

public interface NoteLinkHandler {
    public fun open(link: String): Boolean
}

public interface NoteRouteHandler {
    public fun route(
        method: String,
        path: String,
    ): String
}
