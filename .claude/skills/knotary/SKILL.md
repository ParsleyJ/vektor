---
name: knotary
description: Apply and enforce the Knotary v2.4.0 4-tier hexagonal supermodule architecture for Kotlin projects (Core + optional kmp, compose-ui, arrow, immutable-collections, formal-tla, and library packs). Use when bootstrapping a new Kotlin or KMP repo, adopting Knotary in an existing project or library, adding or refactoring supermodules (feature/shared/infra/core), enforcing Rules of Change (promote/absorb/demote/split/merge/cycle-break), or writing adapters from the Cookbook.
---

# Knotary v2.4.0 Architecture Skill

Follow the project's canonical rules in `.claude/rules/*.md` and adapter recipes in `docs/cookbook.md`.

The installed skill arrives alone. Clone the sources outside the target project:

```sh
git clone --branch v2.4.0 https://github.com/ParsleyJ/knotary.git
```

Every copy below comes from that clone, not from the installed skill folder. Install the independent judge in the
target project with `npx skills add 'ParsleyJ/knotary#v2.4.0' --skill knotary knotary-arch-decision-judge -a claude-code`;
it installs .claude/skills/knotary-arch-decision-judge/ and writes skills-lock.json.

## 1. Bootstrapping a New Project (Selective Pack Scaffolding)

The project needs Kotlin 2.5.0 or later: `NpmDependencies` uses classes that only `kotlin-gradle-plugin` 2.5.0 has,
and context parameters need no compiler flag since 2.5.

Knotary v2 uses **selective scaffolding at bootstrap time** rather than runtime pack-toggle flags inside consuming projects.

1. **Choose optional packs:** Start with **`packs/core/`** (always required) and ask which optional packs the target project needs:
   - **`kmp`** — Kotlin Multiplatform (Android/Desktop/iOS/WasmJS)
   - **`compose-ui`** — Jetpack Compose / Compose Multiplatform presentation + `AppRoute` navigation
   - **`arrow`** — Arrow `Raise<E>` / `Either<E, T>` / `Flow<Either<E, T>>` error modeling
   - **`immutable-collections`** — `kotlinx.collections.immutable` persistent collections in `:domain`, `core-*` and `:in-facade` signatures (off by default)
   - **`formal-tla`** — Executable Kotlin Protocol DSL → Snowcat TLA+ → TLC + Apalache, a broken model per property
   - **`library`** — modules published for others, whose names and packages can't change. A library-mode project keeps this pack; `mode(KnotaryMode.LIBRARY)` does not install it.
   - **Starting in library mode:** a project that publishes libraries instead of shipping an app starts with the `library` pack plus `mode(KnotaryMode.LIBRARY)` in the root `knotary { }` block (step 2 wires `samples:` and the cookbook for it). Its top tier is then flat `lib-*` facades plus `samples:<name>`; `:app` and `app-*` are refused (`SM-01`), and the tier wording reads in `.claude/rules/01-supermodules-dag.md`'s Library-Mode Reading column.
