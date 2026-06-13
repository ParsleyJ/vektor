# 18 — v1.0.0 hardening + docs + release

Status: completed

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

The release-readiness slice. All features are landed; this issue locks them in for v1.0.0: documentation, public-API audit, POC archive deletion, ≥80% in-scope resvg pass-rate verification, soft perf targets verified on baseline devices, SemVer v1.0.0 tag.

**KDoc audit:**

- Every public symbol in `:vektor-core`, `:vektor-parser`, `:vektor-render`, `:vektor-compose`, `:vektor-samples` has KDoc.
- Public symbols: every `fun`, `class`, `interface`, `object`, `typealias`, `val` / `var` at the top level or in a public type.
- KDoc covers: what the symbol does, what its parameters mean, what it returns, what it throws (if anything), example usage where non-obvious.
- Add a CI check (e.g., `dokka-validator` or a custom check) that flags missing KDoc on public symbols.

**README (`/Users/pj/VeKTor/README.md`):**

- Quickstart: 10-line code sample for the simplest case (load SVG, render in Compose).
- Module overview: when to use which of the 4 library modules.
- Mutation API quickstart: 10 lines showing `doc.set(id, attr, v)` driving state.
- Slot dispatch quickstart: 15 lines showing a slot replacing an SVG node with a Button.
- Rasterize quickstart: 5 lines showing XML → PNG bytes.
- Asset loading quickstart: 5 lines pointing at the 5 platform recipes (linked).
- Five platform asset-loading recipes:
  - `docs/recipes/asset-loading-android-coil.md`
  - `docs/recipes/asset-loading-desktop-urlconnection.md`
  - `docs/recipes/asset-loading-ios-nsurlsession.md`
  - `docs/recipes/asset-loading-web-fetch.md`
  - `docs/recipes/asset-loading-headless-jvm-urlconnection.md`
  - Each is a complete, runnable `AssetResolver` implementation with `class HttpAssetResolver : AssetResolver { ... }` + a usage example.
- SVG feature support matrix: in scope / explicit non-goals (mirror the PRD §SVG Feature Scope).
- Performance targets (mirror the PRD §Success Criteria).
- License + contribution guidelines.

**Migration guide (`docs/migration-from-poc.md`):**

- One page. Shows old POC API → new v1 API for the common use cases (parse, mutate, render in Compose, slot dispatch). About 10 lines of before/after code per use case.

**POC archive deletion:**

- `git rm -r vektor-core-poc-archive/` — everything in `poc-archive/` is gone.
- Remove the `vektor-core-poc-archive` reference from `settings.gradle.kts`.
- Update any docs that reference the POC archive.

**Resvg pass-rate verification:**

- Run `:vektor-render:jvmTest --tests com.parsleyj.vektor.render.suite.ResvgSuiteTest` on all 5 surfaces.
- Compute: number of in-scope entries passing at SSIM ≥ 90 / total in-scope entries.
- v1 acceptance: ≥ 80% on every surface. Text-heavy entries get the per-target tolerance documented in `expected.toml` (±5 SSIM).
- Generate a PRD-aligned report at `vektor-render/build/reports/vektor/v1-acceptance-report.html`: per-surface row, per-feature column, pass/fail count + percentage, links to fixture diffs.

**Performance verification:**

- Run a simple hand-authored benchmark on baseline devices (Pixel 7, M1 MacBook, iPhone 13):
  - `renderTree` on a 100-node doc — measured over 100 iterations, report median + p95.
  - `toCanvas` on the same — median + p95.
  - `SvgRenderer.draw` on the same — frame-time histogram across 60 frames.
  - `rasterize` 256×256 of the same — median + p95.
  - Memory: working set after loading the doc (heap-sampled).
- Document results in `docs/v1-perf-baseline.md`. Numbers must be within the PRD targets (or documented exceptions noted).

**v1.0.0 release:**

