package knotary.buildlogic.rules

/** `.claude/rules/pack-library.md`. */
internal val packLibrary: RuleFile =
    RuleFile(
        name = "pack-library",
        title = "Optional Pack: Published Library (`library`)",
        paths =
            listOf(
                "**/build.gradle.kts",
                "settings.gradle.kts",
            ),
        sections =
            listOf(
                element =
                    Section(
                        text =
                            listOf(
                                element =
                                    "Enable this pack for a repository that publishes modules others depend on. Their names and packages are fixed by who uses them, so the project declares what Knotary otherwise reads from a name.",
                            ),
                        rules =
                            listOf(
                                Rule(
                                    id = "LB-01",
                                    title = "Declared Modules",
                                    statement =
                                        listOf(
                                            "The `knotary { }` block of the root `build.gradle.kts` gives each module a `module(\":path\") { }` line for what its name doesn't say: `tier(SupermoduleTier.…)` (`FEATURE`, `SHARED`, `INFRA`, `CORE`, `APP`, `TESTING`, `VERIFICATION`) for a name outside the taxonomy, plus `packageName(…)`, `published()`, `uiKit()`, `sample()`, `foundation(…)`, `frontDoor(…)`; nested modules take the tier and the flags of their supermodule's line.",
                                            "Library mode is selected with `mode(KnotaryMode.LIBRARY)` in `knotary { }` and requires this pack. It recognizes flat `lib-*` modules and `samples:<name>` modules without declarations.",
                                            "The declared package takes the place of `FP-01`'s formula; everything else about that tier, `FP-02..05` included, stays as it is.",
                                            "In app mode, a module whose name follows the taxonomy (`:feature-display`, `:feature-display:in-presentation`, `:core-color`, …) may declare `packageName(…)` when it is `published()`: the declared package is then the consumer package its users import (such as `com.example.lib.compose`, without tier words), and every check that derives a package from the module path — `FP-01`, `FP-04`, the Konsist zone classification, `LP-05` and the rest — works from it.",
                                            "In app mode a nested module whose consumer package differs from its supermodule's declares its own `packageName(…)`; without one it takes its supermodule's declared package as its base and adds its zone's suffix, exactly as `FP-01`'s formula adds the role (`:feature-display` declaring `com.example.lib` gives `:feature-display:domain` the canonical package `com.example.lib.domain`).",
                                            "In library mode, a public module (a `lib-*` root, a `feature-*` root or one of its `:in-*` submodules, a `core-*` module) may declare `packageName(…)` without the `published()` flag; an internal module behind a lib keeps `FP-01`'s formula, and declaring `packageName(…)` on it fails the graph check as `LB-01`.",
                                            "This block is the only list: `build-logic` reads it and writes `build/generated/knotary/modules.tsv` for `:architecture-tests` and `gate.sh`, and a `module(…)` for a module that doesn't exist fails the build.",
                                        ),
                                    why =
                                        "Declared modules let names that can't follow the taxonomy still get their tier's checks, and published modules fix the package their consumers import, so a restructuring of module names breaks no one.",
                                    check =
                                        "`build-logic` as `SM-01` + Konsist; in library mode `build-logic` also fails `packageName(…)` on an internal module as `LB-01`.",
                                    lane = Lane.Module,
                                    fix =
                                        "Give the module a `module(\":path\") { }` in the `knotary { }` block with its `tier(…)` and `packageName(…)`; a published module whose name follows the taxonomy declares its consumer package the same way, and in library mode only a public module declares one.",
                                ),
                                Rule(
                                    id = "LB-02",
                                    title = "Published Modules Pass On Only What They Show",
                                    statement =
                                        listOf(
                                            "A published module checks `api(...)` in both directions: every type in its public API must come from a dependency that its consumers can see (the missing `api(...)` direction), and every direct `api(...)` dependency must be shown by the public API or by the source text (the other direction). `api(...)` on another module is the exception to `KM-03`; everything else stays `implementation(...)`.",
                                            "The owner of a type is the resolved compile artifact that contains its class, transitive artifacts included. A type from a transitive dependency (for example `PaddingValues` from `foundation-layout` reached through `foundation`) must be visible through a direct `api(...)` dependency: either `api(...)` on the artifact that contains it, or `api(...)` on a direct dependency whose transitive closure contains it and no other direct `api(...)` dependency's closure does. A missing dependency is an offence that names the type and its owning compile artifact; a type whose owner cannot be determined is an offence naming the type too. Built-ins, the Kotlin stdlib, the JDK and the Android platform need no `api(...)` dependency.",
                                            "Both directions cover project dependencies and external (`group:name`) dependencies. With a JVM or Android target, compiled signatures decide: the module's compiled classes give the public and protected Kotlin declarations from their metadata (supertypes, type parameter bounds, properties, parameters, returns, receivers, type arguments and expanded typealiases), and the bytecode gives their annotations and plain Java public signatures. For a project without a JVM or Android target, only the source-text check applies.",
                                            "Limits: the source-text check stays for what compiled signatures miss or do not decide: code inside public inline bodies, typealiases and annotations; a use found there counts as shown. Kotlin klib metadata ownership is not read, and annotations with source retention cannot be seen in compiled classes. For an `api(...)` dependency that the compiled API does not show, `supermoduleGraphReport` passes the source check the package names of the dependency's classes (read from the artifact), so the source text can show external `api(...)` dependencies too.",
                                            "This check applies in app mode when the `library` pack is present, as well as in library mode. It runs in the module lane and needs no committed API dump file.",
                                        ),
                                    why =
                                        "Users of a library should get every dependency its API needs, and no dependency its API does not use.",
                                    check =
                                        "`build-logic` as `verifyPublishedApi` (in the module lane and `gate`): the missing `api(...)` direction fails it, naming the type and its owner; the reverse direction writes the unproven `api(...)` edges to `supermoduleGraphReport`, and `:architecture-tests` `PublishedApiTest` checks them against the source text (`LB-02`), with package names from the artifact's classes for external dependencies. `build-logic` also checks `KM-03`.",
                                    lane = Lane.Module,
                                    fix =
                                        "Declare `api(...)` on every dependency whose type appears in the module's public API, and only on dependencies that the public API or the source check shows; make the rest `implementation(...)`. For a missing transitive type, declare `api(...)` on the artifact that contains it or on the direct dependency that exposes it. Keep the source check satisfied for inline bodies, typealiases and annotations.",
                                ),
                                Rule(
                                    id = "LB-03",
                                    title = "Published Means Used",
                                    statement =
                                        listOf(
                                            element =
                                                "A published module isn't an orphan and no demotion candidate (`SM-06`), even if nothing in the repository depends on it.",
                                        ),
                                    why = "A published module's users live outside the repository.",
                                    check =
                                        "`build-logic` as `SM-06`, which leaves `published()` modules out. Left to a reviewer: whether a module marked `published()` is published.",
                                    lane = Lane.Module,
                                    fix =
                                        "Mark a module that is published `published()` in the `knotary { }` block; one that isn't stays under `SM-06`.",
                                ),
                                Rule(
                                    id = "LB-04",
                                    title = "Flat Published UI Kits",
                                    statement =
                                        listOf(
                                            "A published `infra` module marked `uiKit()` may be one flat Gradle module without `:in-*`, `:domain` and `:out-*`, because splitting it would publish its private parts.",
                                            "What those submodules would hold then lives in packages of its own, named owners of lasting state (`ST-01`) included, and stays `internal`.",
                                        ),
                                    why = "Splitting a published UI kit would publish its private parts.",
                                    check = "`explicitApi()` + PR Review.",
                                    lane = Lane.Module,
                                    fix =
                                        "Keep the kit one module, with `internal` packages for what its submodules would hold.",
                                ),
                                Rule(
                                    id = "LB-05",
                                    title = "Sample Apps & Shared Test Helpers",
                                    statement =
                                        listOf(
                                            "In app mode, a sample app is `tier(SupermoduleTier.APP)` and `sample()`, with all its nested modules (`:sample:shared`).",
                                            "In app mode it is built like every other app: `:app` keeps no state (`ST-01`), and its screens live in a feature.",
                                            "In library mode, a sample is `samples:<name>`: it may have nested modules and packages freely, and depends only on `lib-*` and test helpers in test configurations. Inside a sample no screens-in-a-feature review and no `ST-01` demand applies; only its outgoing edges are graph-checked, and the code-level rules still apply.",
                                            "In both modes, test helpers that several modules share live in a module with `tier(SupermoduleTier.TESTING)`; only test configurations depend on it, or take its folder as test sources.",
                                        ),
                                    why =
                                        "Sample apps and shared test helpers follow the same rules, so they teach no exceptions.",
                                    check =
                                        "`build-logic` as `SM-02` + Konsist as `ST-01`, which leaves library-mode `samples:<name>` alone. In app mode, left to a reviewer: screens outside a feature.",
                                    lane = Lane.Module,
                                    fix =
                                        "In app mode mark the sample `tier(SupermoduleTier.APP)` and `sample()` and put its screens in a feature; in library mode use `samples:<name>`; in both modes move shared test helpers into a `tier(SupermoduleTier.TESTING)` module.",
                                ),
                                Rule(
                                    id = "LB-06",
                                    title = "Public and Internal Published Modules",
                                    statement =
                                        listOf(
                                            "In library mode every module behind a `lib-*` is published. Public API is derived from the tiers, with no new DSL: `lib-*` roots, `feature-*` roots and their `:in-*` submodules, and `core-*` modules. Every other module behind a lib is internal.",
                                            """Every published module's `MavenPublication.artifactId` uses its module path flattened with dashes (`feature-parse-domain`), unless a `lib-*` root declares `artifactName("parse")`. An optional root `artifactPrefix("acme-")` precedes every artifact, including the BOM, with a nonempty name after it. Names contain lowercase letters and digits in groups separated by single hyphens; they cannot end in `-internal`. Prefixes start with a lowercase letter or digit and contain lowercase letters, digits and hyphens, with at most one trailing hyphen. Public artifact IDs cannot end in `-internal`. Artifact IDs must be unique.""",
                                            "An internal module adds the artifact-level `-internal` suffix after the target suffix on every publication (`feature-parse-domain-internal`, `feature-parse-domain-jvm-internal`). `archivesName` or renaming only the root publication does not work.",
                                            "Public modules get Kotlin ABI validation (`abiValidation()`) and their `gate` checks it with `checkKotlinAbi`; internal modules get no API dump. `updateKotlinAbi` writes the dump and `checkKotlinAbi` reads it, so they run in separate Gradle invocations, and no gate lane may plan `updateKotlinAbi`.",
                                            "Every module behind a lib must be published: a module with no Maven publication fails the gate, naming the module.",
                                            "In library mode a public module may declare `packageName(…)` (`LB-01`); an internal one keeps `FP-01`'s package formula.",
                                        ),
                                    why =
                                        "Gradle metadata names child modules and KMP klibs can't be merged, so publishing only the libs doesn't work; yet only the public API surface is a compatibility promise, and an internal artifact must not look like public API.",
                                    check =
                                        "`build-logic` as `verifyPublishedModules` (in `staticChecks`, `gate` and every module's `gate`): configured or flat module-path `artifactId` on every publication, no duplicate artifact IDs, the `-internal` suffix on every MavenPublication of an internal module, every module behind a lib published, Kotlin ABI validation on public modules only and wired into `gate`, and no lane together with `updateKotlinAbi` (`FV-06`); `verifySupermoduleGraph` as `LB-01` for internal package declarations.",
                                    lane = Lane.Module,
                                    fix =
                                        "Keep public modules to lib roots, feature roots and their `:in-*`, and cores. Let Knotary suffix every internal publication with `-internal`, enable ABI validation only on public modules, write dumps with `./gradlew :<m>:updateKotlinAbi` in a Gradle call of its own (never with `checkKotlinAbi` or a lane), and publish every module behind a lib.",
                                ),
                                Rule(
                                    id = "LB-07",
                                    title = "The BOM Lists Every Published Artifact",
                                    statement =
                                        listOf(
                                            "The project's BOM is a `java-platform` module. Every published artifact of the build is listed among its constraints, including target artifacts: for example `com.example:lib-svg:1.0`, `com.example:lib-svg-jvm:1.0` and `com.example:feature-svg-domain-jvm-internal:1.0`.",
                                            "The `verifyPublishedModules` gate check fails naming each published artifact that no BOM constraint lists at its published version; a BOM's own publication is not a constraint of itself.",
                                        ),
                                    why =
                                        "A consumer that takes the BOM gets one version for every artifact of the library; a missing constraint leaves a target or internal artifact without its version.",
                                    check =
                                        "`build-logic` as `verifyPublishedModules` in `staticChecks` and `gate`, which fails naming every published artifact that no `java-platform` BOM constraint lists at its published version.",
                                    lane = Lane.Module,
                                    fix =
                                        "Add a constraint for every artifact the check names to the BOM's `dependencies { constraints { api(\"group:artifact:version\") } }`, target artifacts included.",
                                ),
                            ),
                    ),
            ),
    )
