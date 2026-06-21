# VeKTor — Domain Context

The project glossary and cross-cutting facts that the engineering skills should
read before exploring the codebase. See `docs/agents/domain.md` for how this file
is consumed. PRDs and issues live as GitHub issues in `ParsleyJ/vektor-svg`.

## Code organization

`vektor-core` is organized into subpackages — `geometry`, `model`, `paint`,
`style`, `projection`, `path` — with cross-cutting entry/utility code (`Build`,
`Issues`, `Images`, `A11y`, `CoreKoin`) flat at the module root, and
implementation in per-area `.internal` packages. Each module puts its **public
entry points** at the short root `com.parsleyj.vektor.*`, **implementation** in
`com.parsleyj.vektor.<module>.*`, and **private** code in
`com.parsleyj.vektor.<module>.internal`. The full layout rule, the file-naming
rule, and the rationale are recorded in **ADR-0001**; the per-module Koin DI
isolation in **ADR-0002** (`docs/adr/`).

## Platform / build topology

VeKTor's premise is **zero platform-specific demo code**: a single Compose
`App()` in `:vektor-samples` (`commonMain`) is the only demo surface, and every
KMP target hosts it through a thin platform entry point. As of v1.0.0 prep this
premise held across **all** targets — Android, Desktop (JVM), iOS, and
Web (Wasm + JS) all render the real shared `App()`.

### iOS and Web went live early (reconciles PRD R9)

PRD requirement **R9** planned for iOS and Web to remain **stubbed until
Phase 12**. In practice both went live ahead of that plan, and this is
*expected, good* drift — the zero-platform-code premise meant the real demo
"just worked" on every target rather than needing platform stubs:

- **iOS** — `:vektor-samples` `iosMain` hosts the shared `App()` via
  `MainViewController()` (`ComposeUIViewController { App() }`).
- **Web** — `:webApp` (`webMain`, Wasm + JS) calls the shared `App()` from
  `main()` via `ComposeViewport { App() }`.

R9's "stubbed until Phase 12" status is therefore **superseded**: there is no
stub to retire, because no stub was ever needed.

### `:iosApp` is intentionally not a Gradle module

`settings.gradle.kts` includes `:androidApp`, `:desktopApp`, and `:webApp`,
but **deliberately omits `:iosApp`**. The iOS app is a plain Xcode project
(`iosApp/`, product `VeKTor`) that consumes the `:vektor-samples` Kotlin
framework **directly** — it links the framework whose `baseName = "Vektor"`
and builds it through the Gradle task
`:vektor-samples:embedAndSignAppleFrameworkForXcode` (invoked from the Xcode
"Run Script" build phase). The Swift side does
`import Vektor` and calls `MainViewControllerKt.MainViewController()`.

> Note: each KMP module sets its own iOS framework `baseName`
> (`VektorCore`, `VektorParser`, `VektorRender`, `VektorCompose`,
> `VektorTestSupport`); the **demo-hosting** framework consumed by Xcode is
> `:vektor-samples`'s, baseName **`Vektor`** (not `VektorRender`).

### `:vektor-render` hand-wires the `skikoMain` source set

`:vektor-render` is the one module that customizes its KMP source-set
hierarchy. It declares a custom intermediate source set, **`skikoMain`**, that
groups every **Skiko-backed** target so the Skiko-based `actual`s are written
once instead of four times:

- **In the `skikoMain` group:** **JVM**, **JS**, **WasmJs**, and **iOS** — all
  share the Skiko PNG-encoder `actual` (`encodePng`, going through Skiko's
  `Image.makeFromBitmap(...).encodeToData(PNG)`).
- **Outside it:** **Android** is the lone target with its own `actual` under
  `androidMain`, using the native `Bitmap.compress(PNG, …)` path (it avoids the
  Bitmap → Skia round-trip Compose MP itself warns against).

`skikoMain` is declared as a **template group** inside
`applyDefaultHierarchyTemplate { … }` rather than as hand-wired `dependsOn`
edges. This is load-bearing: under **Compose-MP 1.11.1** (with **Kotlin
2.4.0**), customizing the source-set graph otherwise causes Kotlin's **default
hierarchy template to not be applied**, which orphans the intermediate
`iosMain` parent — `iosArm64Main`/`iosSimulatorArm64Main` would lose their
shared `iosMain`. Re-declaring the template (with the skiko group inside it)
keeps it active, which both silences the "Default Hierarchy Template not
applied" warning **and** restores the
`iosArm64Main`/`iosSimulatorArm64Main → iosMain` edges.

**Revisit on a Kotlin / Compose-MP bump.** The orphaning is a behaviour of the
hierarchy template under the current toolchain versions; a Kotlin or Compose-MP
upgrade may make the explicit `applyDefaultHierarchyTemplate { … }` redundant
(or change its shape). Re-check this block whenever those versions move.

This wrinkle is deliberately **module-local** to `:vektor-render` (the only
module needing a shared Skiko `actual`). The shared
`convention.kmp-library` plugin declares the common target set but **not** this
skiko group; keep the `skikoMain` block in `:vektor-render`'s own build file
rather than promoting it into the convention plugin.
