# ADR 0001 — Koin for dependency injection (isolated per-module containers)

Status: accepted (2026-06-11, issue 04b)

## Context

Issue 04 shipped a hand-rolled `internal object RenderPipeline` in
`:vektor-core` (a `Bindings` data class + `Default` + `with(...)`) so the
tracer bullet could ship without committing to a DI library. Issue 04b
replaces that scaffolding with a real DI library so pipeline stages — and,
per the grilling session, the renderer and parser — can be bound
declaratively and substituted per environment (tests, alternate render
backends).

Candidates were Koin (runtime DI, lowest-friction KMP), Kotlin-Inject
(compile-time, KSP on every consuming module), and kodein-di. Koin was
chosen, with a strong interest in its new compile-time checking.

Key constraint discovered during planning: the **Koin Compiler Plugin
1.0.0** (native K2 compiler plugin, released 2026-05-20 — compile-time
graph verification, pre-calculated module index) is **incompatible with
Kotlin 2.4.0**, which this project pins. Plugin registration crashes with
a `ClassCastException`
([InsertKoinIO/koin#2431](https://github.com/InsertKoinIO/koin/issues/2431),
open as of 2026-06-11). The only workaround would be downgrading the
toolchain to Kotlin 2.3.21 — a project-wide regression we declined.

## Decision

1. **koin-core 4.2.1 with the classic module DSL, now.** The compiler
   plugin is deferred to [#16](https://github.com/ParsleyJ/vektor-svg/issues/16),
   unblocked when a release supports
   Kotlin 2.4.x. Until then, each module ships a jvmTest
   `*ModuleVerifyTest` calling koin-test's reflection-based
   `Module.verify()` as the graph-check stopgap.
2. **Isolated containers — Koin's documented SDK pattern.** VeKTor is a
   library; consuming apps may run their own `startKoin`. No VeKTor code
   touches the global Koin context.
3. **One container per Gradle module**, not one shared container:
   `CoreKoin` (`:vektor-core`), `RenderKoin` (`:vektor-render`),
   `ParserKoin` (`:vektor-parser`). The dependency direction
   (`core ← render ← compose`, `core ← parser`) means a shared container
   rooted in core would need a semi-public accessor and lazy module
   registration from downstream modules; nothing crosses module
   boundaries via DI today, so we avoided that surface. Containers can be
   merged later if cross-module injection becomes real (e.g. issue 16
   asset loaders).
4. **Bindings per module:**
   - core: the four projection-pipeline stages (`ExpandUses`,
     `CascadeStyle`, `ProjectGeometry`, `ToCanvas`) as singles in
     `corePipelineModule`; `renderTree` resolves them per call.
   - render: `PathTranslator` (container-owned cache) and
     `TreeRenderer` (default `ComposeCanvasRenderer`) as singles in
     `renderModule`. The public `object SvgRenderer` remains as a façade
     so `:vektor-compose` and `rasterize` never see the container.
   - parser: `SvgParser` as a factory in `parserModule`, the `parse()`
     arguments forwarded as Koin parameters (`parametersOf(xml, strict,
     unknown)`, resolved by type).
5. **Test substitution uses Koin's documented isolated-context pattern:**
   load an override module into the container, and in teardown unload it
   **then re-load the base module** — unloading drops shared definition
   keys entirely, so unload alone would leave the container empty.
   Encapsulated as `with*Override` helpers in the test classes.
6. **Koin never leaks into the public API.** koin-core is an
   `implementation` dependency everywhere; containers and modules are
   `internal`.

## Consequences

- The hand-rolled `RenderPipeline` object is gone; stage substitution in
  tests goes through the container.
- `PathTranslator` became a class (cache per instance, single per
  container); its `clearCache()` test hook is deleted — tests construct
  fresh instances.
- `verify()` is `@KoinExperimentalAPI` and JVM-only; acceptable for a
  test-only stopgap, revisited in [#16](https://github.com/ParsleyJ/vektor-svg/issues/16).
- koin-core 4.2.1 is built against Kotlin 2.3.20 and consumed under
  2.4.0 — covered by Kotlin's forward binary compatibility; the compiler
  plugin is the only 2.4-incompatible piece.
- `renderTree` performs four container lookups per call (map hits) —
  negligible against parse/render cost.
