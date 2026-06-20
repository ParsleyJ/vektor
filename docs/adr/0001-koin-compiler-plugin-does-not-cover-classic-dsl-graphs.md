# ADR-0001 — Koin Compiler Plugin does not verify VeKTor's classic-DSL graphs; keep `verify()` stopgaps

- **Status:** Accepted
- **Date:** 2026-06-20
- **Issue:** [#16](https://github.com/ParsleyJ/vektor-svg/issues/16) — "Adopt the Koin Compiler Plugin once it supports Kotlin 2.4"

## Context

`:vektor-core`, `:vektor-parser`, and `:vektor-render` each own an **isolated
Koin container** (`koinApplication { modules(...) }.koin`; the library never
calls `startKoin`, per the SDK pattern). Their graphs are wired in the
**classic Koin DSL** — hand-written `module { }` lambdas with explicit `get()`
resolution and no Koin annotations:

```kotlin
single<ProjectGeometry> { BasicShapesProjectGeometry(get()) }   // core
single<TreeRenderer>    { ComposeCanvasRenderer() }             // render
factory { params -> SvgParser(params.get(), params.get(), params.get()) } // parser
```

Until now, the only compile-or-test-time defence against a broken binding
(removing a `single<>` another definition `get()`s, etc.) is a JVM-only
reflection stopgap: the three `*ModuleVerifyTest` classes calling koin-test's
`Module.verify()`. Issue #16 set out to replace those with the native
**Koin Compiler Plugin** (`io.insert-koin.compiler.plugin`), which verifies the
DI graph at compile time. The original external blocker — plugin 1.0.0
`ClassCastException` under Kotlin 2.4.0 ([koin#2431](https://github.com/InsertKoinIO/koin/issues/2431))
— is fixed in **1.0.1** (one jar spanning Kotlin 2.3.20 → 2.4.x). The project
is on Kotlin 2.4.0 / Koin 4.2.1.

## Decision

**Do not adopt the Koin Compiler Plugin. Keep all three `Module.verify()`
stopgap tests and their `koin-test` jvmTest dependencies.**

The plugin was applied to all three modules (catalog plugin id
`io.insert-koin.compiler.plugin`, version 1.0.1, no KSP) and exercised with a
per-module **break-a-binding gate**: a real binding was deliberately removed /
left unresolved, and the module was recompiled (`:<module>:compileKotlinJvm`)
to see whether the plugin failed the build naming the missing dependency.

| Module  | Probe (broken binding)                                              | Compile result | Gate fired? |
|---------|--------------------------------------------------------------------|----------------|-------------|
| core    | removed `single { ProjectionCache() }` that `BasicShapesProjectGeometry(get())` depends on | BUILD SUCCESSFUL | **no**      |
| render  | added `single<String> { get<Int>().toString() }` (unbound `Int`)   | BUILD SUCCESSFUL | **no**      |
| parser  | added `val probe: Double = get()` inside the parametrized `factory` (unbound `Double`) | BUILD SUCCESSFUL | **no**      |

The gate fired **nowhere**. The plugin applied cleanly and produced **no false
positives** on the correct, unmodified code (everything still compiled), but it
also caught **nothing** — every deliberate graph hole compiled green.

This is consistent with the plugin's documented architecture. Its compile-time
graph verification targets **only**:

1. its own IR-transformed reflection-free DSL — `single<T>()` / `factory<T>()`
   with **no lambda**, where the plugin synthesizes the constructor call and can
   trace its parameters;
2. annotation-based definitions (`@Single`/`@Factory`/`@Module`/`@ComponentScan`).

It **does not** trace `get()` calls inside hand-written `module { }` lambdas,
and its full-graph (A3) check is hung off `startKoin<App>()` / `@KoinApplication`
— neither of which this codebase uses (by design: isolated containers, no global
`startKoin`). VeKTor's DI is 100% classic-DSL manual lambdas with no annotations,
so it falls entirely outside the plugin's verification scope.

Making the plugin actually verify these graphs would require migrating every
binding from `single<T> { Manual(get()) }` to the plugin DSL `single<T>()` (or
annotations) **and** adopting `startKoin`/`@KoinApplication` for the full-graph
check — a large rewrite that directly contradicts the deliberate isolated-
container SDK pattern and is far outside the scope of #16. We are not doing that
on the strength of a graph check the reflection stopgaps already provide.

Because the break-a-binding gate fired for no module, **nothing was deleted**:
the plugin wiring (version catalog entry, per-module `plugins {}` aliases) was
reverted, and the three `*ModuleVerifyTest` files plus their `koin-test`
dependencies and "Stopgap until the Koin Compiler Plugin supports Kotlin 2.4
(#16)" comments are kept exactly as they were.

## Consequences

- **The reflection `verify()` stopgaps remain the sole graph defence.** They are
  JVM-only (reflection-based) and not the compile-time, all-target check #16
  hoped for, but they genuinely catch a broken classic-DSL binding, which the
  plugin does not. The "Stopgap until the Koin Compiler Plugin supports Kotlin
  2.4" comments are now slightly inaccurate in spirit — the plugin *supports*
  2.4.0, it just does not *cover our DSL* — but they are left in place pending a
  follow-up that either rewords them or revisits the approach.
- **No new build dependency or compile cost** for a plugin that verifies nothing
  here.
- **Re-open if** either (a) a future plugin release adds classic-DSL `get()`
  lambda tracing, or (b) the project chooses to migrate the DI surface to the
  plugin DSL / annotations and adopt `startKoin`/`@KoinApplication`. At that
  point the compile-time check could supersede the reflection stopgaps and this
  ADR should be revisited.
