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

### `:vektor-build` — document construction and mutation API

`:vektor-build` holds the **`Build` object + DSL scopes + edit lenses**
(`set`, `get`, `append`, `remove`, `replace`), extracted from `vektor-core`
for tidiness. Its only upstream dependency is `vektor-core`.

**Package layout (ADR-0001 §5 façade):** the public entry points (`Build`,
`document`, edit lenses) sit at the short root `com.parsleyj.vektor.*`;
scope types, builder vocabulary, and `VektorDsl` live at
`com.parsleyj.vektor.build.*`. The Gradle module name `vektor-build` does not
match the short root package — intentional, consistent with the other façade
modules.

**Receiver-free DSL:** the build DSL uses Kotlin context parameters
(`context(scope: XScope) fun …`, block params `context(XScope) () -> Unit`),
not extension receivers. See **ADR-0003** for the rationale.

**Friend-path seam (the wrinkle to record):** `vektor-build/build.gradle.kts`
wires per-target Kotlin friend-path compiler flags so the module can call
`vektor-core` `internal` symbols (node constructors, `SvgDocument` ctor, the
`*Internal` edit kernels, `nodeIdForSvgId`) without widening any core symbol to
`public`. The flags differ per target:

- **JVM / Android:** `-Xfriend-paths=<jar-path>`
- **JS / WasmJs:** `-Xfriend-modules=<klib-path>`
- **Native:** `-friend-modules=<klib-path>`

All paths are resolved to plain `String`s before being passed to the compiler
so the Gradle **configuration cache** can serialize them cleanly. A benign
`w: libraries in -friend-modules not included in -library` warning on Native
targets is expected (KGP behavior, not an error).

**Consumers** that need `implementation(projects.vektorBuild)`: `:vektor-parser`
and `:vektor-samples` `commonMain`; the test source sets of `:vektor-core`,
`:vektor-render`, and `:vektor-compose`.

**Gate-list wrinkle:** `vektor-build` is included in the detekt KDoc gate's
hardcoded `kdocGateMainSourceDirs` list in the root `build.gradle.kts`.

**Detached block twins:** every `context(ContainerScope)` DSL builder in `BuildDsl.kt` has a matching `Build.*` twin that runs the same block scope, collects its children/runs/stops, and returns the constructed node detached (not appended to any parent) — for use as `SvgDocument.append` / `replace` payloads.

**Attribute DSLs (`com.parsleyj.vektor.build`):** three groups of helpers drop cleanly into unchanged `style=` / `transform=` builder parameters. `style { }` (`StyleScope` in `StyleBuild.kt`) mirrors named `Style` setters; `Color` values auto-wrap to `Paint.Solid`. `transform { }` (`TransformScope` in `TransformBuild.kt`) mirrors `Affine` companion factories as context setters that post-multiply in declaration order (first setter = leftmost / outermost SVG transform). `rgb` / `rgba` / `hex` / `color` build `Color` values; `deg` / `rad` convert or tag angle units before passing to the radian-taking `rotate`, `skewX`, and `skewY` setters.

### CSS cascade (STR-1, ADR-0011)

CSS is **on by default** since STR-1: `Parse.parse` passes `css = CssPolicy.Inline`
unless the caller opts out with `CssPolicy.None`. The cascade resolves at parse
time — `<style>` block rules are matched against each element's tag, id, class,
attributes, and structural position, and the winning declarations are merged into
the node's resolved `Style`, `transform`, and typed geometry fields. The
downstream model and render pipeline see only resolved values; no selectors
survive into `SvgDocument`. External or linked CSS (`@import`,
`<?xml-stylesheet?>`) is out of scope — VeKTor has no CSS resolver.

### Conditional processing (STR-2, ADR-0012)

`<switch>` and the conditional-processing attributes (`requiredFeatures`,
`requiredExtensions`, `systemLanguage`) are resolved at parse time — after the
CSS cascade, before `Build.document`. The prune collapses each `<switch>` to the
first child whose conditions pass, and drops any directly-rendered element
(`<g>`, shapes, `<use>`, `<image>`, `<text>`, root `<svg>`) whose conditions
fail. Definitional elements (`<clipPath>`, `<defs>`, `<symbol>`, gradients,
`<filter>`, `<pattern>`) are **immune** — their conditional attributes are
ignored, matching the resvg oracle. A failing root `<svg>` produces an empty
document (blank canvas). The `systemLanguages` config defaults to `["en"]`;
callers needing a different language environment pass it to the public `parse()`.
