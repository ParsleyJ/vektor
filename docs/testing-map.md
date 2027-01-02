# Testing map — which suite guards which change

`./gradlew check` runs the test suites below (except opt-in and manual checks) plus the spotless/ktlint gate, the
detekt KDoc gate, and `apiCheck` (the committed public-ABI dumps under
`<module>/api/`). This page maps *the kind of change you're making* to *the
tests that will catch you* — and to the ones you should extend.

## The suites

| Suite | Where | Oracle | What it proves |
|---|---|---|---|
| Unit tests | `commonTest` in every module | — | Stage-local behavior: coercion in `vektor-parser`, model/edit semantics and projection math in `vektor-core`, brush/effect logic in `vektor-render` |
| `ResvgSuiteTest` | [JVM suite](../vektor-render/src/jvmTest/kotlin/com/parsleyj/vektor/render/suite/) | resvg (tiny-skia) PNGs, vendored git submodule | Pixel parity on the upstream resvg conformance corpus; per-fixture SSIM floors in `feature-rasterize/test-resources/expected.toml` |
| `CustomFixtureSuiteTest` | same | resvg run on hand-authored fixtures | Features resvg implements but its suite doesn't cover (`test-resources/custom-fixtures/`, ADR-0013) |
| `CharmCorpusSuiteTest` | same | Chromium PNGs (committed) | Real-world icon corpus (30 thin-stroke icons), single floor 95 |
| `WptCorpusSuiteTest` | same | Chromium PNGs (committed) | Curated W3C web-platform-tests `/svg` slice — one feature per file, floors in `corpus/wpt-expected.toml` |
| `WikimediaCorpusSuiteTest` | same | macOS Chromium PNGs (committed) | 21 text-free maps, diagrams and illustrations; enforced per-fixture floors in `corpus/wikimedia-expected.toml` |
| `SmokeSuiteTest` | same | tiny self-contained fixtures | The suite harness itself (policy branches, scoring) |
| Headless `*RenderTest` | [Headless JVM tests](../vektor-render/src/jvmTest/kotlin/com/parsleyj/vektor/render/headless/) | per-test pixel assertions | Feature-targeted pixel proofs without a corpus |
| `PerfProbe` | `vektor-render` (opt-in) | perf targets | `RUN_PERF=1 ./gradlew :feature-rasterize:jvmTest --tests "*PerfProbe*"` — soft targets, not CI-gated (`docs/perf-baseline.md`) |
| Konsist rules | `:vektor-konsist` | architecture and code rules | Enforces structural and source conventions |
| Conformance traceability | `:vektor-conformance` | SVG 1.1 requirement catalog | Checks implemented requirements have covering tests |
| Verification harness | [`verification/`](../verification/) scripts (manual) | baseline and candidate worktrees | Performance, replay and other verification checks |

Pixel suites use **luma×alpha SSIM** (Rec.601 luma × alpha); see the
[floor policy](testing.md#two-tier-floor-policy).

## Manifest policy (`expected.toml` and friends)

Each fixture entry is one of:

- **numeric floor** — enforced minimum SSIM;
- **`"skip"`** — not scored (unsupported feature; always has a reason comment);
- **`"fail"`** — *regression sentinel for a known gap*: the build stays green
  while the fixture scores < 90, and **fails when it starts passing**, telling
  you to graduate it to a numeric floor. If your feature work trips a
  "graduate to a numeric floor" failure, that is good news — measure and pin.

`ManifestCoverageLintTest` rejects missing entries for paired resvg, charm and
WPT fixtures; explicitly triage Wikimedia fixtures too. The full policy, the
failed-fixture decision tree, and the floor re-pin ritual live in [`testing.md`](testing.md).

Pin/re-pin procedures: `feature-rasterize/test-resources/RESVG_SUITE_PIN.md` (resvg
submodule + floors) and `tools/oracle/ORACLE_PIN.md` (Chromium oracle,
`tools/oracle/render_oracle.py`, corpus floors).

## Change type → what to run / extend

| You changed… | Extend | Will catch regressions |
|---|---|---|
| Attribute coercion / element parsing | `vektor-parser` unit tests | parser tests; resvg suite if the feature is rendered |
| SVG writer | `SvgWriterTest` (markup), `SvgWriterStyleTest` (every style property) and `SvgWriterProjectionTest` (drawing) in `vektor-parser`; `WrittenTextRenderTest` (text pixels) in `vektor-render` | the same four, and `SvgWriterCorpusRoundTripTest` over the resvg suite |
| Model types, edit lenses, `Build` DSL | `vektor-core` (+ `vektor-build`) unit tests | core tests; every suite downstream |
| Style cascade / inheritance | [Style unit tests](../shared-project/domain/src/commonTest/kotlin/com/parsleyj/vektor/shared/project/domain/) | `CascadeStyleTest` + resvg suite |
| Projection (geometry, paint, text, clip/mask/filter) | [Projection unit tests](../shared-project/domain/src/commonTest/kotlin/com/parsleyj/vektor/shared/project/domain/) + a pixel proof | resvg suite + corpora — most fixture floors live here |
| Renderer / platform actuals | headless `*RenderTest` | resvg suite (JVM/Skiko path); **note Android actuals have no pixel oracle in CI — test on device/emulator** |
| Compose layer (Vektor, slots, painter) | `vektor-compose` tests | compose tests only — pixel suites don't exercise composition |
| New rendered feature | see the ADR-0013 decision tree in [`adding-a-feature.md`](adding-a-feature.md#c-prove-it-which-tests-adr-0013-decision-tree) | — |

On an Android device, four tests of `vektor-compose` fail, because Android has no text measurer
outside a composition and draws no `feImage`: both `FontResolverCompositionTest` cases about nested
SVG images, "an SVG picture whose font resolver throws appears once a new one works" in
`ImageLoadExceptionCompositionTest`, and "an edit keeps a picture in a filter on screen" in
`DocumentChangeTest`.

## RED scaffolds — pending tests, honestly labelled

A **RED scaffold** is a test written ahead of its implementation: it states the
contract and fails on purpose. `check` stays green *by construction*, so a
scaffold is parked with `kotlin.test.Ignore` — the one `@Ignore` that compiles
on every KMP target — carrying a reason that names the pending work:

```kotlin
@Ignore("RED: tracks the pending angle parser")
@Test
fun `parseSvgAngle converts rad to degrees`() { … }
```

`grep -rn 'RED: tracks'` then lists every pending scaffold in the repo, and
each hit names its pending work. When GREEN lands, the *same* commit removes **both**
the annotation and whatever header prose described the pending state — keeping
the reason and the spec text, dropping only the status claim.

A passing test whose KDoc still says it fails ("every test below fails until
the GREEN impl is wired", "the accessor is a `TODO()` stub") is a defect in its
own right: it tells the next reader the suite is red when it isn't. Treat stale
"this is RED" prose exactly like a stale comment on live code — fix it in
place.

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
  after `:feature-rasterize:jvmTest`.
- Corpus suites print an *advisory* score table when their `ENFORCE_FLOORS`
  flag is off — that mode exists only for re-pinning after adding fixtures
  (one run yields a ready-to-pin floor table).
- SSIM is lenient on flat/uniform images (two solid rectangles of different
  colors can still score ~84) — a suspiciously-passing new fixture deserves a
  visual diff before you trust it.
