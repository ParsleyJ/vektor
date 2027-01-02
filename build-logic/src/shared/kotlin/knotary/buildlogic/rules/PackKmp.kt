package knotary.buildlogic.rules

/** `.claude/rules/pack-kmp.md`. */
internal val packKmp: RuleFile =
    RuleFile(
        name = "pack-kmp",
        title = "Optional Pack: Kotlin Multiplatform (`kmp`)",
        paths =
            listOf(
                "**/*.kt",
                "**/*.kts",
                "**/build-logic/**",
            ),
        sections =
            listOf(
                element =
                    Section(
                        text =
                            listOf(
                                element =
                                    "Enable this pack for Kotlin Multiplatform projects targeting multiple platforms (JVM/Desktop, Android, iOS/Native, WasmJS/JS).",
                            ),
                        rules =
                            listOf(
                                Rule(
                                    id = "KM-01",
                                    title = "Thin `expect`/`actual` Discipline",
                                    statement =
                                        listOf(
                                            "Prefer ordinary `:domain` outbound port interfaces implemented per target over `expect`/`actual` classes.",
                                            "Restrict `expect`/`actual` strictly to thin platform primitives inside `:out-*`, `infra-*`, and `:app-*`; strictly banned in `:domain` and `core-*`.",
                                        ),
                                    why =
                                        "Ports implemented per target keep `expect`/`actual` from spreading platform code into the core.",
                                    check = "Konsist.",
                                    lane = Lane.Module,
                                    fix =
                                        "Replace `expect`/`actual` in `:domain` or `core-*` with a port interface that each target implements in `:out-*`.",
                                ),
                                Rule(
                                    id = "KM-02",
                                    title = "Platform-Safe Parsing (No Pathological Regexes in `commonMain`)",
                                    statement =
                                        listOf(
                                            "Avoid complex backtracking regular expressions in `commonMain` (they diverge on Android ICU and stack-overflow on Native and WasmJS).",
                                            "Prefer linear hand-written scanners tested with long pathological inputs across all active targets.",
                                        ),
                                    why =
                                        "Backtracking regexes behave differently per target and can overflow the stack.",
                                    check =
                                        "Konsist: literal `Regex` and `toRegex()` patterns in `commonMain` are checked for nested unbounded quantifiers and backreferences; dynamic patterns and constructor references fail. Left to PR Review: other regex APIs, performance and multi-target stress tests.",
                                    lane = Lane.Module,
                                    fix =
                                        "Replace the regex with a linear hand-written scanner, and test it with long pathological inputs on every active target.",
                                ),
                                Rule(
                                    id = "FP-06",
                                    title = "KMP Source-Set Symmetry",
                                    statement =
                                        listOf(
                                            element =
                                                "Shared logic lives in `commonMain`/`commonTest`; shared intermediate source sets (such as `jvmMain`, `appleMain`, `nonJvmMain`) hold code genuinely shared across sibling targets without duplication; platform leaf source sets (`androidMain`, `iosMain`, `desktopMain`, `wasmJsMain`) contain only thin platform bindings/actuals.",
                                        ),
                                    why = "Code that lives in the most shared source set exists only once.",
                                    check = "Gradle hierarchy convention + PR Review.",
                                    lane = Lane.Module,
                                    fix =
                                        "Move shared code up into `commonMain` or an intermediate source set, and keep leaf source sets to thin bindings.",
                                ),
                                Rule(
                                    id = "KMP-01",
                                    title = "No JVM `synchronized` in `commonMain` & Single-Threaded Target Safety",
                                    statement =
                                        listOf(
                                            "Ban `@Synchronized` and `synchronized {}` in `commonMain` (unsafe on Native/WasmJS and across `suspend`; use `Mutex` or state confinement).",
                                            "On single-threaded targets (such as WasmJS), offload heavy CPU loops to a background worker abstraction rather than blocking the UI event loop.",
                                        ),
                                    why = "`synchronized` is unsafe on Native and WasmJS and across `suspend`.",
                                    check = "Detekt + PR Review.",
                                    lane = Lane.Module,
                                    fix =
                                        "Use a `Mutex` or confine the state, and move heavy CPU loops off the event loop on single-threaded targets.",
                                ),
                                Rule(
                                    id = "KM-05",
                                    title = "Device Test Names",
                                    statement =
                                        listOf(
                                            "Names of tests that can run on Android use only letters, digits and spaces.",
                                            "Such tests are those in a folder that a device test package compiles: `androidTest`, `androidDeviceTest`, the source sets they build on, and any folder a build adds to them, such as `src/gpuTest/kotlin`.",
                                        ),
                                    why =
                                        "A test's name is a method name, and D8, which builds the device test package, refuses most punctuation in one, so the package fails to build although the tests pass on the host.",
                                    check =
                                        "Konsist, over the folders that `supermoduleGraphReport` reads from the Kotlin and Android build models and lists in its report.",
                                    lane = Lane.Module,
                                    fix =
                                        "Write the test name with letters, digits and spaces only: `` `saves a note with 2 tags` ``.",
                                ),
                            ),
                    ),
            ),
    )