2. **Scaffold ONLY Core + selected packs:**
   - Don't copy `.claude/rules/`: `./gradlew writeRules` writes it from the rule registry in `build-logic/` once all is wired in, with `core` and ONLY the selected packs (`GV-02`). It also writes `generated/rules-card.md`; commit that card.
   - Copy `CLAUDE.md`, `AGENTS.md` (listing ONLY the written `.claude/rules/*.md` files), `cookbook/` (the samples whose KDoc `./gradlew writeCookbook` turns into `docs/cookbook.md`), `docs/cookbook.md`, `config/detekt/` (with an empty `known.txt`), `config/karma/`, `.editorconfig`, `build-logic/`, `architecture-tests/` (with an empty `KnownEntries.kt`), `tools/calls.sh`, `tools/knotary-diff.sh`, `test-clock/` (the clock helpers of `TS-01`), and `gate.sh`. With `formal-tla`, also copy `formal-verification/` and `tools/ensure-apalache.sh`.
   - For a new project copy `gradlew`, `gradlew.bat` and `gradle/wrapper/`; retain an existing project's wrapper unless an upgrade is needed. Use or merge `.gitignore` for build outputs. Create or merge the root build files and version catalog as below, rather than replacing an existing project's files.
   - Do not copy the starter's `app/`, `core-id/`, `feature-detail/`, `feature-list/`, `infra-logging/`, `infra-navigation/` or `shared-notes/`: they are example product modules. `README.md` and `LICENSE` belong to the target project; `NOTICE` is generated for it. `packs/` and `.claude/rules/` are generated rule outputs, and `generated/` is written by the build. Install skills with npx, not by copying `skills/` or the source project's `.claude/` folder.
     - In app mode include every sample under `cookbook/` in `settings.gradle.kts` with a short loop over each folder that has a `build.gradle.kts` (so `:cookbook` and `:cookbook:<recipe>` exist), and declare them in the root `knotary { }` block (`LB-05`):
       ```kotlin
       module(":cookbook") { tier(SupermoduleTier.APP); packageName("knotary.app"); sample() }
       module(":cookbook:in-presentation") {
           tier(SupermoduleTier.FEATURE)
           packageName("knotary.feature.cookbook.presentation")
       }
       ```
       `:cookbook` gives every nested sample its `APP` tier and `sample()` flag; `:cookbook:in-presentation` is the one `FEATURE` sample, and its path ends in `:in-presentation`, so it needs no `uiKit()`. After changing a sample's KDoc or source, run `./gradlew writeCookbook` and keep the generated `docs/cookbook.md` with it (`GV-03`).
     - In library mode create an empty samples namespace directory. Include :samples:cookbook with its `projectDir` set to `cookbook/`; include each cookbook recipe as `:samples:cookbook:<recipe>` with `projectDir` set to its existing folder. Replace cookbook-internal `project(":cookbook:…")` dependencies with `project(":samples:cookbook:…")`. Do not declare the app-mode cookbook tiers or `sample()` flags: the recipes are inside one SAMPLE. Keep `cookbook/` in place for `writeCookbook`.
     - In library mode every module behind a lib is published: `maven-publish` is applied for it, every publication of an internal module gets the `-internal` suffix, and public modules (`lib-*` roots, `feature-*` roots and their `:in-*`, `core-*`) get Kotlin ABI validation with `checkKotlinAbi` in their `gate`; write dumps with `./gradlew :<m>:updateKotlinAbi` in a Gradle call of its own, never with `checkKotlinAbi` or a lane. Add a `java-platform` BOM that lists every published artifact, target publications included; repository, signing and coordinates stay the project's (`LB-06`, `LB-07`).
     - To preserve published artifact names, set `artifactPrefix("acme-")` in `knotary { }` and optionally `artifactName("parse")` inside `module(":lib-parse") { }`. The prefix applies to every artifact including the BOM; names must be unique (`LB-06`).
   - Never copy Knotary's `NOTICE`, which lists Knotary's dependencies. A project keeps its own credits, which no
     POM knows, in `<project>/config/knotary/notice-credits.txt`: `writeNotice` appends it after the dependency list under the
     heading `# Project credits`.
   - Wire it in:
     - `gradle/libs.versions.toml`: the entries that `build-logic/` and `architecture-tests/` name (`libs.…`, `reqVersion(…)`, `findLibrary(…)`): Kotlin, Android and Compose with their Gradle plugins, `detekt`, `ktlint`, `konsist`, `junit`, and the plugins `knotary-*`. The cookbook samples also name `koin-core`, `koin-compose-viewmodel`, `lifecycle-viewmodel`, `lifecycle-viewmodel-compose`, `kotlinx-coroutines-core`, `compose-runtime`, `compose-foundation`, `compose-ui` and the plugin `composeCompiler`. With `immutable-collections`, include `kotlinx-collections-immutable` and add it to the modules that use it. With `formal-tla`, include the entries used by `formal-verification/` and its sample, including `tla2tools`, and the TLA+ releases repository from the clone's `settings.gradle.kts`.
     - `settings.gradle.kts`: `includeBuild("build-logic")` under `pluginManagement`, `include(":architecture-tests")`, `include(":test-clock")`, and the cookbook projects for the selected mode as above.
     - With `formal-tla`, add `include(":formal-verification")` and `include(":formal-verification:sample")` to `settings.gradle.kts`.
     - Root `build.gradle.kts`: the plugin `knotary.graph` with its `knotary { }` block, which holds `module(":test-clock") { tier(SupermoduleTier.TESTING); packageName("knotary.testclock") }`; in app mode add `module(":cookbook") { tier(SupermoduleTier.APP); packageName("knotary.app"); sample() }` and `module(":cookbook:in-presentation") { tier(SupermoduleTier.FEATURE); packageName("knotary.feature.cookbook.presentation") }`, while in library mode use `mode(KnotaryMode.LIBRARY)` instead. The plugin brings the tasks `gate`, `gateFull` and `fix`; include every Kotlin, Compose and Android plugin that a module uses, with `apply false`. `kotlinJvm` is always one of them, because `:architecture-tests` uses it. Without them Knotary's plugins stop with `NoClassDefFoundError`.
     - **Every module with Kotlin code** applies `knotary.lint`, itself or through a convention plugin. `./gradlew verifySupermoduleGraph` names those that don't (`FV-04`).
     - Such a module's `gate` runs only Detekt, ktlint and the checks of the whole project (the graph, Konsist, `build-logic`) until its build file or convention plugin adds what else it has: `tasks.named("gate") { dependsOn("desktopTest") }`, and `gateFull` for the slow targets. Knotary's KMP plugins do that themselves. A launcher for the web or iOS adds its compile task, such as `compileKotlinWasmJs`: otherwise it passes with a start function that is gone. `./gate.sh` names modules whose tests are left out.
   - Trim unselected pack wiring cleanly from the scaffolded `build-logic/` and `architecture-tests/`; a check goes together with its planted offence:
     - Every unselected pack's rules: take its entry out of `knotaryRules` in `build-logic/src/shared/kotlin/knotary/buildlogic/rules/Rulebook.kt` and delete the file of the value it names. Then run `./gradlew writeRules`.
     - Without `kmp`: modules apply `kotlinJvm` and `knotary.lint`. So does `test-clock/`, instead of `knotary.kmp.core`: its sources move to `src/main/kotlin` and `src/test/kotlin`, `kotlin("test")` becomes an `implementation` dependency, its tests run on the JUnit Platform (`tasks.test { useJUnitPlatform() }`), and its `gate` runs `test`. Leave `KnotaryKmpPlugins` where it is: plugins that nobody applies need nothing, and `build-logic`'s own tests use it. Remove the `KM-01` `expect`/`actual` check and leave out `KmpPackTest.kt` and `RegexSafetyTest.kt`. Remove `KMP-01`'s ban on `synchronized` too, because `FV-04` refuses a Detekt reason that names a rule the project doesn't have: `ForbiddenMethodCall` in `commonMain` and `ForbiddenAnnotation` in `config/detekt/detekt.yml`, their planted lines in `build-logic/src/test/resources/planted/` (`Runtime.kt`, and the clean case in `Desktop.kt`), and the `KMP-01` line in `DetektRuleIdsTest.kt`.
     - Without `compose-ui`: leave out `ComposeUiPackTest.kt`, `cookbook/in-presentation/` and its `module(":cookbook:in-presentation")` line, and run `./gradlew writeCookbook`; take the Compose plugin out of `build-logic/` (`KnotaryKmpPlugins`, `build.gradle.kts`, `buildSrc/build.gradle.kts`).
     - Without `arrow`: leave out `ArrowPackTest.kt`, and take `arrow-core` out of `KnotaryKmpPlugins` (if the project uses them; plugins that nobody applies need nothing).
     - Without `immutable-collections`: leave out `ImmutableCollectionsPackTest.kt`, and take `kotlinx-collections-immutable` out of the modules that use it.
     - Without `formal-tla`: leave out `:formal-verification` and its sample, together with their lines `include(":formal-verification")` and `include(":formal-verification:sample")` in `settings.gradle.kts`, `tools/ensure-apalache.sh`, `FormalTlaPackTest.kt`, `FormalTlaPackChecks.kt` and `FormalTlaJudgmentTest.kt`.
     - Without `library`: leave out `PublishedApiTest.kt`.
