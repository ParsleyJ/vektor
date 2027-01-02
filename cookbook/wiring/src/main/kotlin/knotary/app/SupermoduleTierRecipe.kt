package knotary.app

/**
 * ## 1. Choosing a Supermodule Tier (3 Litmus Tests)
 *
 * Apply the tests in order:
 *
 * 1. **Entry-point test:** Exposes an external actor boundary (screen destination, CLI command,
 *    HTTP route, agent tool harness, OS service/trigger)? → **`feature-*`**
 * 2. **Purity & Effect-freedom test:** 100% referentially transparent (deterministic, zero I/O,
 *    no mutable state that outlives an operation (`ST-01`), zero UI/OS/DI/serialization imports,
 *    zero coroutine scheduling/scopes) AND needed by ≥2 supermodules? → **`core-*`**
 * 3. **Domain-ownership test (for shared stateful, effectful, or framework-bound capabilities):**
 *    - Encodes product/business rules or authoritative domain state (changes when product
 *      requirements change) AND reachable from ≥2 `feature-*` roots? → **`shared-*`**
 *    - Product-agnostic technical or boundary capability reusable in a completely unrelated app?
 *      → **`infra-*`**
 *
 * The tiers:
 *
 * In library mode the same four tiers read as the Library-Mode Reading below, and pure domain
 * behaviour used by 2+ supermodules goes to a `shared-*` hexagon rather than to `core-*`.
 *
 * - **`feature-*`** — External actor entry point (destination, flow, service, endpoint).
 *   Library-mode reading: one capability a `lib-*` presents; the lib API is the actor boundary.
 *   Internal shape: `:in-*`, `:domain`, `:out-*`, local assembly in root `:X`; in library mode
 *   `:out-*` may be absent. Allowed callers: `:app` in app mode or `lib-*` in library mode
 *   (never another `feature-*`). Allowed dependencies: `shared-*`, `infra-*`, `core-*`.
 * - **`shared-*`** — Reusable product/business capability (≥2 reachable `feature-*` roots).
 *   Library-mode reading: the library's own domain rules and state, used by 2+ features.
 *   Internal shape: `:in-facade`, `:domain`, `:out-*`, local assembly in root `:X`; in library
 *   mode `:out-*` may be absent. Allowed callers: `:out-*` adapters, `:X` root assembly, and
 *   app modules from any zone. Library-mode `lib-*` cannot depend on `shared-*`. Allowed
 *   dependencies: other `shared-*` (DAG), `infra-*`, `core-*`.
 * - **`infra-*`** — Product-agnostic effectful, stateful, or framework-bound technical
 *   capability. Library-mode reading: a mechanism reusable in an unrelated library. Internal
 *   shape: hexagonal (or `:in-*` + `:domain` for UI kits); exposes `:in-*` + local assembly.
 *   Allowed callers: adapters (`:in-*`, `:out-*`) and local assembly (**never `:domain`**).
 *   Allowed dependencies: other `infra-*` (DAG), `core-*`.
 * - **`core-*`** — Pure, deterministic, stateless, effect-free shared abstraction.
 *   Library-mode reading: imported vocabulary (types domains import) and generic math. Internal
 *   shape: pure Kotlin (no `:out-*`, no coroutine scheduling). Allowed callers: any zone
 *   (`:domain`, `:in-*`, `:out-*`, assembly). Allowed dependencies: other `core-*` (DAG).
 */

internal const val SUPERMODULE_TIER_RECIPE: String = "supermodule-tier"
