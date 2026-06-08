# 01 — Scaffold modules + POC archive

Status: ready-for-human

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

Lay down the four-module + samples + four-demo skeleton that the rest of v1 builds on. No SVG semantics yet — every module compiles and is empty besides the scaffolding hooks that the tracer bullet will fill in.

- Create the four library modules with the R2 dependency graph: `:vektor-core` (no Compose deps; only `kotlinx.collections.immutable` + `kotlinx.coroutines.core`), `:vektor-parser` (depends on core), `:vektor-render` (depends on core + `compose-ui-graphics` + `compose-ui-text`), `:vektor-compose` (depends on render + `compose-runtime` + `compose-ui`).
- Create `:vektor-samples` KMP module exposing a single shared `App()` composable in `commonMain` that displays a `Text("VeKTor rewrite in progress")` placeholder.
- Wire all four demo apps (`:androidApp`, `:desktopApp`, `:iosApp`, `:webApp`) to consume `:vektor-samples`' `App()`. None of them should still be `Text("VeKTor rewrite in progress")` stubs only — they all call `App()`.
- Move the existing POC source (`vektor-core/` directory containing `com.parsleyj.vektor.poc.*`) to `vektor-core-poc-archive/`, drop it from the active source set, leave it on-disk per D10. The directory move must precede the fresh `:vektor-core` module creation (the names collide).
- Update `settings.gradle.kts` to reference the new modules and the archived POC root.
- All five surfaces (Android, Desktop, iOS, Web, headless JVM consuming `:vektor-core` + `:vektor-parser` + `:vektor-render`) compile clean from `./gradlew assemble`.

No SVG features land in this issue. The four library modules export nothing beyond skeleton packages.

## Acceptance criteria

- [ ] `./gradlew :vektor-core:assemble :vektor-parser:assemble :vektor-render:assemble :vektor-compose:assemble :vektor-samples:assemble` succeeds.
- [ ] `./gradlew :androidApp:assemble :desktopApp:assemble :iosApp:assemble :webApp:wasmJsBrowserDistribution` all succeed.
- [ ] All four demo apps run and display the shared `App()` placeholder ("VeKTor rewrite in progress") on their respective targets.
- [ ] `vektor-core-poc-archive/` exists, contains the original POC source, and is NOT in any active gradle source set.
- [ ] `kotlinx.collections.immutable` is a transitive dependency reachable from `:vektor-core`.
- [ ] `:vektor-render` does not depend on `compose-runtime` or `compose-ui` (only `compose-ui-graphics` + `compose-ui-text`).
- [ ] `:vektor-compose` is the ONLY module that depends on `compose-runtime`.
- [ ] `settings.gradle.kts` lists the five new modules and the four demo apps.

## Blocked by

None — can start immediately.
