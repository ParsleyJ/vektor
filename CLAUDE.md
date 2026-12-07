## Kotlin style

Follow the Talkative Code rules in `.claude/rules/talkative-*.md`; project-specific
interpretations and baseline instructions are in `docs/talkative-code.md`.

### Explicit visibility — write `public`

The library modules compile with `explicitApi()` in strict mode (issue #295),
so every declaration in a main source set must carry an explicit visibility
modifier and every public function/property an explicit return type. Write
`public` when the declaration is intentional API and `internal` when it is
implementation detail — omitting the modifier is a compile error, not a
shorthand for "public". If a change moves the public surface, run
`./gradlew apiDump` and commit the updated `<module>/api/*.api` dumps in the
same commit. Test source sets are exempt.

### Never use `!!`

Never use Kotlin's `!!` (unsafe nullable dereference) operator. In production code, prefer `?:` with a fallback, `?.let { ... }` blocks, or `requireNotNull(x) { "..." }` / `checkNotNull(x) { "..." }` with an explanatory message. In tests, use `.let(::assertNotNull)` from `kotlin.test` to assert non-null and unwrap in one step.

### No local functions

Never declare a function inside the body of another function (a *local fun*). Hoist it to a file-level `private fun` — or a `private` member when it needs instance state — and pass whatever it closed over as explicit parameters. Closures over mutable locals hide data flow and keep helpers untestable and unreusable; for per-iteration accumulation use a small private class (an accumulator) instead of a closure over mutable `var`s. Members of a local `object` / anonymous class (e.g. an `override fun` inside `object : Foo()`) are not local functions and are fine.

### Exhaustive sealed `when`

List every sealed subtype explicitly in `when`; omit `else` so new subtypes require handling.

## Agent skills

### Issue tracker

Issues and PRDs live as GitHub issues in `ParsleyJ/vektor-svg`, via the `gh` CLI. See `docs/agents/issue-tracker.md`.

### Triage labels

Five canonical triage roles (`needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`). See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: one `CONTEXT.md` + `docs/adr/` at the repo root. See `docs/agents/domain.md`.

### Conformance traceability

The SVG 1.1 spec is catalogued as machine-readable requirements under `docs/conformance/`, and `ConformanceTraceabilityTest` (`:vektor-conformance`) enforces that every `implemented` requirement has a covering test. When a test verifies a specific SVG 1.1 normative statement, tag it with a `@covers SVG11.<section>.<ordinal>` KDoc marker (or inline `// covers: <id>`). See `docs/conformance/README.md` and `docs/agents/conformance.md`.
