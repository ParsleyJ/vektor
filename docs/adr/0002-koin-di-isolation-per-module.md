# 0002 — Koin DI isolation per module

- Status: Accepted (2026-06-21) — records a pre-existing design; partly
  superseded by [ADR-0030](0030-module-classes-and-constructor-injection.md)
  (resolution sites, test substitution)
- Deciders: ParsleyJ

## Context

Dependency injection in VeKTor uses Koin, but **not** the usual global
`startKoin` application graph. Each processing module owns its own isolated
container. This design was never written down; a code-quality review found two
review agents *confabulated* an "ADR 0001 (Koin DI)" with invented section
numbers — evidence that the convention is real, relied upon, and undocumented.
This ADR records it so it stops being re-derived (or mis-stated).

## Decision

- **One isolated container per module.** `vektor-core`, `vektor-parser`, and
  `vektor-render` each expose a private Koin container (`CoreKoin.koin`,
  `ParserKoin.koin`, `RenderKoin.koin`). No module calls `startKoin`; each
  resolves only its own module's bindings. There is no shared global graph.
- ~~**Resolution sites vary by lifecycle, intentionally.**~~ Superseded by
  ADR-0030: each module exposes one public class whose collaborators are
  constructor-injected inside the module declaration, with a
  `companion object Default` built from the container.
- **`vektor-compose` has no container.** It is a thin Compose wrapper with no
  wireable services and depends on render transitively; adding a Koin module
  there would be ceremony with no binding.
- **Koin never leaks into the public API.** Module `val`s are `internal`; the
  containers are an implementation detail, not part of any module's surface.
- ~~**Test substitution goes through `vektor-test-support`.**~~ Superseded by
  ADR-0030: tests construct the module class with Mokkery mocks.
  `withModuleOverride` remains only until core and render migrate.

## Consequences

- Modules compose without a process-global Koin graph; a consumer pulling in
  `vektor-render` does not have to bootstrap or tear down a shared container.
- Tests substitute bindings per module via one shared helper, with deterministic
  teardown.
- The Koin **compiler plugin is deferred** (it only verifies core's top-level
  call sites, not render's object-member or parser's `parametersOf` resolution);
  bindings are instead verified reflectively in `jvmTest`. Revisit if the plugin
  gains support for the other two resolution shapes.
