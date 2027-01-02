package knotary.buildlogic.rules

/** `.claude/rules/03-state-and-cookbook.md`. */
internal val stateAndCookbook: RuleFile =
    RuleFile(
        name = "03-state-and-cookbook",
        title = "Generalized State Model & Crash Test (`ST-*`)",
        sections =
            listOf(
                Section(
                    heading = "The Generalized State Model",
                    text =
                        listOf(
                            "> **The Crash Test:** *If the actor disconnects or the process is killed right now, must this state survive?*",
                            "> **And:** *If the screen is destroyed and made again in the same process, must this survive?*",
                        ),
                    table =
                        Table(
                            columns =
                                listOf(
                                    "Zone",
                                    "State Category",
                                    "Crash Test",
                                    "Scope & Rule",
                                ),
                            rows =
                                listOf(
                                    listOf(
                                        "**Inbound Adapter** (`:in-*`)",
                                        "**Interaction / Session State**",
                                        "**No**",
                                        "Scoped to one actor's current view, session, or channel (UI selection, unsaved gesture draft, active tab, request context).",
                                    ),
                                    listOf(
                                        "**Application Core** (`:domain`, `core-*`)",
                                        "**Transient Computational State**",
                                        "N/A",
                                        "Zero retained state between operations (`ST-01`). Pure functions hydrate immutable snapshots and emit values, patches, or commands.",
                                    ),
                                    listOf(
                                        "**Outbound Adapter** (`:out-*`) — **Authoritative**",
                                        "**Authoritative / Durable State**",
                                        "**Yes**",
                                        "Outlives any single actor or session (`*Repository` + `*DataSource`: databases, files, CRDT logs, blobs, remote services).",
                                    ),
                                    listOf(
                                        "**Outbound Adapter** (`:out-*`) — **Derived Cache**",
                                        "**Derived / Ephemeral Operational Cache**",
                                        "**No** *(non-authoritative)*",
                                        "Recomputable runtime optimization or unmanaged handle cache (`*Cache`/`*Pool` inside `:out-*`). Must support lossless `evictAll()`/`clear()` at any moment and never be the sole owner of a user mutation.",
                                    ),
                                ),
                        ),
                ),
                Section(
                    heading = "State Rules (`ST-*`)",
                    rules =
                        listOf(
                            Rule(
                                id = "ST-01",
                                title = "Mutable state lives for one operation, or it has a named owner",
                                statement =
                                    listOf(
                                        "An *operation* is one call, from entry to return, or one collection of a cold flow, from its start to its end: one parse, one layout.",
                                        "A *working class* is a class with a `var` or a mutable collection.",
                                        "A local variable inside a function isn't state; it ends with the call.",
                                        "1. In `core-*` and `:out-*`, working classes are allowed if they're `internal` or `private`, created inside the operation and gone when it returns.",
                                        "2. Nothing that outlives the operation may hold one: no `object`, top-level property, public class, stored lambda or class registered in DI (`single`, `scoped` or `factory`).",
                                        "3. `:domain` has no mutable state at all, except for one collection of a cold flow: a local value inside `flow { }` may keep state, and so may a `private` class whose every instance is created inside `flow { }` in the same file. An algorithm that needs some belongs in `core-*`.",
                                        "4. State that must last has a named owner: `*Repository`, `*DataSource`, `*Cache`, `*Pool` or `*Engine` in `:out-*` (`ST-02`, `ST-03`), or the user's session in `:in-*`. A native wrapper's implementation in `:out-*` may remember that it's closed (`ST-03`). Root modules and `:app` keep no state, not even in an `internal` class or with Compose's `remember`. `:app` never names a ViewModel: it doesn't create, get or hold one; a feature's `<Name>Destination` does. Every other DI `single` is immutable.",
                                    ),
                                why =
                                    "State without a named owner leaks from one operation into the next and breaks under concurrency and crashes.",
                                check =
                                    "Konsist, which counts `MutableStateFlow`, `MutableSharedFlow`, `Channel`, `StringBuilder`, atomics and Compose state as mutable too. It also flags every name ending in `ViewModel` in `:app`. A `private` class with state in `:domain` passes when every `Name(` of it in its file stands inside `flow { }`. It reads names, not types: where a value has no written type and only looks mutable, write the type; a type that names a working class counts as mutable, also inside another one (`Rule<Work>`). Left to a reviewer: what a stored lambda or an anonymous object captures, the default of a `CompositionLocal`, `remember…State()` functions, `produceState`, `remember(calculation = ::Nav)` in `:app`, a ViewModel that `:app` makes through a factory without naming it (`remember { graph.noteList.create(scope = scope) }`), arrays, type aliases, a working class that hides behind an interface or comes from a factory function, DI other than Koin's DSL, a `::Name` constructor reference, and an instance that leaves its `flow { }`.",
                                lane = Lane.Module,
                                fix =
                                    "In `core-*` and `:out-*` make a working class `internal` or `private` and create it inside the operation; in `:domain` keep state only inside `flow { }` and move an algorithm that needs more to `core-*`; give lasting state to a named `*Repository`, `*DataSource`, `*Cache`, `*Pool` or `*Engine` in `:out-*` or to the session in `:in-*`, never to a root module or `:app`.",
                            ),
                            Rule(
                                id = "ST-02",
                                title = "Authoritative vs Derived Outbound Separation",
                                statement =
                                    listOf(
                                        "Authoritative durable state lives in `*Repository` + `*DataSource`.",
                                        "Derived operational caches live in `*Cache`/`*Pool` inside `:out-*`, implement lossless `evictAll()`/`clear()`, and are verified by eviction recovery tests.",
                                    ),
                                why = "A cache that is the only owner of data loses the user's work when it's evicted.",
                                check = "unit tests + PR Review Crash Test.",
                                lane = Lane.Module,
                                fix =
                                    "Keep durable data in a `*Repository` + `*DataSource`, and give every `*Cache`/`*Pool` a lossless `evictAll()`/`clear()` with a recovery test.",
                            ),
                            Rule(
                                id = "ST-03",
                                title = "Unmanaged Native & Hardware Resource Lifetime",
                                statement =
                                    listOf(
                                        "Off-heap buffers, OS file handles, native runtime sessions, and hardware device handles live exclusively inside `:out-*` `*Engine`/`*Pool` with explicit `AutoCloseable`/release lifecycles — never leaked to GC, and never passed out of `:out-*` except in a native wrapper.",
                                        "  - **Native wrapper:** a native object (a bitmap, a canvas) crosses modules only inside a named opaque type, declared in `:domain` or `:in-facade`. The object is its only visible property, as `Any`. Only `:in-*` and `:out-*` put an object into a wrapper or take it out; everybody else hands the wrapper on as it is. Where `:domain` and `:in-facade` have one each, a function in `:in-facade` turns one into the other, and the root module calls it.",
                                        "  - **Owner:** a wrapper that owns memory is `AutoCloseable`, and its documentation names the one owner that closes it. In `:domain` it's an interface, because `:domain` has no mutable state (`ST-01`): its implementation in `:out-*` knows whether it's closed. A wrapper in `:in-facade` passes `close()` on to that one.",
                                        "  - **`Any`** stands nowhere else in the public signatures of `:domain` and `:in-facade`. `equals` and type bounds (`<R : Any>`) don't count.",
                                    ),
                                why =
                                    "Native resources that the garbage collector doesn't see leak unless one owner closes them.",
                                check =
                                    "Konsist: where `Any` stands, that an `AutoCloseable` wrapper in `:domain` is an interface, and who fills or opens a native wrapper outside `:in-*` and `:out-*`. Left to integration tests + PR Review: the lifetime, the owner, and `Any` in a supertype, a context parameter or a `protected` member, or hidden behind a type alias, a `Box<*>` or a wrapper's own type parameter. The wrapper check reads names, not types: left to a reviewer too are a wrapper that a file never names or names only in full, without an import, `with(wrapper) { canvas }`, `fun NativeCanvas.raw(): Any = canvas`, `wrapper.copy(canvas = other)`, a type alias, and an anonymous object with another supertype beside the wrapper.",
                                lane = Lane.Module,
                                fix =
                                    "Hold the handle in an `AutoCloseable` `*Engine`/`*Pool` in `:out-*`, and pass it out only inside a named native wrapper.",
                            ),
                        ),
                ),
            ),
    )