3. **Configure target root package:** Write `knotary.package=<root>`, `knotary.version=2.4.0` and `org.gradle.continue=true` (without it a lane is configured again on every call) into `gradle.properties`, make the first line of `AGENTS.md` `# Agent Entry Point (Knotary v2.4.0)` (`./gate.sh` compares them with this skill's version); Android namespaces start with `<root>` too. Everything in `build-logic/`, `architecture-tests/`, `test-clock/` and `cookbook/` keeps the name `knotary`: then a later version of Knotary comes as a patch.
4. **Add project-specific rules (if any):** Product-specific rules (e.g., security, persistence schemas, domain compliance) join the rule registry (`GV-02`). Write them as Knotary writes its own, as `RuleFile` values, in a class that implements `ProjectRules` in `<project>/build-logic/convention/src/shared/kotlin/`, and name that class in `<project>/build-logic/convention/src/shared/resources/META-INF/services/knotary.buildlogic.rules.ProjectRules`. `:convention` (section 2, step 1) compiles both folders: `kotlin.sourceSets.main { kotlin.srcDir("src/shared/kotlin"); resources.srcDir("src/shared/resources") }`. Give them an ID prefix that Knotary doesn't use: the architecture tests fail on a collision. A project rule may only add to or tighten a Knotary rule, never relax one. Their checks live in `:convention` and in `<project>/architecture-tests/src/test/kotlin/knotary/architecture/project/`. `./gradlew writeRules` writes each file to `.claude/rules/project-<name>.md`; list it in `AGENTS.md`. A project rule whose check only a reviewer can do is named in `<project>/config/knotary/review-checklist.txt`, one checklist line per item: `gate.sh` appends its lines to the "Review-only checklist" it prints, `RuleCoverageTest` (`FV-04`) counts its rule IDs as named, and `GateReviewChecklistTest` validates its IDs like those in `gate.sh`. A check whose text starts with `Review` is not mechanical, even with a word such as `test` in it, unless the rule is a trigger. Without the file nothing changes, and `tools/knotary-diff.sh` does not report it.
5. **Choose DI realization for assembly roots (`:X` + `:app`):** Manual factories, compile-time DI, or a DI DSL. DI stays in the assembly; with Koin, each adapter may also have its own `di` package, and a feature's Destination may call `koinViewModel` (`LP-06`).
6. **Verify:** Run `./gradlew writeNotice`, commit `NOTICE`, then run `./gate.sh --full` and confirm all positive checks, planted-offence negative controls (`TS-03`), and property tests pass before building features. `verifyLicenses` (FV-05) reads the project's own runtime and test dependencies from the Gradle cache and fails on an unapproved or unknown license, or on a stale `NOTICE`. It compares the whole `NOTICE`, including an optional `<project>/config/knotary/notice-credits.txt` that `writeNotice` appends after the dependency list under the heading `# Project credits`; without that file `NOTICE` is the dependency list alone. A project without a remote names its first commit as the base, `KNOTARY_BASE_REF=$(git rev-list --max-parents=0 HEAD) ./gate.sh --full`, and before that commit runs `./gate.sh --full --skip-gv01`.

## 2. Adopting Knotary in an Existing Project

The project needs Kotlin 2.5.0 or later: raise a lower Kotlin version before building Knotary's `build-logic`.

Everything goes into one first PR: until the target branch has Knotary rules, `GV-01` lets rules and code change together. A person still approves the exceptions (step 5). Work in this order, because each step makes the next one smaller:

**Migrating to library mode** (an adopted project that publishes libraries instead of shipping an app): keep the `library` pack, add `mode(KnotaryMode.LIBRARY)` to the root `knotary { }` block, turn `:app` into a flat `lib-*` facade — `api(...)` only on the feature `:in-*` types and the re-exported `core-*` vocabulary its signatures show (`SM-03`, `LB-02`), `implementation(...)` for the rest — and move sample apps to `samples:<name>` (`LB-05`); `:app` and `app-*` are then refused. In library mode a `shared-*` or `feature-*` may have no `:out-*` (facade + domain only), and pure domain behaviour used by 2+ supermodules goes to a `shared-*` hexagon, not to `core-*` (`.claude/rules/01-supermodules-dag.md`, Library-Mode Reading). Verify as in step 7.

1. **Scaffold** as in section 1. If the project already has a `build-logic`, Knotary's becomes the root project of that included build, and the project's own plugins stand beside it in a project of their own: `include(":convention")` in `build-logic/settings.gradle.kts`, and `implementation(project(":"))` in `<project>/build-logic/convention/build.gradle.kts`, so that they can apply `knotary.lint`. `:convention` applies it to itself as well, because its Kotlin files follow the same code rules. If it has any, it uses `kotlin("jvm")` with `java-gradle-plugin` and `implementation(gradleKotlinDsl())` instead of `kotlin-dsl`: that one brings a compiler plugin, and Detekt can't load those. A plugin that is itself a `.gradle.kts` script applies it in its body, `apply(plugin = "knotary.lint")`: inside `plugins { }` it fails with "Catalog named libs doesn't exist". A module whose name doesn't say its tier, or whose package can't change, gets a `module(...)` call in the `knotary { }` block of the root `build.gradle.kts` (pack `library`); with a new project's names the block holds only the line for `:test-clock`.
2. **Names (`K-03`):** Run `./gradlew fix`, twice if ktlint still complains, then compile every target. Where Detekt fails on a generated `Foo.serializer()`, write `serializer<Foo>()` (detekt#7531); a generic class with a custom element serializer has no direct `serializer<...>()` form. Keep `ktlint_standard_when-entry-bracing = disabled` from Knotary's `.editorconfig`: with it on, ktlint turns the `is Foo -> Unit` of `GL-01` into code that the compiler refuses. Source sets that only iOS or web compiles aren't covered: their types can't be read here. Host tests run on the JUnit Platform (`useJUnitPlatform()`), so Konsist refuses `org.junit.Test` and `org.junit.runner` outside device tests: use JUnit 5 or `kotlin.test` in host tests, and keep JUnit 4 (`kotlin("test-junit")`) only in device tests.
   A new name can make a call go to **another function** that still compiles: `widget.line(1)` calls an extension `line(n: Int)`, `widget.line(n = 1)` the member `line(s: String = "", n: Int = 0)`. So compile everything for the JVM (Android and tests too) before and after, list the calls each time with `tools/calls.sh`, and compare the lists with `diff`. Nothing may differ; its head has the commands. A call that moved gets its old function back by hand (rename one, or qualify the call).
3. **Packages (`FP-04`):** Name the foundations and, if one package picks the right entry point, the front door, then untangle circles and imports between entry points by moving declarations. In a library a public declaration that moves breaks its users: don't move it without asking. Until that is decided, count it (step 5).
4. **State (`ST-01`)**, then everything else that the gate names: fix it. Each `@Suppress` goes too (`GL-05`), and what it hid is fixed or counted.
5. **What stays for later is counted**, each with a reason. Counts are exact. A person has to approve the whole list (`GV-01`): show it, per rule with counts, and end each reason with `approved by <name> <yyyy-mm-dd>` after the yes. Until then the gate refuses it; `./gate.sh --skip-gv01` runs the rest.
   - **Konsist:** in `KnownEntries.kt`, under the rule's ID and the path that the message names. That is a file, or the module for `FP-04` and `LB-02`.
   - **Detekt:** in `config/detekt/known.txt`, by module and rule. `./gradlew detekt --continue` goes through all modules, also where `gradle.properties` lacks `org.gradle.continue=true`. Each module's `<out>/build/reports/detekt/detekt.txt` starts with the lines to add, without their reasons.
6. **Tracked Markdown (`GV-02`):** the first gate refuses tracked Markdown outside the allowlist: root `README.md`, `CLAUDE.md`, `AGENTS.md`, generated files, and `skills/*/SKILL.md` or `.claude/skills/*/SKILL.md` (both get the name check). Before the first gate, move any other tracked Markdown into the rule registry or into KDoc, then delete it.
7. **Verify** with `./gradlew writeNotice` (then commit `NOTICE`) and `./gate.sh --full`. `verifyLicenses` (FV-05) reads the project's own dependencies and fails on an unapproved or unknown license, or on a stale `NOTICE`. Keep a project's own credits in `<project>/config/knotary/notice-credits.txt`: `writeNotice` appends it after the dependency list under the heading `# Project credits`, and `verifyLicenses` compares the whole result. The self-tests that read Knotary's own source files run only in Knotary's repository (when `packs/` exists) and skip in an adopter; the rest must pass.

If a rule is wrong for the project, change the rule in its own PR instead of working around it.

## Upgrading an Existing Knotary Project

The project needs Kotlin 2.5.0 or later: raise a lower Kotlin version in `gradle/libs.versions.toml` as part of the
upgrade.

Use the outside clone above. Fetch the tags or commits needed in that clone. `<old>` is the Knotary commit or tag
the project copied from, not necessarily a tag: v2 commits range from `4591afb` to `ea73513`. Identify the actual
copied commit with the person if it is unknown. For this upgrade `<new>` is tag `v2.4.0`.
2.2 or 2.3.0 → 2.4.0 is the same patch steps. The only code change from 2.2 to 2.2.1 is `Foo.serializer()` →
`serializer<Foo>()` where Detekt fails on it. From 2.3.0 a published module's `api` dependencies must match its
signatures both ways (`LB-02`); app projects need nothing else, and library mode is opt-in. 2.4.0 needs no change:
artifact names (`LB-06`) are optional, and the first `./gate.sh --full` downloads the build tests' own dependencies.

- From the target project, run `git fetch <clone> v2.4.0`: the tag's history holds `<old>` too, so three-way apply
  finds the blobs of both. (Naming `<old>` in the fetch fails with a short commit ID.) Then apply the difference for the paths it copied:
  `git -C <clone> diff <old> <new> -- <the copied paths> | git apply --3way`.
  What the project changed (`KnownEntries.kt`, `known.txt`, trimmed files) can conflict. Resolve each conflict without
  losing project changes; use `--exclude='*<file>'` on `git apply` for paths deliberately left out.
- Add any new files required by the project's selected packs from the clone at `<new>`, and merge their build wiring
  as in section 1. Run `./gradlew writeRules`; move hand-written project rules into `ProjectRules` (section 1, step 4).
- Write the new version into `knotary.version` in `gradle.properties` and the first line of `AGENTS.md`. Raising to
  2.2, move old module declarations into `module(...)` calls in the root `knotary { }` block and mark sample apps
  `sample()` (`SM-01`). Remove the root build file's own `gate`, `gateFull` and their `projectsEvaluated` wiring:
  `knotary.graph` registers them. Move project additions into `tasks.named("gate") { dependsOn(...) }`. Move
  `knotary.namespacePrefix` to `knotary.package` if present, so Android namespaces stay the same.
- `KNOTARY_REPO=<clone> tools/knotary-diff.sh` compares the project's rules, enforcers and `gate.sh` with tag
  `v<knotary.version>`; project rules are not part of it. Run `./gradlew writeNotice` and `./gate.sh --full`.
  A person approves every new or raised exception (`GV-01`).

## 3. Adding or Evolving a Supermodule (Rules of Change)

1. **Classify the tier** using the 3 litmus tests in `.claude/rules/01-supermodules-dag.md` (`feature-*`, `shared-*`, `infra-*`, `core-*`).
2. **Check absorption first (`SM-07`):** Before creating a new `shared-*`, check if an existing coherent `shared-*` owns the same invariant.
3. **Create the encapsulated Gradle layout (`SM-02`, `SM-03`, `FP-01`):**
   - Root supermodule `:X` exposes only `api(:X:in-*)` + local assembly (`<Name>Assembly.kt` or `<Name>Module.kt`).
   - Private child submodules split by responsibility (`:in-presentation`, `:in-facade`, `:domain`, `:out-data`, `:out-<upstream>`, ...).
   - Multi-entry submodules pack each entry point with its exclusive collaborators in its own subpackage (depth ≤ 2 per `FP-02`; zero imports between entry points and zero circles per `FP-04`).
4. **Apply the Crash Test (`ST-01..03`):**
   - Must survive process kill → Authoritative (`*Repository` + `*DataSource` in `:out-*`).
   - Volatile actor session → Inbound (`:in-*`).
   - Volatile recomputable perf optimization or unmanaged handle → Derived Cache (`*Cache` / `*Pool` in `:out-*` with lossless `evictAll()`/`clear()`).
   - Pure calculation → `:domain`, or `core-*` if it needs working classes that live for one operation.
5. **Respect Rules of Change (`SM-06`, `SM-07`):**
   - Zero-consumer orphans (`0`) hard-fail `./gate.sh`.
   - Single-consumer (`1`) `shared-*`/`core-*` need an approved verdict (the `SM-06` trigger); demote back into the sole consumer once migrations settle.
   - Never break a cycle with an event bus — move pure contracts downward or hoist coordination upward.

## 4. Verification & Rule-Change Isolation (`GV-01`, `GV-04`)

- `TS-02` checks shared port contract suites in the module lane; `TS-07` checks port threading contracts with a repo-lane judgment trigger.
- Every pure algebraic invariant in `core-*` or pure planner in `:domain` MUST ship with Kotest property-based tests (`FV-02`).
- When `packs/formal-tla` is enabled, model stateful async/concurrent protocols in `:formal-verification` with the DSL (`FV-01`): a `ProtocolModel` names the class it describes (`describes = Name::class.java`), has an invariant and a progress property, a broken model for each invariant and progress property, and a `Conformance` that drives the class. A project's models stand in `formal-verification/src/main/kotlin` and are listed in `protocolModels()`; a model of an `internal` class (a `private` one becomes `internal` first) stands in `src/test` or `src/desktopTest` of that class's module, with `:formal-verification` as a test-only dependency, in a `ModelSet` that `META-INF/services/protocol.ModelSet` in the resources of `src/test`, `src/desktopTest` or `src/commonTest` names, and no main source imports the DSL; `test` runs TLC on them and on their broken models, and walks each class through its model's state graph; the driver shows every slot that it doesn't declare `hidden`. `verifyApalache` checks each invariant of every listed model. A class of `:domain`, `:in-*` or `:out-*` with a lock, an atomic, a `Job?` field, or `MutableStateFlow` together with `launch` outside a `*ViewModel`, needs such a model.
- Never modify `.claude/rules/**`, `packs/**`, `cookbook/**`, `CLAUDE.md`, `AGENTS.md`, `build-logic/**`, `architecture-tests/**`, `test-clock/**`, `config/detekt/**`, `.editorconfig`, `gate.sh`, or add/raise exemptions inside a feature or bugfix PR (`GV-01`), with one exception: a signed verdict for a rule with a judgment trigger may ship in the same PR as the code it covers. Put rule and enforcer changes in their own dedicated PR and run `./gate.sh --full`. An exemption for code that is still to come is announced there first, with a reason that starts with `planned: `. Never add or raise an exception by yourself: ask a person, naming the rule, the place and the reason, and end the reason with their yes, `approved by <name> <yyyy-mm-dd>` — the name must stand in the `approvers` list of `KnownEntries.kt`, and the reason must name what the offence names. For a judgment-trigger verdict, the `knotary-arch-decision-judge` skill may instead approve through `verdict`, as a subagent in a fresh session without the writer's history. Only a PR that raises Knotary's version may change rules and code together.
- A project's own generated files go in `<project>/config/knotary/generated-files.txt`, one `<file> <script>` per line (repo-relative, `#` comments and blank lines allowed): `GeneratedFilesTest` counts each listed file as being in the writers' list and fails when the file or script does not exist, when the file's header does not name exactly that script, when a line is malformed, or when a listed Kotlin file is not data-only in a `generated/` folder. Without the file nothing changes; `tools/knotary-diff.sh` does not report it.
- Review-only project rules (`FV-04`) are listed in `<project>/config/knotary/review-checklist.txt`: `gate.sh` appends its lines to its "Review-only checklist", `RuleCoverageTest` counts the named IDs, and `GateReviewChecklistTest` validates them. A check that starts with `Review` is not mechanical, even with a word like `test`, unless it is a trigger. Without the file nothing changes; `tools/knotary-diff.sh` does not report it.
- Never include AI attribution lines (`Co-Authored-By`, etc.) in commits (`GV-04`).
- Third-party licenses (`FV-05`): `./gradlew verifyLicenses` (in the repo lane, `./gate.sh`) reads each runtime, test runtime and `coreLibraryDesugaring` dependency's POM through Gradle's artifact query and allows only `Apache-2.0`, `MIT`, `BSD-2-Clause`, `BSD-3-Clause` and `EPL-2.0`. Unresolved dependencies, local files, unmatched targets and `npm(...)` dependencies fail; `NOTICE` writes the OS-specific part of `compose.desktop.currentOs` coordinates as `<platform>`. After changing dependencies run `./gradlew writeNotice` and commit `NOTICE`; never hand-edit it or guess an unknown license name. A project's own credits go in `<project>/config/knotary/notice-credits.txt`; `writeNotice` appends it after the dependency list under the heading `# Project credits` and `verifyLicenses` compares the whole `NOTICE`.
