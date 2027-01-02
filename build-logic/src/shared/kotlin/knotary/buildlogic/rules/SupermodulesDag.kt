package knotary.buildlogic.rules

/** `.claude/rules/01-supermodules-dag.md`. */
internal val supermodulesDag: RuleFile =
    RuleFile(
        name = "01-supermodules-dag",
        title = "Supermodule DAG, Privacy & Rules of Change (`SM-*`)",
        sections =
            listOf(
                Section(
                    heading = "The 4-Tier Supermodule Taxonomy",
                    text =
                        listOf(
                            "Classify every runtime supermodule with three domain-agnostic litmus tests:",
                            "1. **Entry-point test:** Exposes an external actor boundary (user destination, screen flow, CLI command, agent tool harness, HTTP endpoint, OS service/trigger) → **`feature-*`**.",
                            "2. **Purity & Effect-freedom test:** 100% referentially transparent (deterministic, zero I/O, no mutable state that outlives an operation (`ST-01`), zero runtime/UI/OS framework dependencies) and shared across ≥2 supermodules → **`core-*`**.",
                            "3. **Domain-ownership test (for shared effectful, stateful, or framework-bound capabilities):** Encodes product/business rules, domain invariants, or authoritative domain state → **`shared-*`**; otherwise provides a product-agnostic technical or boundary mechanism reusable in an unrelated app → **`infra-*`**.",
                            "In library mode the same four tiers read as the table's **Library-Mode Reading** column, and the purity test does not promote to `core-*` there: pure domain behaviour used by 2+ supermodules goes to a `shared-*` hexagon, and `core-*` keeps imported vocabulary and generic math.",
                        ),
                    table =
                        Table(
                            columns =
                                listOf(
                                    "Tier",
                                    "Generalized Definition",
                                    "Library-Mode Reading",
                                    "Internal Shape",
                                    "Allowed Callers",
                                    "Allowed Dependencies",
                                ),
                            rows =
                                listOf(
                                    listOf(
                                        "**`feature-*`**",
                                        "Distinct external actor entry point (destination, flow, service, endpoint).",
                                        "One capability a `lib-*` presents to consumers; the lib's API is the actor boundary.",
                                        "Full hexagonal (`:in-*`, `:domain`, `:out-*`, local assembly in root `:X`); in library mode `:out-*` may be absent (facade + domain only).",
                                        "`:app` in app mode or `lib-*` in library mode (never another `feature-*`).",
                                        "`shared-*`, `infra-*`, `core-*`",
                                    ),
                                    listOf(
                                        "**`shared-*`**",
                                        "Product/business capability shared by ≥2 reachable `feature-*` supermodules.",
                                        "The library's own domain rules and state, used by 2+ features.",
                                        "Full hexagonal (`:in-facade`, `:domain`, `:out-*`, local assembly in root `:X`); in library mode `:out-*` may be absent (facade + domain only).",
                                        "**Only `:out-*` adapters** (and `:X` root assembly) of `feature-*` or higher `shared-*`; app modules from any zone.",
                                        "other `shared-*` (acyclic DAG), `infra-*`, `core-*`",
                                    ),
                                    listOf(
                                        "**`infra-*`**",
                                        "Product-agnostic effectful, stateful, or framework-bound technical capability.",
                                        "A mechanism reusable in an unrelated library.",
                                        "Hexagonal where stateful/I/O-backed (or `:in-*`+`:domain` for UI kits); exposes only `:in-*` + local assembly.",
                                        "**Adapters (`:in-*`, `:out-*`) and local assembly** of any supermodule; **strictly forbidden in `:domain`**.",
                                        "other `infra-*` (acyclic DAG), `core-*`",
                                    ),
                                    listOf(
                                        "**`core-*`**",
                                        "100% pure, deterministic, stateless, effect-free abstraction shared across ≥2 supermodules.",
                                        "Imported vocabulary (types domains import) and generic math.",
                                        "Pure Kotlin (zero `:out-*`, no mutable state that outlives an operation (`ST-01`), zero I/O/UI/platform/DI/serialization imports, zero coroutine scheduling/scopes).",
                                        "**Any zone** (`:domain`, `:in-*`, `:out-*`, assembly) of any supermodule.",
                                        "other `core-*` (acyclic DAG)",
                                    ),
                                ),
                        ),
                ),
                Section(
                    heading = "Normative Rules",
                    rules =
                        listOf(
                            Rule(
                                id = "SM-01",
                                title = "4-Tier Acyclic DAG",
                                statement =
                                    listOf(
                                        "`feature → shared/infra/core`; `shared → shared/infra/core`; `infra → infra/core`; `core → core`.",
                                        "In library mode, `lib-*` is a flat composition root: it depends only on `feature-*` roots and `core-*`, and may expose either with `api(...)`. It cannot contain submodules.",
                                        "In library mode, `samples:<name>` and its nested modules depend only on `lib-*`, or `TESTING` modules in test configurations. A sample's own modules may depend on each other; no other module depends on a sample.",
                                        "A sample is free inside: graph, placement, hexagon and state rules do not apply there. Code-level rules still apply.",
                                        "In library mode a `shared-*` or `feature-*` may have no `:out-*` (facade + domain only), and pure domain behaviour used by 2+ supermodules goes to a `shared-*` hexagon, not to `core-*`; `core-*` keeps imported vocabulary (types domains import) and generic math.",
                                        "App mode is the default. Select library mode with `mode(KnotaryMode.LIBRARY)` in `knotary { }`; it requires the library pack and forbids app modules.",
                                        "Zero `feature → feature`, zero upward edges, zero cycles.",
                                        "A platform launcher `:app-<platform>` starts `:app` and stays thin: in what ships, `:app` is the only project module that it depends on; libraries for the platform are fine.",
                                        "Every module named `:app-…` is such a launcher; a second real app takes another name, such as `:admin` with `tier(SupermoduleTier.APP)` in the `knotary { }` block.",
                                        "A sample app is marked `sample()` in the `knotary { }` block of the root `build.gradle.kts`.",
                                        "Split into modules, each of its modules that ships another one of it is such a launcher, and that one is all it ships of the project; an app not marked `sample` may have modules of its own.",
                                        "`:app` never depends on a launcher, and no launcher on another.",
                                        "Tests and an Android app's build types other than `release` don't ship.",
                                        "A module outside the verification tier depends on a module of that tier (`tier(SupermoduleTier.VERIFICATION)`) in its `*Test` configurations only.",
                                    ),
                                why =
                                    "A graph that only points downward keeps every change local and every lower module reusable.",
                                check =
                                    "`build-logic` `KnotaryGraphEnforcerPlugin`, which also refuses `sample` on a module that isn't an app. Left to a reviewer: whether a sample app is marked `sample`.",
                                lane = Lane.Module,
                                fix =
                                    "Point each dependency down the tiers or within a tier that allows it (`feature → shared/infra/core`, `shared → shared/infra/core`, `infra → infra/core`, `core → core`) without cycles; let a launcher `:app-<platform>` ship `:app` as its only project module, beside platform libraries; give a second real app another name than `:app-…`, and mark a sample app `sample`; use a verification module only in `*Test` configurations.",
                            ),
                            Rule(
                                id = "SM-02",
                                title = "Subproject Privacy (Zero Exceptions)",
                                statement =
                                    listOf(
                                        element =
                                            "No Gradle project outside supermodule `:X` (not even `:app`) may depend on `:X:<child>`, except `:X:testing` strictly in `*Test` configurations.",
                                    ),
                                why =
                                    "A supermodule's children are its private parts, so reaching into them couples a caller to its internals.",
                                check = "`build-logic`.",
                                lane = Lane.Module,
                                fix =
                                    "Depend on the root `:X` instead of `:X:<child>`; only `*Test` configurations may use `:X:testing`.",
                            ),
                            Rule(
                                id = "SM-03",
                                title = "Facade-Only Public Surface",
                                statement =
                                    listOf(
                                        element =
                                            "Every hexagonal supermodule root `:X` exposes only `api(:X:in-*)` and hides `:X:domain` and `:X:out-*` behind `implementation`.",
                                    ),
                                why =
                                    "Callers see only the inbound contracts, so the domain and the adapters behind them can change freely.",
                                check = "`build-logic`.",
                                lane = Lane.Module,
                                fix =
                                    "In the root `:X`, declare `api` only on `:X:in-*` and `implementation` on `:X:domain` and `:X:out-*`.",
                            ),
                            Rule(
                                id = "SM-04",
                                title = "Tier Caller-Zone Laws",
                                statement =
                                    listOf(
                                        "External `shared-*` supermodules are depended on only by `:out-*` adapters (and `:X` root assembly); `infra-*` only by `:in-*`, `:out-*`, and `:X` root assembly (never `:domain`); `core-*` by any zone.",
                                        "App modules may depend on `shared-*` from any zone.",
                                        "In library mode, `lib-*` cannot depend on `shared-*`.",
                                    ),
                                why =
                                    "Each tier is reachable only from the zone that can use it without pulling effects into the domain.",
                                check = "`build-logic` + Konsist.",
                                lane = Lane.Module,
                                fix =
                                    "Move a dependency on a `shared-*` into an `:out-*` adapter or the root `:X`, and one on an `infra-*` out of `:domain`.",
                            ),
                            Rule(
                                id = "SM-05",
                                title = "Sibling Adapter Isolation",
                                statement =
                                    listOf(
                                        "Inside supermodule `:X`, `:in-A` cannot depend on `:in-B`, `:out-A` cannot depend on `:out-B`, `:in-*` cannot depend on `:out-*`, and `:out-*` cannot depend on `:in-*`.",
                                        "A type of `:X` that its `:domain` and its `:in-facade` both need, such as an error, is written twice on purpose, so that the inside can change without breaking callers.",
                                        "The root module converts one into the other (`docs/cookbook.md`, 3.1), except for a native wrapper (`ST-03`); there is no shared `:X:model` module.",
                                    ),
                                why =
                                    "Adapters that know each other turn the hexagon into a tangle; the domain is the only hub.",
                                check = "`build-logic` + Konsist.",
                                lane = Lane.Module,
                                fix =
                                    "Route through `:domain` or the root `:X` instead of a sibling adapter, and write a type that `:domain` and `:in-facade` both need twice, converted in the root, or for a native wrapper by a function in `:in-facade` that the root calls (`ST-03`).",
                            ),
                            Rule(
                                id = "SM-06",
                                title = "Reachable-Feature Fan-In, Demotion & Zero Orphans",
                                statement =
                                    listOf(
                                        "Measure fan-in by reachable `feature-*` roots (or direct consumers for `core-*` / `infra-*`).",
                                        "Any `shared-*`, `infra-*`, or `core-*` with **`0` consumers fails the repo lane** (zero orphans, `FV-06`).",
                                        "`lib-*` counts as a consumer and is never an orphan.",
                                        "Any `shared-*` with only `1` reachable `feature-*` root (or `core-*` with `1` consumer) needs a verdict: demote it into that one consumer once the migration settles, or record an approved reason to stay.",
                                    ),
                                why =
                                    "A `shared-*`, `infra-*` or `core-*` without consumers is dead weight, and a `shared-*` or `core-*` with a single consumer belongs to that consumer.",
                                check =
                                    "`build-logic` `verifySupermoduleOrphans` for the orphans, which only the repo lane runs (`FV-06`), and a repo trigger for a `shared-*` with one reachable feature or a `core-*` with one consumer.",
                                lane = Lane.Repo,
                                fix =
                                    "Wire up or delete an orphan; fold a demotion candidate into its only consumer once the migration settles, or record an approved verdict.",
                                trigger = true,
                            ),
                            Rule(
                                id = "SM-07",
                                title = "Evolution Hygiene (Promote, Absorb, Split, Merge, Cycle-Break)",
                                statement =
                                    listOf(
                                        "At 2 consumers, copy accidentally similar code or promote shared invariants — first checking whether an existing compatible `shared-*` with a coherent single responsibility can absorb it before minting a new one; promote mandatory invariants at 3+ consumers.",
                                        "Every existing `shared-*` keeps one approved entry in `KnownEntries.kt` for as long as it exists, answering whether an existing `shared-*` could have absorbed it.",
                                        "Split any `shared-*`/`infra-*` holding two independent invariants with disjoint consumer sets.",
                                        "Merge two `shared-*` supermodules that always co-change with identical consumers and one coupled invariant.",
                                        "Break cycles only by moving pure contracts downward or hoisting coordination to a higher caller — never with an event bus.",
                                    ),
                                why =
                                    "Modules have to split, merge and move with their consumers, or the graph drifts away from the code it holds.",
                                check =
                                    "Repo trigger: every existing `shared-*` (could an existing `shared-*` have absorbed this?), and two `shared-*` with identical direct consumers, each need a verdict. Left to PR Review: the rest.",
                                lane = Lane.Repo,
                                fix =
                                    "At 2 consumers copy accidentally similar code or promote shared invariants, and at 3+ promote mandatory ones, into a fitting `shared-*` before minting a new one; split disjoint invariants, merge co-changing twins, and break cycles by moving pure contracts down or coordination up, never with an event bus.",
                                trigger = true,
                            ),
                        ),
                ),
            ),
    )
