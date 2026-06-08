# 03 — Test infrastructure: resvg suite + SSIM + headless JVM CI gate

Status: ready-for-human

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

The two test seams that gate every later phase: the resvg-suite per-phase oracle and the headless JVM rasterize CI test.

**resvg suite + SSIM:**

- Add `resvg-test-suite` as a git submodule under `vektor-render/test-resources/resvg-suite/`, pinned to a specific commit (record the commit SHA in a `RESVG_SUITE_PIN.md` adjacent to the submodule).
- Implement a pure-Kotlin, deterministic SSIM (Structural Similarity Index) function in `:vektor-render`'s `commonTest`. Inputs: two `ImageBitmap`s of the same dimensions. Output: a `Float` in `[0, 100]` (scaled so 100 = identical). Reference any standard SSIM formulation; document the constants.
- Build `ResvgSuiteTest` in `:vektor-render`'s `jvmTest`: walks the submodule's `.svg` fixtures, calls a stub `Vektor.rasterize` (returns a known-bad bitmap for now), SSIM-compares against the resvg expected-PNG counterpart, reports per-entry score.
- Add `expected.toml` at `vektor-render/test-resources/expected.toml`. Initially empty (every suite entry is implicitly `skip`). The harness must pass against this empty manifest (zero entries asserted, zero failures).
- Define the `expected.toml` schema: `[entries]` table with one entry per fixture path, each entry can be `skip`, `fail`, or a numeric SSIM floor (e.g., `90`). Document with inline comments.
- Per-target SSIM tolerance for text-heavy entries: schema supports `per_target = { android = 88, desktop = 90, ios = 85, web = 80, jvm = 90 }` overrides on a per-entry basis. Required for entries flagged `text_heavy = true`.

**Headless JVM CI test:**

- New gradle task `:vektor-render:jvmTest --tests com.parsleyj.vektor.render.headless.HeadlessJvmRasterizeTest`.
- The test imports `:vektor-render` from a `main()`-style entry (not under `@Composable`), calls `runBlocking { Vektor.rasterize(stubDoc, IntSize(64, 64)) }`, asserts the returned `ImageBitmap` is non-null and has the requested dimensions.
- The test must NOT initialize `compose-runtime` — verified by either (a) excluding `compose-runtime` from the test's runtime classpath, or (b) asserting via reflection that no `androidx.compose.runtime.*` class is loaded during the call.
- For this issue, `Vektor.rasterize` is a stub returning a `Color.Transparent`-filled bitmap of the requested size — real rendering lands in issue 05.

## Acceptance criteria

- [ ] `vektor-render/test-resources/resvg-suite/` exists as a git submodule pinned to a recorded commit.
- [ ] `RESVG_SUITE_PIN.md` documents the pinned SHA and how to update it.
- [ ] Pure-Kotlin SSIM implementation in `:vektor-render` `commonTest`, with unit tests covering: identical bitmaps → 100, all-different bitmaps → low value, known reference pairs from the SSIM literature within ±1 of the published score.
- [ ] `expected.toml` schema documented; harness parses it correctly.
- [ ] `./gradlew :vektor-render:jvmTest --tests com.parsleyj.vektor.render.suite.ResvgSuiteTest` passes against an empty `expected.toml`.
- [ ] `./gradlew :vektor-render:jvmTest --tests com.parsleyj.vektor.render.headless.HeadlessJvmRasterizeTest` passes with a stub `rasterize`.
- [ ] The headless test fails (or is documented to fail) if `compose-runtime` is loaded during the call.

## Blocked by

None — can start immediately.
