package knotary.buildlogic.rules

/** `.claude/rules/04-verification.md`. */
internal val verification: RuleFile =
    RuleFile(
        name = "04-verification",
        title = "Verification, Property Testing & Rule Governance (`FV-*`, `GV-*`)",
        sections =
            listOf(
                Section(
                    heading = "Verification Rules (`FV-*`)",
                    text =
                        listOf(
                            element =
                                "*(Formal protocol model checking via Kotlin Protocol DSL → TLA+ / TLC / Apalache [`FV-01`] lives in the optional `packs/formal-tla/` pack.)*",
                        ),
                    rules =
                        listOf(
                            Rule(
                                id = "FV-02",
                                title = "Mandatory Property-Based Tests",
                                statement =
                                    listOf(
                                        element =
                                            "Every pure algebraic invariant in `core-*` and pure stateful-planning logic in `:domain` must have property-based tests (Kotest property) asserting laws and degenerate-input safety.",
                                    ),
                                why = "Laws checked over generated inputs find the edge cases that examples miss.",
                                check = "`./gate.sh`.",
                                lane = Lane.Module,
                                fix =
                                    "Add a Kotest property test (`*PropertyTest.kt`) for each law and for degenerate inputs.",
                            ),
                            Rule(
                                id = "FV-03",
                                title = "Build-Generated Code & Cross-Target Parity Gates",
                                statement =
                                    listOf(
                                        element =
                                            "Every build-time codegen task (`build-logic`) and cross-target deterministic parity invariant (evaluators, serializers, golden outputs) must run automated verification in `./gate.sh` (fast lane on every PR, full target matrix on `--full`).",
                                    ),
                                why =
                                    "Generated code and cross-target outputs drift silently unless the gate compares them.",
                                check = "`./gate.sh`.",
                                lane = Lane.Repo,
                                fix =
                                    "Add a verification task for the generator or the parity invariant and make `./gate.sh` run it.",
                            ),
                            Rule(
                                id = "FV-04",
                                title = "Rulebook & Harness Honesty",
                                statement =
                                    listOf(
                                        "Every rule ID cited in `build-logic`, in `:architecture-tests` or in a reason of `config/detekt/detekt.yml` must exist in the rule registry (`GV-02`).",
                                        "A rule whose check names Konsist, `build-logic` or Detekt is cited by at least one check, or its check borrows rules that are (\"`build-logic` as `SM-06`.\"); otherwise its check says Review. A comment, a fixture of `RulebookIntegrityTest` or a Detekt rule that is switched off cites nothing.",
                                        "A check whose text starts with `Review` is not mechanical, unless the rule is a trigger: a word such as `test` in it does not make it mechanical.",
                                        "A rule with no mechanical check passes only when its ID is named in the review-only checklist: the \"Review-only checklist\" of `gate.sh`, or the optional hand-kept `config/knotary/review-checklist.txt`, whose lines `gate.sh` appends to that checklist. `RuleCoverageTest` counts an ID named there as named, and `GateReviewChecklistTest` validates its IDs like those in `gate.sh`. Without that file nothing changes. It is not a Knotary file: `tools/knotary-diff.sh` does not report it.",
                                        "Every Konsist scan must assert a non-empty file scope.",
                                        "`Known` exact-count ledgers (`KnownEntries.kt` for Konsist, `config/detekt/known.txt` for Detekt) must fail on count increase, count decrease, or zero (a `planned: ` entry only on increase and on its full count, `GV-01`), proved by `KnownAndBlankTest` and `DetektLedgerTest`.",
                                        "Detekt must see code as the compiler does: a compiler error during its analysis fails the build, and so does a compilation without libraries.",
                                        "`TooManyFunctions` counts only functions that aren't private: a class keeps its helpers private instead of spreading them over files.",
                                        "No code goes unseen: every Kotlin module applies `knotary.lint` (Detekt, ktlint and its `gate` task), its `gate` runs its tests if it has any that need no device, and every production file belongs to a module with a known tier, so a module's folder is its Gradle path and the root project holds no code.",
                                        "`build-logic` follows the code rules (`K-*`, `GL-*`) like any module, and every module's `gate` runs the gate of `build-logic` too.",
                                        "The tests of `build-logic` take longer than a minute, so only `./gate.sh --full` runs them.",
                                    ),
                                why =
                                    "A rulebook that cites missing rules or leaves code unseen teaches everyone to ignore it.",
                                check = "`:architecture-tests` + `build-logic`.",
                                lane = Lane.Module,
                                fix =
                                    "Cite only rule IDs that the registry holds, have every rule whose check names a tool cited by at least one check (or borrow, or say Review), name review-only rules in the checklist or `config/knotary/review-checklist.txt`, keep every scan's scope non-empty and every ledger count exact, and apply `knotary.lint` to every Kotlin module.",
                            ),
                            Rule(
                                id = "FV-05",
                                title = "Third-Party License Hygiene",
                                statement =
                                    listOf(
                                        "Every third-party dependency on a module's runtime or test runtime classpath, and on `coreLibraryDesugaring`, must have one of these SPDX licenses: `Apache-2.0`, `MIT`, `BSD-2-Clause`, `BSD-3-Clause`, `EPL-2.0`. Nothing else is allowed. `EPL-1.0` is allowed only on a test classpath (a configuration of a test source set, `androidDeviceTest` included), never on a runtime classpath.",
                                        "Its license is read from its POM (`<licenses>`) resolved by Gradle's artifact query (cached, or downloaded unless `--offline` is given), mapping the license name to an SPDX ID — or its URL, only when the name is empty — and following `<parent>` when the POM inherits its license. A dependency offered under several licenses passes when at least one is allowed, and `NOTICE` names the allowed ones. A dependency with no license metadata, or a name the map does not know, fails with its coordinates: read its license and add its name to `NAMED` (or its URL to `BY_URL`) in `build-logic/src/main/kotlin/knotary/buildlogic/LicenseCheck.kt`, in a `GV-01` rule PR; a name that can't be mapped is never guessed.",
                                        "An unresolved dependency fails with its coordinates and Gradle's reason, and so does a POM that can't be fetched. A local file (`files(...)`, `fileTree(...)`) fails with its path: it has no POM, except files that a task of this build makes and folders inside the build directory of a project of this build. An existing folder there is skipped; a missing path is skipped only when its name has no extension. A module with a Kotlin or Android target for which no runtime or test configuration matched fails naming the target. An `npm(...)` dependency fails with a message: FV-05 checks Maven POMs only.",
                                        "Build tools are out of scope: Gradle plugins, Detekt, ktlint, TLC/Apalache and anything only on a tool or plugin classpath.",
                                        "`NOTICE` at the repository root lists every such dependency with its coordinates and SPDX ID. The OS-specific part of `compose.desktop.currentOs` coordinates is written as `<platform>` in `NOTICE` (the license is still checked for the artifact that was resolved), so `NOTICE` is the same on macOS, Linux and Windows. It is generated by `./gradlew writeNotice`, carries the `GV-03` header, is committed, and the check fails when it is out of date. Knotary itself is Apache-2.0 (`LICENSE`).",
                                        "A project's own credits, which no POM knows, go in an optional hand-kept `config/knotary/notice-credits.txt`: `./gradlew writeNotice` appends that file after the dependency list under the one-line heading `# Project credits`, and `verifyLicenses` compares the whole result. Without the file, `NOTICE` is the dependency list alone, byte for byte.",
                                        "The check runs in the `repo` lane (`./gate.sh`), from the root `gate`. It reads the project's own dependencies, so a project that adopts Knotary gets the same check. Host tests run on the JUnit Platform (`useJUnitPlatform()`); JUnit 4 (`org.junit.Test`, `org.junit.runner`) is refused outside device tests, where it remains possible.",
                                    ),
                                why = "One unapproved license can make the whole project impossible to ship.",
                                check =
                                    "`./gradlew :verifyLicenses`, which the root `gate` and `./gate.sh` run: `build-logic` waits for `gradle.projectsEvaluated`, resolves every module's runtime, test runtime and `coreLibraryDesugaring` configurations, reports unresolved dependencies, local files, unmatched targets and `npm(...)` dependencies, reads each dependency's POM through Gradle's artifact query, follows `<parent>` when needed, maps license names (or URLs when a name is empty) to SPDX IDs, allows only the five IDs above (and `EPL-1.0` only on a test classpath), and fails on an unreadable or unapproved license with its coordinates; it also fails when `NOTICE` differs from the generated text. `build-logic`'s `LicenseCheckTest` and `LicenseGateTest` prove each case with a planted POM or module; Konsist refuses JUnit 4 in host tests.",
                                lane = Lane.Repo,
                                fix =
                                    "Use a third-party library only under an approved license; after changing dependencies run `./gradlew writeNotice` and commit `NOTICE`; for an unknown name, read its license and add its name to `NAMED` in `LicenseCheck.kt` in a `GV-01` rule PR, never guess; use JUnit 5 on host tests.",
                            ),
                        ),
                ),
                Section(
                    heading = "Check Lanes (`FV-06`)",
                    text =
                        listOf(
                            element =
                                "A lane is a moment and the one command that runs its checks. `<m>` is a module's Gradle path.",
                        ),
                    table =
                        Table(
                            columns = listOf("Lane", "Moment", "Command", "Must pass", "Cannot"),
                            rows =
                                listOf(
                                    listOf(
                                        "`edit`",
                                        "while working",
                                        "`${Lane.Edit.command}` (`detektFix`, then `ktlintFormat`: names, braces, unused imports, format)",
                                        "nothing",
                                        "count as a check; touch goldens or ledgers",
                                    ),
                                    listOf(
                                        "`module`",
                                        "before push",
                                        "`${Lane.Module.command}`",
                                        "`ktlintCheck`; typed Detekt; host compile and tests (Android: `compileAndroidMain`, `testAndroidHostTest`, `lintAndroidMain`); `:verifySupermoduleGraph` (without orphans); `:verifyIgnoredSources`; `:architecture-tests:test` (without the trigger tests); `build-logic` `:gate`",
                                        "write files; pass by running only part of the list",
                                    ),
                                    listOf(
                                        "`repo`",
                                        "before merging",
                                        "`${Lane.Repo.command}`",
                                        "`GV-01`; the `GV-02` tracked-Markdown ban; the static checks of every module (`staticChecks`), then the module lane for every module (`gate`); `verifyLicenses` (`FV-05`); `SM-06` orphans; the trigger tests (`triggers`); TLC; Apalache when `formal-verification/` or a test source changed; version agreement",
                                        "write files; run against a base it can't find",
                                    ),
                                    listOf(
                                        "`full`",
                                        "nightly, before a release",
                                        "`${Lane.Full.command}`",
                                        "`repo`; every target (iOS simulator, wasmJs); `build-logic` tests; Apalache every time; device test packages built with no phone (`assembleAndroidTest`); golden and parity tests (`FV-03`)",
                                        "write files; update goldens (`-PupdateGoldens` belongs to no lane)",
                                    ),
                                ),
                        ),
                    rules =
                        listOf(
                            element =
                                Rule(
                                    id = "FV-06",
                                    title = "Check Lanes",
                                    statement =
                                        listOf(
                                            "1. Every check in a lane must pass: excluding one of its tasks with `-x` fails the lane.",
                                            "2. Each lane includes the one before it.",
                                            "3. Only `edit` writes files, in a Gradle call of its own: a call that plans a writing task (`fix`, `ktlintFormat`, `detektFix`, `writeRules`, `writeCookbook`, `writeNotice`, `updateKotlinAbi`, `updateLegacyAbi`) beside a checking one (`gate`, `gateFull`, `check`, a test, `ktlintCheck`, `detekt`, `checkKotlinAbi`, `checkLegacyAbi`) fails.",
                                            "4. No lane updates goldens, ledgers or baselines: `gate`, `gateFull` and `./gate.sh` fail when `-PupdateGoldens` is set.",
                                            "5. In a lane, static checks (ktlint, Detekt, the graph check, the ignored-file check, Konsist) run first with `--continue`, and tests run only once they pass; a test task called on its own waits for none of them.",
                                            "6. The project's `CLAUDE.md` maps lanes to moments, and briefs name a lane.",
                                            "7. Every checking lane fails at once on a Git-ignored file under `src/`, naming each: \"delete it or track it\".",
                                            "A project may add a check to a lane or move one earlier, never later or out.",
                                        ),
                                    why =
                                        "A check that runs at an agreed moment, in full and without writing, gives the same answer to everyone who runs it.",
                                    check =
                                        "The lanes themselves: a call fails at once on `-x`, `-PupdateGoldens` or a writer beside a checker, and `verifyIgnoredSources` names each ignored file. `build-logic`'s `LanesTest` (Gradle TestKit, with the configuration cache) plants each offence: an orphan, a static failure before a test (also without `org.gradle.continue`), a test called on its own, `-x`, `-PupdateGoldens`, a writer beside a checker (also in `build-logic`), an ignored file, a trigger test, a device test package; `GateTest` proves that `./gate.sh` runs the static checks first, each call with `--continue`, and fails without its base.",
                                    lane = Lane.Module,
                                    fix =
                                        "Run `./gradlew :<m>:fix` in a call of its own, then the lane that the moment names, whole.",
                                ),
                        ),
                ),
                Section(
                    heading = "Governance Rules (`GV-*`)",
                    rules =
                        listOf(
                            Rule(
                                id = "GV-01",
                                title = "Rule-Change Isolation (Dedicated PR Only)",
                                statement =
                                    listOf(
                                        "Any change to rules or enforcers must be submitted in its own dedicated PR with zero production-code changes.",
                                        "  - **Rules and enforcers:** `.claude/rules/**`, `packs/**`, `cookbook/**`, `CLAUDE.md`, `AGENTS.md`, `build-logic/**`, `architecture-tests/**`, `test-clock/**` (`TS-01` leaves it out), `config/detekt/**`, `.editorconfig`, `gate.sh`, modules declared `tier(SupermoduleTier.VERIFICATION)`, and new counted exceptions.",
                                        "  - **Production code:** `feature-*`, `shared-*`, `infra-*`, `core-*`, `app`, `app-*`, and the folders of modules that the `knotary { }` block of `build.gradle.kts` declares in one of these tiers.",
                                        "  - **Counted exceptions** (`KnownEntries.kt`, `config/detekt/known.txt`) may shrink in any PR. They may also move along with code, as long as the rule's total over all places doesn't grow. A place that goes down is always a move, even when the rule's total grows.",
                                        "  - **A new exception takes two PRs.** The first only announces it: its reason starts with `planned: `, and it may count more than there is. The code comes in the second. There `planned: ` goes, and the count is exact. An exception for code that is there already is exact at once.",
                                        "  - **A person approves every new exception.** An agent never adds or raises one by itself. It asks, naming the rule, the place and the reason, and writes the answer at the end of the reason: `approved by <name> <yyyy-mm-dd>`, which starts the reason or follows `, `. The name must stand in the `approvers` list of `KnownEntries.kt` (`val approvers = setOf(...)`), so adding a name is a rule change. An approval counts once: a raised count needs one that the base never had for that rule. A second yes on the same day is `approved by <name> again <yyyy-mm-dd>`.",
                                        "  - **An independent judge may approve a judgment-trigger verdict.** The `knotary-arch-decision-judge` skill runs as a subagent in a fresh session with no shared conversation history and records its approval with `verdict`. Its reason starts `approved by judge:knotary-arch-decision-judge <yyyy-mm-dd> case:<hash>: `; the hash binds the rule, the place and the current content — on a module place of `SM-06` or `SM-07` only the module's build file, so an ordinary code edit does not lapse the approval — and a mismatch requires a new judgment. The gate checks the fingerprint only, not who judged or independence; the PR reviewer checks every new judge approval listed by `gate.sh`. Old findings and new or raised counts on rules without a judgment trigger remain person-signed exceptions.",
                                        "  - **A signed verdict may ship with its code.** For a rule with a judgment trigger — its check heading in the committed `.claude/rules/*.md` ends in `lane, trigger)` — a new entry in `KnownEntries.kt` (a place the base does not have, with the exact count) with a person-signed reason or an independent judge's case-bound approval, and whose path is among the pull request's changed files, does not count as a rule change: it may ship in the same pull request as the production code it covers. A place that names a module (`:a:b`) counts as its folder (`a/b/`), and the verdict ships when a changed file lies under it. An entry announced with `planned: ` never takes this path. For a rule with a judgment trigger a raised place is always an added exception, never a moved one, so a renamed file needs a new signature. The reason must name what the offence names — the function, slot, module or type it quotes — or the trigger fails, naming the uncovered finding. Everything else still counts as a rule change: `config/detekt/known.txt`, an entry for a rule without a trigger, an unapproved entry, a raised count on an existing entry, and an entry for a path the pull request does not touch.",
                                        "  - The `knotary { }` block of `build.gradle.kts` describes modules and changes along with them. Only a module that becomes `TESTING` or `VERIFICATION` there is a change to the rules, because the checks then leave it out. The gate reads the target branch's block as text, so such a module has a `module(\":path\")` call of its own with its path written out.",
                                        "  - A project's **first Knotary PR** may change rules and code together: that check stays off while the target branch has no Knotary rules. A person still approves its whole list of exceptions.",
                                        "  - A PR that **raises Knotary's version** may change rules and code together too: `knotary.version` in `gradle.properties` goes up, and the gate names both versions. The first line of `AGENTS.md` (`# Agent Entry Point (Knotary v<version>)`) and `skills/knotary/SKILL.md` name the same version as `knotary.version`, or the gate fails and names the file that differs. A base without a version counts as older. A person still approves every added exception, and a reviewer checks that the rules are Knotary's own.",
                                    ),
                                why =
                                    "Rules changed together with code can be bent to fit that code without anyone noticing.",
                                check =
                                    "`./gate.sh`, which lists the new and the moved exceptions and the signed verdicts that ship with their code, reads the rules with a judgment trigger from the check headings that end in `lane, trigger)` in the committed `.claude/rules/*.md` (`GV-02`), and compares the three versions, and `:architecture-tests` + Detekt's ledger for the counts. Left to a reviewer: whether the person really said yes to this count, and a `planned: ` that stays because less came than was announced. `gate.sh` compares with `KNOTARY_BASE_REF`, else the base GitHub names in `GITHUB_BASE_REF`, else the default branch. Set `KNOTARY_BASE_REF=origin/<branch>` for a PR onto another branch. A base that is named but not in the clone fails the gate, so CI has to fetch the history: `fetch-depth: 0`.",
                                lane = Lane.Module,
                                fix =
                                    "Put rule, enforcer and new-exception changes in their own PR without production code, unless it is a project's first Knotary PR or raises `knotary.version`; announce a new exception with `planned: ` before its code, and ask a person before adding or raising one; an exception may shrink, or move with its code while the rule's total over all places doesn't grow, in any PR; a judgment-trigger verdict may be signed by a person or by the independent judge via `verdict`, and may ship in the pull request of the code its path names.",
                            ),
                            Rule(
                                id = "GV-02",
                                title = "Single Authority & Anti-Drift Routing",
                                statement =
                                    listOf(
                                        "The rule registry is the sole canonical source of normative rules: Knotary's in `build-logic/src/shared/kotlin/knotary/buildlogic/rules/`, a project's own in `build-logic/convention/src/shared/kotlin/`.",
                                        "`.claude/rules/*.md` and `packs/*/rules/*.md` are generated from it with `./gradlew writeRules` (no separate `docs/architecture.md`, no `docs/adr/`).",
                                        "A project's own rules are a `ProjectRules` in `:convention`, registered as a service, and are generated to `.claude/rules/project-*.md`.",
                                        "Their checks live in `:convention` and in `architecture-tests/src/test/kotlin/knotary/architecture/project/`.",
                                        "Each takes an ID prefix that Knotary doesn't use.",
                                        "A project rule may only add to or tighten a Knotary rule, never relax one.",
                                        "The project tracks Markdown only in root `README.md`, `CLAUDE.md`, `AGENTS.md`, generated files (`GV-03`), and `skills/*/SKILL.md` or `.claude/skills/*/SKILL.md`. Any other tracked or new Markdown (`.md`, `.markdown`, `.mdx`, `.adoc` or `.rst`, in any letter case) fails `./gate.sh`; move it into the rule registry or into KDoc. Both skill folders' names (rule IDs, tasks, paths and packs) are checked too.",
                                        "`CLAUDE.md` holds only minimal operational commands (~25–35 lines).",
                                        "`AGENTS.md` routes coding agents to `CLAUDE.md` and lists every file in `.claude/rules/*.md`.",
                                        "`:architecture-tests` fails if any `.claude/rules/*.md` file is missing from `AGENTS.md`.",
                                    ),
                                why = "With one source for the rules, nobody follows a stale copy.",
                                check =
                                    "`:architecture-tests`, which also fails when a generated rule file differs from what the registry writes and when a project rule takes a prefix of Knotary's; `./gate.sh` also refuses tracked or new Markdown outside the allowlist, naming `GV-02`. Left to a reviewer: that a project rule only adds or tightens.",
                                lane = Lane.Module,
                                fix =
                                    "Edit a rule only in the registry, run `./gradlew writeRules`, and list every rule file in `AGENTS.md`. Put prose in the rule registry or KDoc, not in tracked Markdown outside the allowlist (`GV-02`); a project adopting Knotary moves any other tracked Markdown into the registry or KDoc before its first gate.",
                            ),
                            Rule(
                                id = "GV-03",
                                title = "Zero Hand-Maintained Inventories & Generated-Code Quarantine",
                                statement =
                                    listOf(
                                        "Never hand-list repository files, fakes, or generated models in Markdown (point to directories or generate reports).",
                                        "Generated sources live under `build/generated/`, carry a `// GENERATED — DO NOT EDIT` header, and are never committed.",
                                        "The one exception is a Kotlin file that holds only data, made by a tool of the project's own: it lies in a folder `generated/` of its module, and its first line is a header that names the generator by its path in the repository: `// GENERATED by tools/font/pack.py — DO NOT EDIT`.",
                                        "A committed generated file is in the writers' one list (`writtenFiles` in `build-logic/src/shared/kotlin/knotary/buildlogic/rules/WrittenFile.kt`), so a test compares it with what its writer renders now. A data-only Kotlin file is no exception: the writers' list is required, and the data-only shape is an extra condition. For that file, every property initializer is literal data — `null`, a number with an optional sign or leading decimal point (`+1`, `.5f`), a string without a template (`\$` followed by a letter, `_`, a backtick or `{`; a raw string may end in a quote), or a call to `listOf`, `setOf`, `mapOf`, `arrayOf`, a primitive or unsigned `*ArrayOf`, `emptyList`, `emptySet`, `emptyMap`, `Pair` or `to` (`listOf<Int>(1)`, `emptyList()`, `uintArrayOf(1u)`), with optional type arguments, whose arguments are literal data in turn and may end in a trailing comma — and nothing else is declared: no `var`, no delegate, no getter, no function, class or `init` block. Comments and KDoc are taken out first, `@file:` annotations are allowed, an `object` may hold such properties, and its supertypes take no arguments and no `by`.",
                                        "The limit on long lines, the checks of names and the one of magic numbers (`K-07`) leave it out.",
                                        "A generated document may be committed too, when its first line, after any frontmatter, is a header that names its generator by its path in the repository (`<!-- GENERATED by <path> — DO NOT EDIT -->` in Markdown) and it is in the writers' one list, so a test fails when it is out of date.",
                                        "`NOTICE` is generated by `./gradlew writeNotice` and committed with a `GENERATED` header. It is named in `separatelyCheckedFiles` in `WrittenFile.kt`, not in the writers' list, because its text needs Gradle's dependency resolution; its staleness check is `./gradlew verifyLicenses` (`FV-05`), which fails when it is out of date.",
                                        "A project may commit its own generated files by listing them in the optional hand-kept `config/knotary/generated-files.txt`, one `<file> <script>` per line (repo-relative, `#` comments and blank lines allowed): a listed file counts as being in the writers' list. The gate fails when a listed file or script does not exist, the file's header does not name exactly that script, or a line is malformed, and a listed Kotlin file must still be data-only in a `generated/` folder. The code is assumed honest: no regeneration, no hash, no check against hand edits. Without the list file nothing changes. It is not a Knotary file: `tools/knotary-diff.sh` does not report it.",
                                    ),
                                why =
                                    "Hand-kept lists rot, and generated files edited by hand drift from their generator.",
                                check =
                                    "`WrittenFilesTest`: every file in the writers' one list matches what its writer renders now. `GeneratedFilesTest` (Konsist and `git ls-files`): the header, that the generator's path exists in the repository, and that in a Kotlin file under `generated/` every property initializer is literal data — a literal (`null`, `+1`, `.5f`), a string without a template (`\$` followed by a letter, `_`, a backtick or `{`; a raw string may end in a quote), or a call to `listOf`, `setOf`, `mapOf`, `arrayOf`, a primitive or unsigned `*ArrayOf`, `emptyList`, `emptySet`, `emptyMap`, `Pair` or `to` (`listOf<Int>(1)`, `emptyList()`, `uintArrayOf(1u)`) with optional type arguments, whose arguments are literal data in turn and may end in a trailing comma — with comments and KDoc taken out first and `@file:` annotations allowed; every tracked or new file whose first line (after any frontmatter) is a `GENERATED by` header is in that list or in `separatelyCheckedFiles` (only `NOTICE`, checked by `verifyLicenses`), and every tracked or new file under `generated/` is `.kt` or writer-listed Markdown with a valid generator header. It also reads a project's optional `config/knotary/generated-files.txt` and fails when a listed file or script does not exist, a listed file's header does not name exactly its listed script, a line is malformed, or a listed Kotlin file is outside a `generated/` folder.",
                                lane = Lane.Module,
                                fix =
                                    "Point to a directory or generate the list; keep generated sources under `build/generated/` with the header and uncommitted, except a file in the writers' one list whose header names its generator by its path in the repository: a data-only file in a `generated/` folder, or a document with a staleness test. A project's own generated files go in its optional `config/knotary/generated-files.txt`, one `<file> <script>` per line. `NOTICE` is named in `separatelyCheckedFiles` and checked by `./gradlew verifyLicenses`.",
                            ),
                            Rule(
                                id = "GV-04",
                                title = "Clean Commit Hygiene",
                                statement =
                                    listOf(
                                        element =
                                            "Never add AI tool attribution lines (`Co-Authored-By`, `Generated with`, or agent/model names) to git commit messages.",
                                    ),
                                why = "History records who decided a change, not which tool typed it.",
                                check =
                                    "`build-logic` `verifyCommitMessages` (known AI tool and model names in trailers).",
                                lane = Lane.Repo,
                                fix =
                                    "Leave `Co-Authored-By`, `Generated with` and agent or model names out of commit messages.",
                            ),
                        ),
                ),
            ),
    )
