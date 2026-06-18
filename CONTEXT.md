# VeKTor — Domain Context

The project glossary and cross-cutting facts that the engineering skills should
read before exploring the codebase. See `docs/agents/domain.md` for how this file
is consumed. PRDs and issues live as GitHub issues in `ParsleyJ/vektor-svg`.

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
