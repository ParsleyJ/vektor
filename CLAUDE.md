## Kotlin style

Follow the Talkative Code rules in `.claude/rules/talkative-*.md`; project-specific
interpretations and baseline instructions are in `docs/talkative-code.md`.

### Explicit visibility — write `public`

Write explicit visibility on non-private main-source declarations and explicit
types on their expression-body functions and properties. Follow the
`explicitApi()` exemptions documented in `docs/talkative-code.md`. Write `public`
for intentional API and `internal` for implementation details. Strict
`explicitApi()` enforces the public API where enabled; Konsist K-01 also covers internal signatures and
modules without strict mode. Overrides and local declarations are exempt.
If a change moves the public surface, run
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

Issues and PRDs live as GitHub issues in `ParsleyJ/vektor`; use the `gh` CLI.
Fetch an issue with `gh issue view <number> --comments`, including labels, and
publish to the issue tracker by creating a GitHub issue.

### Triage labels

The canonical triage roles map directly to labels: `needs-triage` (awaiting
evaluation), `needs-info` (awaiting reporter), `ready-for-agent`,
`ready-for-human`, and `wontfix`.

### Domain docs

Single-context: read `CONTEXT.md` and relevant `docs/adr/` entries before
exploring. Use the glossary's vocabulary and flag conflicts with ADRs. If either
is missing, proceed silently; note genuine vocabulary gaps.

### Conformance traceability

The SVG 1.1 spec is catalogued as machine-readable requirements under `docs/conformance/`, and `ConformanceTraceabilityTest` (`:vektor-conformance`) enforces that every `implemented` requirement has a covering test. When a test verifies a specific SVG 1.1 normative statement, tag it with a `@covers SVG11.<section>.<ordinal>` KDoc marker (or inline `// covers: <id>`). See `docs/conformance/README.md`.
