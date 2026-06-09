## Kotlin style

### Never use `!!`

Never use Kotlin's `!!` (unsafe nullable dereference) operator. In production code, prefer `?:` with a fallback, `?.let { ... }` blocks, or `requireNotNull(x) { "..." }` / `checkNotNull(x) { "..." }` with an explanatory message. In tests, use `.let(::assertNotNull)` from `kotlin.test` to assert non-null and unwrap in one step.

## Agent skills

### Issue tracker

Issues live as markdown files under `.scratch/<feature>/` in this repo. See `docs/agents/issue-tracker.md`.

### Triage labels

Default canonical vocabulary (`needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`); recorded as a `Status:` line in each issue file. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: one `CONTEXT.md` + `docs/adr/` at the repo root. See `docs/agents/domain.md`.
