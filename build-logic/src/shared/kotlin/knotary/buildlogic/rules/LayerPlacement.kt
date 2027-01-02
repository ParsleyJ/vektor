package knotary.buildlogic.rules

/** `.claude/rules/02-layer-placement.md`. */
internal val layerPlacement: RuleFile =
    RuleFile(
        name = "02-layer-placement",
        title = "Strict Layer Placement (`LP-*`)",
        sections =
            listOf(
                element =
                    Section(
                        text =
                            listOf(
                                element =
                                    "Code must live in its exact architectural layer, enforced by both Gradle dependencies and Konsist source inspection.",
                            ),
                        rules =
                            listOf(
                                Rule(
                                    id = "LP-01",
                                    title = "UI & Presentation Toolkit Isolation",
                                    statement =
                                        listOf(
                                            "UI and presentation framework libraries are permitted only in `:in-presentation`, `infra-*` modules marked `uiKit()` in the `knotary { }` block of the root `build.gradle.kts`, `:app`, and library-mode `lib-*` roots and samples.",
                                            "Strictly banned in `:domain`, `:in-facade`, non-UI `:in-*`, `:out-*`, and `core-*`.",
                                            "Only what a toolkit has for drawing without a window (values, bitmaps, canvases) is allowed in every `:out-*` too; the UI pack names it.",
                                        ),
                                    why =
                                        "A UI toolkit drags a platform into code that has to stay portable and testable.",
                                    check =
                                        "`build-logic` + Konsist; framework-specific checks live in the optional UI pack such as `pack-compose-ui.md`.",
                                    lane = Lane.Module,
                                    fix =
                                        "Move UI code into `:in-presentation`, an `infra-*` module marked `uiKit()` or `:app`; in `:out-*` use only what draws without a window.",
                                ),
                                Rule(
                                    id = "LP-02",
                                    title = "Use-Case Placement",
                                    statement =
                                        listOf(
                                            "Stateless `operator fun invoke` use-case classes live exclusively in `:domain` (banned in `:in-*`, `:out-*`, `core-*`, and assembly).",
                                            "Use-case constructors accept only `:domain` outbound port interfaces and pure values.",
                                        ),
                                    why =
                                        "Use cases are the domain's entry points, and anywhere else they hide business logic in adapters.",
                                    check =
                                        "Konsist: where use cases live, and that none takes another. An `object` counts too. An adapter in `:out-*` that implements a contract of `:domain` or a facade with `invoke` doesn't, nor does a companion object. Left to PR Review: one that is taken behind an interface, a function type, a type alias or a holder class, set later or built inside, and all other constructor parameters.",
                                    lane = Lane.Module,
                                    fix =
                                        "Put the `operator fun invoke` class in `:domain` and give its constructor only `:domain` outbound ports and pure values.",
                                ),
                                Rule(
                                    id = "LP-03",
                                    title = "Domain Purity Allowlist",
                                    statement =
                                        listOf(
                                            "`:domain` may import only `kotlin.*`, `kotlinx.coroutines.flow.*`, `core-*`, its own package, and explicitly opted-in pure packs: `arrow.core.*` (pack `arrow`) and, when the `immutable-collections` pack is selected, `kotlinx.collections.immutable.*`.",
                                            "Strictly banned: platform/OS/UI packages, blocking I/O (`java.io.*`, `java.nio.*`), serialization frameworks, HTTP/networking clients, and DI containers.",
                                            "`Any` is no way around this: it may only be the content of a native wrapper (`ST-03`).",
                                        ),
                                    why = "A pure domain compiles and tests anywhere, with no framework in the way.",
                                    check = "`build-logic` + Konsist.",
                                    lane = Lane.Module,
                                    fix =
                                        "Replace the banned import with a `:domain` port implemented in `:out-*`, or with a `core-*` type.",
                                ),
                                Rule(
                                    id = "LP-04",
                                    title = "Pure `core-*` Effect-Freedom",
                                    statement =
                                        listOf(
                                            "`core-*` supermodules have zero `:out-*` submodules, no mutable state that outlives an operation (`ST-01`), zero I/O/UI/platform/DI/serialization imports (`LP-03`), and zero coroutine scheduling or scope primitives (`CoroutineScope`, `Dispatchers`, `launch`, `async`, `delay`, `runBlocking`, `GlobalScope`).",
                                            "Pure stateless `Flow` types/combinators (`kotlinx.coroutines.flow.Flow`, `map`, `combine`) and pure `suspend` higher-order helpers with zero scheduling or I/O side effects are permitted.",
                                        ),
                                    why = "Every zone may use `core-*`, so it has to stay pure and schedule nothing.",
                                    check = "`build-logic` + Konsist.",
                                    lane = Lane.Module,
                                    fix =
                                        "Move `:out-*` modules, effects, lasting state and scheduling out of `core-*`; keep pure functions, values, stateless `Flow` combinators and pure `suspend` helpers.",
                                ),
                                Rule(
                                    id = "LP-05",
                                    title = "Outbound Port Ownership & Isolation",
                                    statement =
                                        listOf(
                                            "Outbound port interfaces are declared in `:domain` and implemented only in `:out-*` (or `:domain` test fakes).",
                                            "`:in-*` adapters never import or invoke `:domain` outbound port interfaces directly.",
                                        ),
                                    why =
                                        "The domain owns what it needs from outside, and inbound adapters reach it only through use cases.",
                                    check =
                                        "Konsist: every name in an `:in-*` file, by import, import alias, full or nested name, of a `:domain` interface that an `:out-*` of its supermodule implements by a class, an object, an `object :` expression or a SAM constructor (`Port { }`), of the `:domain` interfaces it extends, and of `:domain` type aliases of them.",
                                    lane = Lane.Module,
                                    fix =
                                        "Declare the port interface in `:domain`, implement it in `:out-*`, and call a use case from `:in-*`.",
                                ),
                                Rule(
                                    id = "LP-06",
                                    title = "DI & Assembly Confinement",
                                    statement =
                                        listOf(
                                            "DI framework imports and module registrations (manual factories, compile-time DI, or DI DSLs) live exclusively in supermodule roots `:X`, `:app`, and library-mode `lib-*` composition roots — banned in `:domain`, `:in-*`, `:out-*`, and `core-*`, with two exceptions. Library-mode samples are free inside.",
                                            "**An adapter's `di` package:** each `:in-*` and `:out-*` module may have one package `<module package>.di`, with no packages inside it, which declares the Koin wiring of that module's own classes; the root `:X` includes it beside the wiring of `:domain`.",
                                            "It holds only top-level `val`s that are a Koin `module { }` or a qualifier, and qualifier functions such as `public fun table(name: String): Qualifier = named(name = name)`: an `expect val` typed `Module` or a qualifier type stands there too (a platform driver's module), and each of its `actual`s is such a value; no function returns a module, and no class, object, interface or type alias stands there.",
                                            "A `scope { }` stands inside a module, as Koin wants.",
                                            "**A Destination:** in a feature's `:in-presentation`, only the body of a `<Name>Destination` composable may call Koin's `koinViewModel<NameViewModel>()`; parameter defaults and nested functions may not (import `org.koin.compose.viewmodel.koinViewModel`). It may also import `org.koin.core.parameter.parametersOf` and call `parametersOf(...)` inside the lambda of `koinViewModel`; nowhere else may it import or call it, and nothing else of Koin.",
                                            "Elsewhere in an adapter nothing of Koin, and nowhere in it anything of another DI framework.",
                                            "A ViewModel's factory interface stands beside its ViewModel in `:in-presentation`; only the root module implements it.",
                                            "Every supermodule wires its own private internals inside its root `:X` so only `:in-*` contracts are visible externally.",
                                        ),
                                    why = "Wiring in one place keeps adapters plain code and the object graph visible.",
                                    check =
                                        "Konsist + DI graph verification test, over imports and full names of Koin, kotlin-inject, Metro, Dagger and Hilt, `javax.inject`, `jakarta.inject` and Kodein; Konsist also checks the shape of a `di` package: it reads the call a value starts with and the return type a function names, or else the call it returns. A module without submodules is a root of its own, so there a reviewer looks for DI outside the assembly. Left to a reviewer too: other DI frameworks, that a `di` package wires only its own module's classes, and that the root `:X` includes it.",
                                    lane = Lane.Module,
                                    fix =
                                        "Move DI code into the root `:X` or `:app`; an adapter keeps only Koin, as its own module's wiring in its `di` package (top-level module and qualifier values, qualifier functions) and as `koinViewModel` in a `<Name>Destination` of a feature's `:in-presentation`, with `parametersOf` only inside its lambda.",
                                ),
                                Rule(
                                    id = "LP-07",
                                    title = "Top-Level Routing Isolation",
                                    statement =
                                        listOf(
                                            "Global application route hierarchies and cross-feature navigation wiring live exclusively in an app module (`tier(SupermoduleTier.APP)`): `:app`, `:app-*` or a sample app such as `:sample`; in library mode a `samples:<name>` module (`tier(SupermoduleTier.SAMPLE)`) is free inside and may declare them.",
                                            "Every `feature-*` inbound adapter emits typed exit callbacks/events and never imports sibling features or global routes.",
                                        ),
                                    why =
                                        "A feature that knows another feature's routes can't be built, tested or removed alone.",
                                    check =
                                        "`build-logic` as `SM-01`, which keeps features from depending on each other or on `:app`; Konsist keeps `AppRoute` in an app module (`tier(SupermoduleTier.APP)`) or a library-mode sample (`tier(SupermoduleTier.SAMPLE)`). Left to a reviewer: other route hierarchies outside app modules and the typed exit callbacks.",
                                    lane = Lane.Module,
                                    fix =
                                        "Emit a typed exit callback from the feature and wire it to a route in an app module (`tier(SupermoduleTier.APP)`), or keep it inside a library-mode sample (`tier(SupermoduleTier.SAMPLE)`).",
                                ),
                                Rule(
                                    id = "LP-08",
                                    title = "Thin Adapters & Domain Logic Placement",
                                    statement =
                                        listOf(
                                            "Business decisions, domain invariants, and state transitions belong exclusively in `:domain`.",
                                            "Adapters apply no domain limit themselves and build no domain entity: no `:in-*` or `:out-*` code compares or clamps with a `MAX_*` or `MIN_*` constant declared in a domain type, or keeps one in a local `val`; and no `:in-*` code constructs a domain class that declares a `val id`, excluding value classes. Domain types include types in `:domain` and `core-*`.",
                                            "Inbound adapters never build a domain command; each action calls its own use case. A command is any subtype of a sealed domain type taken as a parameter by a `:domain` use case or a `*Facade` function, including query filters.",
                                        ),
                                    why = "Business rules in adapters escape the domain's tests and get written twice.",
                                    check =
                                        "Konsist follows imports and type aliases and looks in string templates. It finds calls and constructor references for command subtypes and entities in `:in-*`; for commands it reads sealed types in parameters, their type arguments and used type-parameter bounds. For limits in `:in-*` and `:out-*` it finds direct comparisons and range membership, local `val` aliases, and arguments of `take`, `takeLast`, `substring`, `coerceIn`, `coerceAtMost`, `coerceAtLeast`, `minOf` and `maxOf`. Left to PR Review: other business decisions, `.copy()`, factory functions, objects used without a constructor, a subtype taken directly rather than its sealed root, function types, and other forms of limit comparisons and clamps.",
                                    lane = Lane.Module,
                                    fix =
                                        "Move the decision into a `:domain` use case and let the adapter only translate and delegate. The domain offers functions that apply its limits, and use cases create its objects with their defaults.",
                                ),
                            ),
                    ),
            ),
    )
