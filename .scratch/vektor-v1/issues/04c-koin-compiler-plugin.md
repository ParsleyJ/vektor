# 04c — Adopt the Koin Compiler Plugin once it supports Kotlin 2.4

Status: needs-info

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

Apply the Koin Compiler Plugin (`io.insert-koin.compiler`, 1.0.0+) to
`:vektor-core`, `:vektor-render`, and `:vektor-parser` so the Koin
dependency graphs introduced in issue 04b are verified natively at
compile time (missing bindings, circular dependencies, qualifier
collisions), replacing the reflection-based jvmTest stopgap.

**External blocker:** plugin 1.0.0 crashes with a `ClassCastException`
at plugin registration under Kotlin 2.4.0 —
[InsertKoinIO/koin#2431](https://github.com/InsertKoinIO/koin/issues/2431)
(open as of 2026-06-11). This issue stays `needs-info` until a plugin
release declares Kotlin 2.4.x support; do not downgrade the project
toolchain to work around it.

Once unblocked:

- Add the `io.insert-koin.compiler` Gradle plugin to the three library
  modules (version via `libs.versions.toml`).
- Confirm compile-time graph verification fires (e.g. break a binding,
  observe a compile error, restore).
- Decide whether the three `*ModuleVerifyTest` jvmTest gates
  (`Module.verify()`) are deleted or kept as belt-and-braces; record
  the choice in ADR 0001 (amend).
- Check wasmJs/js/iOS targets still compile and test green — RC-era
  releases fixed several non-JVM IR crashes; verify none regress.

## Acceptance criteria

- [ ] Koin Compiler Plugin applied to core/render/parser; build fails at
      compile time on a deliberately broken binding.
- [ ] All targets compile; full test suite green.
- [ ] ADR 0001 amended with the plugin adoption (and the fate of the
      `verify()` stopgap tests).

## Blocked by

- External: [InsertKoinIO/koin#2431](https://github.com/InsertKoinIO/koin/issues/2431)
  (Koin Compiler Plugin incompatible with Kotlin 2.4.0). No tracker-local
  blockers.
