package knotary.app

/**
 * ## 2. State Placement via the Crash Test
 *
 * > **If the actor disconnects or the process is killed right now, must this state survive?**
 * >
 * > **And: if the screen is destroyed and made again in the same process, must this survive?**
 *
 * - **No (actor-scoped UI/session state)** → **Inbound Adapter (`:in-*`)** — e.g., active tab, open
 *   dialog, live input draft before submit, HTTP/WebSocket session context.
 * - **No (recomputable performance optimization or unmanaged handle)** → **Outbound Adapter
 *   Derived Cache (`*Cache` / `*Pool` inside `:out-*`)** — e.g., compiled templates, LRU pools,
 *   read-through snapshot caches. Must implement lossless `evictAll()`/`clear()`.
 * - **Yes (authoritative truth)** → **Outbound Adapter Authoritative Store (`*Repository` +
 *   `*DataSource` inside `:out-*`)** — e.g., saved records, event logs, persisted files, auth
 *   tokens, remote service truth.
 * - **Zero retained state** → **Application Core (`:domain` / `core-*`)** — transient computation
 *   over immutable snapshots.
 */

internal const val CRASH_TEST_RECIPE: String = "crash-test"