- Bump version to `1.0.0` in `gradle/libs.versions.toml` or the equivalent versioning location.
- Tag the release commit `v1.0.0`.
- Publish to Maven (or whatever publishing target is configured — out of scope if no publishing is wired up).
- Write a release-notes document at `CHANGELOG.md` summarizing the v1.0.0 scope (feature list + non-goals + known limitations).

**Final cross-target validation:**

- All 4 demo apps run on their respective platforms, exercising every feature added through issues 04–17.
- Headless JVM CI test passes.
- All unit/UI tests pass.
- Resvg report meets the ≥80% bar.
- Perf report meets soft targets.

## Acceptance criteria

- [ ] Every public symbol has KDoc (CI check passes).
- [ ] README is complete with quickstart, module overview, 5 platform recipes, feature matrix, performance targets, license.
- [ ] Migration guide `docs/migration-from-poc.md` exists and covers parse + mutate + render + slot.
- [ ] `vektor-core-poc-archive/` is deleted; `settings.gradle.kts` updated.
- [ ] Resvg report shows ≥80% in-scope at SSIM ≥ 90 on every surface (Android, Desktop, iOS, Web, headless JVM); report linked at `vektor-render/build/reports/vektor/v1-acceptance-report.html`.
- [ ] Perf report `docs/v1-perf-baseline.md` shows numbers within PRD targets on Pixel 7 + M1 MacBook + iPhone 13.
- [ ] Version bumped to `1.0.0`; `v1.0.0` git tag created.
- [ ] `CHANGELOG.md` summarizes v1.0.0 scope.
- [ ] All four KMP demos run on their platforms with every v1 feature working.
- [ ] All unit + UI tests pass on all 5 surfaces.
- [ ] Headless JVM CI test passes.

## Blocked by

- `06-basic-shapes-a11y-nodes.md`
- `07-path-arc-to-cubic.md`
- `10-clippath-rendering.md`
- `11-gradients.md`
- `12-use-expansion.md`
- `15-slot-compose-ui-tests.md`
- `16-image-asset-loading.md`
- `17-viewbox-preserveaspectratio.md`

## Comments

**2026-06-13 (implemented):** Agent-core slice shipped as PR #15
(`issue-18-v1-hardening-release`), per the grilled plan. Done in the PR:

- **Quality gates** — spotless 8.6.0 + ktlint 1.8.0 (full standard ruleset; only
  `standard:filename` disabled, for function-oriented modules + `main.kt`) and a
  focused detekt KDoc gate (`UndocumentedPublic*` over `*Main` source sets), both
  wired into `./gradlew check`; a GitHub Actions CI workflow. Every public symbol
  now has KDoc.
- **POC archive deleted** (`git rm`; nothing referenced it — `settings.gradle.kts`
  needed no edit). Apache-2.0 `LICENSE` + `NOTICE` + `CONTRIBUTING.md`; README
  rewrite; 5 `AssetResolver` recipes; `docs/migration-from-poc.md`; `CHANGELOG.md`.
- **Resvg acceptance** — `acceptanceReport` + ≥80% gate; report at
  `vektor-render/build/reports/vektor/v1-acceptance-report.html`. JVM rate **90.9%
  (602/662)**.
- **Perf** — `RUN_PERF=1`-gated benchmark (no CI gate) + `docs/v1-perf-baseline.md`
  x86_64-JVM reference.
- **Version/group** — `com.parsleyj` / `1.0.0`.

Deviations (surfaced + approved): resvg/perf measured on **JVM / x86_64** only;
Android/iOS/Web surfaces, the named perf devices, on-device demo runs, the
publishing destination + wiring, and the `v1.0.0` tag (post-merge SHA) are tracked
in `RELEASE_CHECKLIST.md`. Nothing was published; repo stays private. iOS test
targets are unrunnable on the x86_64 host (no arm64 simulator). `SvgRenderer.draw`
is marginally over the 4 ms soft target on the 2018 x86_64 reference part
(documented; PRD baselines are faster ARM SoCs).
