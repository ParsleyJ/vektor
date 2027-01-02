# Working on Knotary v2.4.0

4-tier supermodule hexagonal architecture methodology for Kotlin (core, `kmp`, `compose-ui`, `immutable-collections`, and `library` packs), automated enforcer suite, and self-verifying starter.

## Commands
The four check lanes (`FV-06`); `<m>` is a module's Gradle path, and every check of a lane must pass.
- **edit**, while working: `./gradlew :<m>:fix` names missing arguments, puts in braces, takes out unused imports and formats. It writes files, so run it in a Gradle call of its own; for `build-logic` use `./gradlew -p build-logic fix`.
- **module**, before push: `./gradlew :<m>:gate` (ktlint, Detekt, compile, host tests, the graph check, Konsist, `build-logic`'s gate). Static checks run first; tests only once they pass.
- **repo**, before merging: `./gate.sh` (`GV-01`, every module's gate, `SM-06` orphans, trigger tests, TLC, Apalache when a model or test changed). For a PR onto another branch than the default one: `KNOTARY_BASE_REF=origin/<branch> ./gate.sh`.
- **full**, nightly and before a release: `./gate.sh --full` (every target, `build-logic`'s TestKit tests, Apalache every time, device test packages).
- No lane updates goldens: `-PupdateGoldens=true` goes in a call of its own, and a person inspects the diff.

## Operational Rules
- **Clean commit hygiene (`GV-04`):** Never add `Co-Authored-By`, `Generated with`, or AI tool/model attribution lines in commits.
- **Rule-change isolation (`GV-01`):** Any change to rules, packs, cookbook samples (`cookbook/**`), enforcers, Detekt config, `gate.sh`, or adding/raising an exemption (`KnownEntries.kt`, `config/detekt/known.txt`) must be in its own dedicated PR with zero production code edits. The exceptions are a project's first Knotary PR and a PR that raises `knotary.version` in `gradle.properties`; a person still approves every added exemption.
- **New exemptions need a person (`GV-01`):** Never add or raise one by yourself. Ask first, naming the rule, the place and the reason. A judgment-trigger verdict may instead come from an independent judge through `verdict`; the gate checks the fingerprint only, not who judged or independence. The PR reviewer checks every new judge approval `gate.sh` lists.
- **Adapter patterns:** Consult `docs/cookbook.md` before creating a new adapter; when none fit, add a sample module under `cookbook/<recipe>/` in its own PR (a new sample is a rule change), with a numbered KDoc heading, plant its counterexample in the check that catches it, and run `./gradlew writeCookbook`.
- **No ADRs, no `docs/architecture.md` (`GV-02`):** the rule registry in `build-logic/` is the sole canonical source of normative rules. Edit a rule there and run `./gradlew writeRules`, which writes `.claude/rules/*.md`.

### Never use `!!`

Never use Kotlin's `!!` (unsafe nullable dereference) operator. In production code, prefer `?:` with a fallback, `?.let { ... }` blocks, or `requireNotNull(x) { "..." }` / `checkNotNull(x) { "..." }` with an explanatory message. In tests, use `.let(::assertNotNull)` from `kotlin.test` to assert non-null and unwrap in one step.

### No local functions

Never declare a function inside the body of another function (a *local fun*). Hoist it to a file-level `private fun` — or a `private` member when it needs instance state — and pass whatever it closed over as explicit parameters. Closures over mutable locals hide data flow and keep helpers untestable and unreusable; for per-iteration accumulation use a small private class (an accumulator) instead of a closure over mutable `var`s. Members of a local `object` / anonymous class (e.g. an `override fun` inside `object : Foo()`) are not local functions and are fine.

### Exhaustive sealed `when`

List every sealed subtype explicitly in `when`; omit `else` so new subtypes require handling.

## Agent skills

### Issue tracker

Issues and PRDs live as GitHub issues in `ParsleyJ/vektor`; use the `gh` CLI.
Fetch an issue with `gh issue view <number> --comments`, including labels, and
publish to the issue tracker by creating a GitHub issue.

### Triage labels

The canonical triage roles map directly to labels: `needs-triage` (awaiting
evaluation), `needs-info` (awaiting reporter), `ready-for-agent`,
`ready-for-human`, and `wontfix`.

### Domain docs

Read `CONTEXT.md` before exploring; use its glossary and note genuine vocabulary gaps.

### Conformance traceability

The SVG 1.1 spec is catalogued as machine-readable requirements under `docs/conformance/`, and `ConformanceTraceabilityTest` (`:vektor-conformance`) enforces that every `implemented` requirement has a covering test. When a test verifies a specific SVG 1.1 normative statement, tag it with a `@covers SVG11.<section>.<ordinal>` KDoc marker (or inline `// covers: <id>`). See `docs/conformance/README.md`.
