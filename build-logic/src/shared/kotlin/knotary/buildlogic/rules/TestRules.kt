package knotary.buildlogic.rules

/** `.claude/rules/tests.md`. */
internal val testRules: RuleFile =
    RuleFile(
        name = "tests",
        title = "Test Architecture, Isolation & Anti-Flake Discipline (`TS-*`)",
        paths =
            listOf(
                "**/*Test/**",
                "**/*Test.kt",
                "**/architecture-tests/**",
            ),
        sections =
            listOf(
                element =
                    Section(
                        rules =
                            listOf(
                                Rule(
                                    id = "TS-01",
                                    title = "Zero Ambient Host State",
                                    statement =
                                        listOf(
                                            "Tests never touch real user home directories, real system clocks, unseeded `Random`, real networks, or shared static mutable singletons.",
                                            "Use isolated temp dirs, `FakeClock`, and explicit logged seeds so any failure reproduces deterministically.",
                                            "No test reads the clock (`measureTime`, `measureTimedValue`, `measureTimeMillis`, `measureNanoTime`, `TimeSource.Monotonic`, `System.nanoTime`, `System.currentTimeMillis`, `Clock.System`, `Clock.systemUTC` and the other `Clock.system*`, `Instant.now`, `LocalDate.now`, `LocalTime.now`, `LocalDateTime.now`, `Date()`, `SystemClock`), whether by that name, under an import alias or in a string template, except through the helpers of the testing module `:test-clock`: `speedTest(limit) { }` passes when one of several tries is under a wide limit, `speedTest(n, k) { size -> }` when, after an untimed first run, one run at size k·n takes less than twice k runs at size n (k over 2); `giveUpAfter(duration) { }` repeats a step that must not block until it returns true, and fails only when a step that began after the time was up still returns false, so the clock only ends a hung wait and never decides a pass.",
                                            "`measured(tries) { }` returns the times of several tries for a test to report and decides nothing, so it is allowed only in device test source sets (`androidDeviceTest`, `androidInstrumentedTest`, `androidTest`), which no lane runs.",
                                        ),
                                    why =
                                        "A test that touches the host's state fails on other machines and can't be reproduced.",
                                    check =
                                        "Konsist: each clock read named above, by name, import alias or string template, in a test outside `:test-clock`, and `measured` outside a device test. Left to PR Review: home directories, unseeded `Random`, networks and shared singletons.",
                                    lane = Lane.Module,
                                    fix =
                                        "Use temp dirs, `FakeClock`, logged seeds and fakes instead of the host's state, and `speedTest { }` or `giveUpAfter(duration) { }` from `:test-clock` instead of a clock; report times only with `measured` in a device test.",
                                ),
                                Rule(
                                    id = "TS-02",
                                    title = "Shared Multi-Adapter Contract Suites",
                                    statement =
                                        listOf(
                                            element =
                                                "Whenever an outbound port has ≥2 implementations (e.g., disk " +
                                                    "filesystem vs SQLite vs in-memory fake), run one abstract " +
                                                    "`*ContractTest` suite against every implementation so " +
                                                    "semantics cannot drift.",
                                        ),
                                    why =
                                        "One contract suite for every implementation keeps their semantics from drifting.",
                                    check =
                                        "Konsist: a port with two implementations has a `*ContractTest` naming it. " +
                                            "A port named only as a collaborator counts. " +
                                            "Left to PR Review: that the suite tests the port and runs against every implementation.",
                                    lane = Lane.Module,
                                    fix =
                                        "When an outbound port has 2 or more implementations, write one abstract `*ContractTest` and run it against each of them.",
                                ),
                                Rule(
                                    id = "TS-03",
                                    title = "Mandatory Planted-Offence Negative Controls",
                                    statement =
                                        listOf(
                                            element =
                                                "Every custom `build-logic` graph/privacy check, every Detekt rule that `config/detekt/detekt.yml` switches on, every Konsist rule in `:architecture-tests`, and every formal model (when `packs/formal-tla` is enabled) must ship with a negative control proving the check fails on a real violation.",
                                        ),
                                    why = "A check that nobody has seen fail may never fail.",
                                    check =
                                        "The planted Konsist tests in `:architecture-tests:test`, which every module lane runs; `build-logic`'s planted graph, Detekt and lane offences (`./gradlew -p build-logic test`), which `./gate.sh --full` runs.",
                                    lane = Lane.Module,
                                    fix =
                                        "Add a planted offence that the check must flag and a clean case that it must pass.",
                                ),
                                Rule(
                                    id = "TS-04",
                                    title = "Zero Unanchored Skips & Zero-Flake Policy",
                                    statement =
                                        listOf(
                                            "Ban `@Ignore` / `@Disabled` / `assumeTrue` without a tracked entry in `Known`.",
                                            "A test that fails once and passes on rerun is a defect to root-cause, never rerun past.",
                                        ),
                                    why = "Skipped and flaky tests hide real failures.",
                                    check = "Konsist + PR Review.",
                                    lane = Lane.Module,
                                    fix =
                                        "Find and fix the root cause; a skip needs a tracked `Known` entry, which a person approves.",
                                ),
                                Rule(
                                    id = "TS-05",
                                    title = "Explicit Golden-Baseline Governance",
                                    statement =
                                        listOf(
                                            "Golden snapshot or deterministic parity baselines never auto-overwrite during `./gate.sh`.",
                                            "Updates require an explicit `-PupdateGoldens=true` opt-in plus human diff inspection.",
                                        ),
                                    why = "A baseline that overwrites itself stops testing anything.",
                                    check = "test harness; every lane fails when `-PupdateGoldens` is set (`FV-06`).",
                                    lane = Lane.Module,
                                    fix =
                                        "Never let `./gate.sh` overwrite a golden: update it only with `-PupdateGoldens=true` in a call that runs no lane, and have a person inspect the diff.",
                                ),
                                Rule(
                                    id = "TS-06",
                                    title = "A Fake Implements an Interface",
                                    statement =
                                        listOf(
                                            "A class or object named `Fake*` implements an interface: the port or contract it stands in for.",
                                            "It names the interface itself, or extends a class of the project's own code that does: a library class counts as implementing none, whatever it implements (`FakeFailure : Exception()`, `FakeScreen : ComponentActivity()`), so that the check gives the same answer on every classpath.",
                                        ),
                                    why =
                                        "A fake replaces a real implementation behind an interface; one that implements none replaces nothing and only borrows the name.",
                                    check = "Konsist.",
                                    lane = Lane.Module,
                                    fix =
                                        "Implement the interface that the fake stands in for, or give the class a name that says what it is (a builder, a fixture, a stub of data).",
                                ),
                                Rule(
                                    id = "TS-07",
                                    title = "Port Threading Contract",
                                    statement =
                                        listOf(
                                            element =
                                                "A port that calls back or emits says in its KDoc on which thread and how often. Its fake does the hardest thing that contract allows: another thread, several small parts, a failure halfway.",
                                        ),
                                    why = "A port's threading contract lets its callers and fakes agree on delivery.",
                                    check =
                                        "Repo trigger: an outbound port with a `Flow`, a function-typed parameter, " +
                                            "or a callback or listener member (a parameter named so, or a type named " +
                                            "`*Callback` or `*Listener`), cleared by a `Threading:` line in its KDoc " +
                                            "(annotations and `fun interface` between the KDoc and the name count) " +
                                            "and a `*ContractTest` of its module that names it, or by an approved " +
                                            "verdict. Left to PR Review: that the fake does the hardest thing the " +
                                            "contract allows.",
                                    lane = Lane.Repo,
                                    fix =
                                        "Write down a callback's thread and frequency in its KDoc and make its fake use another thread, small parts and a failure halfway.",
                                    trigger = true,
                                ),
                            ),
                    ),
            ),
    )
