# Testing map — which suite guards which change

`./gradlew check` runs everything below plus the spotless/ktlint and detekt
KDoc gates. This page maps *the kind of change you're making* to *the tests
that will catch you* — and to the ones you should extend.

## The suites

| Suite | Where | Oracle | What it proves |
|---|---|---|---|
| Unit tests | `commonTest` in every module | — | Stage-local behavior: coercion in `vektor-parser`, model/edit semantics and projection math in `vektor-core`, brush/effect logic in `vektor-render` |
| `ResvgSuiteTest` | `vektor-render/src/jvmTest/.../suite/` | resvg (tiny-skia) PNGs, vendored git submodule | Pixel parity on the upstream resvg conformance corpus; per-fixture SSIM floors in `vektor-render/test-resources/expected.toml` |
| `CustomFixtureSuiteTest` | same | resvg run on hand-authored fixtures | Features resvg implements but its suite doesn't cover (`test-resources/custom-fixtures/`, ADR-0013) |
| `CharmCorpusSuiteTest` | same | Chromium PNGs (committed) | Real-world icon corpus (30 thin-stroke icons), single floor 95 |
| `WptCorpusSuiteTest` | same | Chromium PNGs (committed) | Curated W3C web-platform-tests `/svg` slice — one feature per file, floors in `corpus/wpt-expected.toml` |
| `SmokeSuiteTest` | same | tiny self-contained fixtures | The suite harness itself (policy branches, scoring) |
| Headless `*RenderTest` | `vektor-render/.../headless/` | per-test pixel assertions | Feature-targeted pixel proofs without a corpus |
| `ConformanceTraceabilityTest` | `vektor-conformance/src/test/` | SVG 1.1 requirement catalog (`docs/conformance/`) | Every `implemented` requirement has a covering `@covers`-tagged test and every marker names a real id — graduated enforcement, ADR-0023 |
| Compose UI tests | `*.composition.*` packages in `vektor-compose` / `vektor-samples` (opt-in `-Pcomposition`) | Compose test clock | Composition contracts: slot dispatch, recomposition scoping, onIssue liveness, overlays, semantics, catalog navigation |
| `PerfProbe` | `vektor-render` (opt-in) | perf targets | `RUN_PERF=1 ./gradlew :vektor-render:jvmTest --tests "*PerfProbe*"` — soft targets, not CI-gated (`docs/perf-baseline.md`) |
| `AnimatedVektorPerfProbe` | `vektor-compose` (opt-in) | perf targets | Same `RUN_PERF=1` gating — the `AnimatedVektor` per-frame fold + re-projection cost (`docs/perf-baseline.md`) |

One metric on every pixel suite: **luma×alpha SSIM** (Rec.601 luma × alpha),
floor-pinned per fixture. Floors are *ratchets*: `floor(measured) − margin`, so
scores may drift within the margin but a real regression fails loudly.

## Manifest policy (`expected.toml` and friends)

Each fixture entry is one of:

- **numeric floor** — enforced minimum SSIM;
- **`"skip"`** — not scored (unsupported feature; always has a reason comment);
- **`"fail"`** — *regression sentinel for a known gap*: the build stays green
  while the fixture scores < 90, and **fails when it starts passing**, telling
  you to graduate it to a numeric floor. If your feature work trips a
  "graduate to a numeric floor" failure, that is good news — measure and pin.

Pin/re-pin procedures: `vektor-render/test-resources/RESVG_SUITE_PIN.md` (resvg
submodule + floors) and `tools/oracle/ORACLE_PIN.md` (Chromium oracle,
`tools/oracle/render_oracle.py`, corpus floors).

## Change type → what to run / extend

| You changed… | Extend | Will catch regressions |
|---|---|---|
| Attribute coercion / element parsing | `vektor-parser` unit tests | parser tests; resvg suite if the feature is rendered |
| Model types, edit lenses, `Build` DSL | `vektor-core` (+ `vektor-build`) unit tests | core tests; every suite downstream |
| Style cascade / inheritance | `vektor-core/style` unit tests | `CascadeStyleTest` + resvg suite |
| Projection (geometry, paint, text, clip/mask/filter) | `vektor-core/projection` unit tests + a pixel proof | resvg suite + corpora — most fixture floors live here |
| Renderer / platform actuals | headless `*RenderTest` | resvg suite (JVM/Skiko path); **note Android actuals have no pixel oracle in CI — test on device/emulator** |
| Compose layer (Vektor, AnimatedVektor, slots, painter) | `vektor-compose` tests | compose tests only — pixel suites don't exercise composition |
| New rendered feature | see the ADR-0013 decision tree in [`adding-a-feature.md`](adding-a-feature.md#c-prove-it-which-tests-adr-0013-decision-tree) | — |
| A test that proves an SVG 1.1 normative statement | tag it `@covers SVG11.<section>.<ordinal>` and graduate the catalog entry to `implemented` (`docs/conformance/README.md`) | `ConformanceTraceabilityTest` fails on an `implemented` requirement with no covering test, and on markers naming unknown ids |

## Practical notes

- Compose UI tests in any `*.composition.*` package are **excluded from every
  default test task on every target** (JVM, iOS simulator, JS/wasm browser):
  they block on Skiko's `waitForIdle`, which never settles outside a controlled
  environment — on the iOS simulator a single such test spins for 75+ minutes.
  Opt in with `-Pcomposition` where a framebuffer is available. The gate lives
  in `build-logic/src/main/kotlin/convention.kmp-library.gradle.kts`.
- The resvg suite needs the submodule:
  `git submodule update --init --recursive`.
- The full acceptance report lands in `vektor-render/build/reports/vektor/`
  after `:vektor-render:jvmTest`.
- Corpus suites print an *advisory* score table when their `ENFORCE_FLOORS`
  flag is off — that mode exists only for re-pinning after adding fixtures
  (one run yields a ready-to-pin floor table).
- Two env-gated diagnostic probes live beside the suites (dev tools, never
  CI-run): `FeImageDebugProbe` (`RUN_FEIMAGE_DEBUG=1`) and
  `ShapeFixtureScoreProbe` (`RUN_SCORE_PROBE=1`).
- SSIM is lenient on flat/uniform images (two solid rectangles of different
  colors can still score ~84) — a suspiciously-passing new fixture deserves a
  visual diff before you trust it.
