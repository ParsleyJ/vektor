package knotary.buildlogic.rules

/** `.claude/rules/kotlin-contracts.md`. */
internal val kotlinContracts: RuleFile =
    RuleFile(
        name = "kotlin-contracts",
        title = "Kotlin Contracts, Concurrency & Boundary Purity (`CT-*`, `K-01..06`, `BP-*`)",
        paths =
            listOf(
                element = "**/*.kt",
            ),
        sections =
            listOf(
                Section(
                    heading = "Contracts, Errors & Concurrency (`CT-*`)",
                    rules =
                        listOf(
                            Rule(
                                id = "CT-01",
                                title = "Explicit Typed Domain Errors",
                                statement =
                                    listOf(
                                        "Model every expected domain or boundary failure as an explicit sealed error type in the return contract — never throw untyped exceptions for expected business or I/O outcomes.",
                                        "Reserve `require`/`check` strictly for programmer-bug preconditions.",
                                        "Concrete typed-error library conventions such as Arrow `Raise`/`Either` live in `packs/arrow`.",
                                    ),
                                why =
                                    "A failure that is part of the return type has to be handled; a thrown one gets lost.",
                                check =
                                    "Konsist: domain throw expressions must construct `IllegalArgumentException` or `IllegalStateException`, except rethrowing a caught `CancellationException`; `getOrThrow()` and `TODO()` are forbidden. Left to PR Review: calls to other functions that throw, expected failures, boundary failures and whether preconditions are programmer bugs.",
                                lane = Lane.Module,
                                fix =
                                    "Return a sealed error type for expected failures, and keep `require`/`check` for programmer bugs.",
                            ),
                            Rule(
                                id = "CT-02",
                                title = "Narrow Exceptions & Cancellation Safety",
                                statement =
                                    listOf(
                                        element =
                                            "Catch only concrete external exceptions at `*DataSource`/`*Engine` boundaries, translate expected failures into typed sealed errors, never leave a `catch` empty, never catch `Exception`/`Throwable`/`Error`/`RuntimeException`, and always propagate `CancellationException`.",
                                    ),
                                why = "Broad or empty catches hide bugs and break coroutine cancellation.",
                                check = "Detekt.",
                                lane = Lane.Module,
                                fix =
                                    "Catch the concrete exception at the `*DataSource`/`*Engine` boundary, translate it into a sealed error, and rethrow `CancellationException`.",
                            ),
                            Rule(
                                id = "CT-03",
                                title = "Observable vs One-Shot Outbound Reads",
                                statement =
                                    listOf(
                                        "Outbound ports backed by **observable live state** expose `Flow<T>` (no parallel one-shot `get*`/`find*` getter duplicating an `observe*()` surface on the same live store — callers sample via `.first()`).",
                                        "Inherently **one-shot, non-observable** fetches (HTTP GETs, content-addressed blob lookups, file reads, single-shot RPC queries) use `suspend fun` returning a typed result/error.",
                                        "Pure calculations stay synchronous; long-running progressive operations return cold `Flow<Step<Progress, Result>>`.",
                                        "Keyed switches use generation-gated replacement.",
                                    ),
                                why =
                                    "One way to read each source keeps callers from mixing stale snapshots with live data.",
                                check =
                                    "Repo trigger: an outbound port exposes a `Flow`, as a function return or a property, and a `get*` or `find*` returning the same type.",
                                lane = Lane.Repo,
                                fix =
                                    "Expose `Flow<T>` for live state, a `suspend fun` with a typed result for one-shot fetches, and plain functions for pure calculations.",
                                trigger = true,
                            ),
                            Rule(
                                id = "CT-04",
                                title = "Structured Concurrency & Dispatcher Selection (`K-16`)",
                                statement =
                                    listOf(
                                        "Ban `GlobalScope`, production `runBlocking`, and `Dispatchers.Unconfined`.",
                                        "Inject all `CoroutineScope`s and dispatchers (concrete defaults permitted only in supermodule root assembly / `:app`).",
                                        "Always pick the explicit dispatcher matching the workload:",
                                        "  - **`Main` / `Main.immediate`:** UI state emission and light frame updates only (never CPU loops or blocking I/O).",
                                        "  - **`Default`:** CPU-bound pure computation (parsing, layout, math, optimization).",
                                        "  - **`IO`:** Blocking file, database, compression, or network I/O.",
                                    ),
                                why = "Injected scopes and dispatchers make coroutines testable and cancellable.",
                                check = "Detekt + PR Review.",
                                lane = Lane.Module,
                                fix =
                                    "Inject the `CoroutineScope` and the dispatcher (concrete defaults only in the root assembly or `:app`), pick `Main`, `Default` or `IO` by workload, and drop `GlobalScope`, `Dispatchers.Unconfined` and production `runBlocking`.",
                            ),
                            Rule(
                                id = "CT-05",
                                title = "Explicit Determinism (`K-17`)",
                                statement =
                                    listOf(
                                        "Inject `Clock`, `Random`, and ID generators; read them during orchestration and pass values into pure functions.",
                                        "Ban `Clock.System.now()`, `System.currentTimeMillis()`, `nanoTime()`, `Instant.now()`, `LocalDate*.now()`, `UUID.randomUUID()`, `Uuid.random()`, `Random.Default`, and `random()`, `shuffle()` or `shuffled()` without a `Random` in production code.",
                                        "Only supermodule root assembly and `:app` may pass `Random.Default` on.",
                                    ),
                                why =
                                    "Code that reads the clock or randomness by itself can't be reproduced in a test.",
                                check =
                                    "Detekt with Knotary's own rule `UnseededRandom` + Konsist, which finds `Random.Default` as a value, and a bare `Random` after `=`, `?:`, `return` or `else`.",
                                lane = Lane.Module,
                                fix =
                                    "Inject `Clock`, `Random` or an ID generator, and pass the values it gives into pure functions.",
                            ),
                            Rule(
                                id = "CT-06",
                                title = "No Blocking or Heavy CPU on Main Thread",
                                statement =
                                    listOf(
                                        element = "Never run blocking I/O or heavy CPU loops on the Main/UI thread.",
                                    ),
                                why = "Blocking the Main thread freezes the UI.",
                                check =
                                    "PR Review + test assertions; KMP `commonMain` `synchronized` ban lives in `packs/kmp`.",
                                lane = Lane.Module,
                                fix = "Move blocking I/O to `IO` and heavy CPU work to `Default`.",
                            ),
                            Rule(
                                id = "CT-07",
                                title = "No `Mutex` Held Across External Suspending I/O",
                                statement =
                                    listOf(
                                        element =
                                            "Never hold a `Mutex` lock while suspending on I/O, network, or another supermodule's `*Facade`.",
                                    ),
                                why = "A lock held across slow I/O stalls every other caller and invites deadlocks.",
                                check = "coroutine stress tests + PR Review.",
                                lane = Lane.Module,
                                fix =
                                    "Release the `Mutex` before suspending on I/O, the network or another supermodule's `*Facade`.",
                            ),
                            Rule(
                                id = "CT-08",
                                title = "Bounded Buffering & Explicit Backpressure",
                                statement =
                                    listOf(
                                        "Ban `Channel.UNLIMITED` and unbounded `MutableSharedFlow` buffers (`extraBufferCapacity` / `replay` must be bounded).",
                                        "High-frequency streams must explicitly declare `conflate()`, `collectLatest`, or a bounded buffer policy.",
                                    ),
                                why = "An unbounded buffer turns a fast producer into an out-of-memory crash.",
                                check = "Konsist + PR Review.",
                                lane = Lane.Module,
                                fix =
                                    "Replace `Channel.UNLIMITED` and an unbounded `MutableSharedFlow` buffer with bounded ones, and declare `conflate()`, `collectLatest` or a bounded buffer on a high-frequency stream.",
                            ),
                            Rule(
                                id = "CT-09",
                                title = "Deterministic `CoroutineScope` Teardown",
                                statement =
                                    listOf(
                                        element =
                                            "Every `:in-*` or `:out-*` component owning a `CoroutineScope` must expose deterministic cancellation (`close()`/`clear()`) and cancel all child jobs on exit, with zero orphaned `SupervisorJob`s.",
                                    ),
                                why = "A scope that nobody cancels keeps working after its owner is gone.",
                                check =
                                    "Konsist: a class creating a `CoroutineScope` or `MainScope` property has a cancellation call in `close()` or `clear()`. Left to PR Review: control flow, scope delegation, anonymous objects, top-level scopes, other scope ownership, child jobs, and lifecycle behavior.",
                                lane = Lane.Module,
                                fix =
                                    "Give the owner a `close()`/`clear()` that cancels its scope and every child job.",
                            ),
                        ),
                ),
                Section(
                    heading = "Talkative Contracts (`K-01..06`)",
                    rules =
                        listOf(
                            Rule(
                                id = "K-01",
                                title = "Explicit Visibility & Types",
                                statement =
                                    listOf(
                                        element =
                                            "Declare visibility and return/property types explicitly on all production public and internal APIs.",
                                    ),
                                why =
                                    "Explicit visibility and types make an API's contract readable without the compiler.",
                                check = "`explicitApi()`.",
                                lane = Lane.Module,
                                fix = "Add the visibility modifier and the return or property type.",
                            ),
                            Rule(
                                id = "K-02",
                                title = "No `!!` or `as`",
                                statement =
                                    listOf(
                                        "Never use `!!` or `as`, in tests either (there, use `.let(block = ::assertNotNull)`).",
                                        "`as?` with a fallback is fine for types that aren't sealed (`GL-01`).",
                                        "Give foreign/platform values explicit Kotlin types and validate at admission.",
                                    ),
                                why = "`!!` and `as` crash at runtime where the compiler could have helped.",
                                check = "Detekt `UnsafeCallOnNullableType` and Knotary's own `UnsafeAs`, + Konsist.",
                                lane = Lane.Module,
                                fix =
                                    "Replace `!!` and `as` with `?:`, `requireNotNull`, a smart cast, or `as?` with a fallback on a type that isn't sealed (on a sealed one, the `when` of `GL-01`); in tests use `.let(block = ::assertNotNull)`; give foreign values explicit Kotlin types and validate them at admission.",
                            ),
                            Rule(
                                id = "K-03",
                                title = "Named Arguments",
                                statement =
                                    listOf(
                                        "Name every argument of every call.",
                                        "The only exceptions are calls to Java and vararg arguments; a value argument next to a vararg does need its name.",
                                        "(Calls of a function value or a C function, trailing lambdas, and a parameter that two supertypes name differently can't take names in Kotlin.)",
                                        "An infix call (`a to b`) has no place for a name either.",
                                        "`./gradlew :<m>:fix` adds the missing ones.",
                                    ),
                                why =
                                    "Named arguments keep every call readable and safe when parameters are reordered.",
                                check =
                                    "Knotary's own Detekt rule `NamedCallArguments`. Left to a reviewer: source sets that only iOS or web compiles.",
                                lane = Lane.Module,
                                fix = "Run `./gradlew :<m>:fix` to add the missing names.",
                            ),
                            Rule(
                                id = "K-04",
                                title = "Most Specific Read-Only Collections",
                                statement =
                                    listOf(
                                        element =
                                            "In production code, a declaration that code outside a private class can see — public, internal or protected, not private — neither returns nor holds `Iterable`, `Collection`, `MutableIterable`, `MutableCollection`, `MutableList`, `MutableSet`, `MutableMap`, or the concrete mutable classes `ArrayList`, `HashSet`, `LinkedHashSet`, `HashMap`, `LinkedHashMap` and `ArrayDeque`; it uses the tighter read-only contract (`List`, `Set`, `Map` or an immutable collection). Every type name written counts, also inside another type (`StateFlow<MutableList<Row>>`), with a project's own class compared by its full name and type aliases followed across files. An override keeps the type it is given; only written types are checked.",
                                    ),
                                why = "A specific collection type tells callers what they can rely on.",
                                check = "Konsist.",
                                lane = Lane.Module,
                                fix =
                                    "Return or hold `List`, `Set`, `Map` or an immutable collection instead of `Iterable`, `Collection`, `MutableIterable`, `MutableCollection`, `MutableList`, `MutableSet`, `MutableMap`, `ArrayList`, `HashSet`, `LinkedHashSet`, `HashMap`, `LinkedHashMap` or `ArrayDeque`; an override keeps the type it is given.",
                            ),
                            Rule(
                                id = "K-05",
                                title = "No `Pair` or `Triple` in Contracts",
                                statement =
                                    listOf(
                                        "Ban `Pair` and `Triple` in the public and internal contracts of production code (parameters, receivers, return types, properties).",
                                        "Use named data classes.",
                                        "An override takes the type that it is given.",
                                    ),
                                why = "`first` and `second` say nothing about what a value means.",
                                check = "Konsist. Left to a reviewer: supertypes and context parameters.",
                                lane = Lane.Module,
                                fix =
                                    "Replace a `Pair` or `Triple` in a contract with a named data class; an override keeps the type that it is given.",
                            ),
                            Rule(
                                id = "K-06",
                                title = "Nullable Only for Simple Absence",
                                statement =
                                    listOf(
                                        element =
                                            "Reserve nullable types for optional fields and simple lookups; model multi-cause absence with a `sealed interface`.",
                                    ),
                                why = "A bare `null` can't say which of several causes made a value absent.",
                                check =
                                    "Repo trigger: a public domain use-case `invoke` or a `*Facade` member, function or property, with a nullable return needs a verdict.",
                                lane = Lane.Repo,
                                fix =
                                    "Keep a nullable type for an optional field or a simple lookup, and return a `sealed interface` when absence has several causes.",
                                trigger = true,
                            ),
                        ),
                ),
                Section(
                    heading = "Boundary Purity & Deep Immutability (`BP-*`)",
                    rules =
                        listOf(
                            Rule(
                                id = "BP-01",
                                title = "Zero Third-Party Leakage Across `:in-facade`",
                                statement =
                                    listOf(
                                        "Public `:in-facade` signatures may expose only Kotlin stdlib, `kotlinx.coroutines.flow.Flow`, explicitly opted-in pure result types (e.g., `arrow.core.Either`), `kotlinx.collections.immutable` types when the `immutable-collections` pack is selected (`IC-01`), `core-*` types, and own `:in-facade` types — never platform/SDK/serialization/DI library types.",
                                        "The one exception is the function that turns a native handle into its `:domain` wrapper (`ST-03`), which shows that `:domain` type.",
                                        "Its `di` package is wiring, not API: `LP-06` governs it, as in every adapter.",
                                    ),
                                why = "A library type in a facade makes every caller depend on that library.",
                                check = "Konsist.",
                                lane = Lane.Module,
                                fix =
                                    "Map library types at the boundary to the facade's own types, stdlib types, `Flow` or `core-*` types, or select the `immutable-collections` pack for `kotlinx.collections.immutable` types.",
                            ),
                            Rule(
                                id = "BP-02",
                                title = "Deep Immutability at Boundaries",
                                statement =
                                    listOf(
                                        "Public types and `:in-facade` signatures must be deeply immutable (`val` only, read-only/immutable collections).",
                                        "Wrap ALL raw mutable arrays (`ByteArray`, `IntArray`, `FloatArray`, `DoubleArray`, `ShortArray`, `LongArray`, `CharArray`, `BooleanArray`, `Array<T>`) in defensive-copying immutable wrappers so callers cannot alias or mutate cached buffers.",
                                    ),
                                why = "Mutable data that crosses a boundary can be changed behind its owner's back.",
                                check = "Konsist.",
                                lane = Lane.Module,
                                fix =
                                    "Use `val` and read-only collections, and wrap raw arrays in an immutable type that copies defensively.",
                            ),
                            Rule(
                                id = "BP-03",
                                title = "Single Source of Truth for Constants",
                                statement =
                                    listOf(
                                        element =
                                            "Every threshold, budget, and limit lives in one named constant shared across production code, tests, and checks; docs cite the constant name rather than duplicating the literal.",
                                    ),
                                why = "A limit written in two places drifts apart.",
                                check = "PR Review + rule-ID checks.",
                                lane = Lane.Module,
                                fix =
                                    "Declare the limit once as a named constant, and cite that name in code, tests, checks and docs.",
                            ),
                            Rule(
                                id = "BP-04",
                                title = "Internal Implementation Visibility Inside `:in-facade`",
                                statement =
                                    listOf(
                                        element =
                                            "Only `<Capability>Facade` interfaces and public boundary DTOs/errors may be `public`; `Default<Capability>Facade` and helpers must be `internal` or `private`, except the conversion function of `ST-03`, which the root module calls, and the wiring values of its `di` package (`LP-06`).",
                                    ),
                                why =
                                    "When only contracts are public, implementations can change without breaking callers.",
                                check = "Konsist.",
                                lane = Lane.Module,
                                fix =
                                    "Make `Default<Capability>Facade` and its helpers `internal` or `private`; only facade interfaces, boundary DTOs and errors, the conversion function of `ST-03` and the wiring values of the `di` package stay `public`.",
                            ),
                        ),
                ),
            ),
    )
