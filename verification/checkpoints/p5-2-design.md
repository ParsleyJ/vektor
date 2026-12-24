# Checkpoint P5.2 — the last package moves, hosts and tooling, and the final evidence run: design

Recorded 2026-12-23 on `f8117ce1`, against the baseline `7ed9e393`. It assumes the P5.1 slices
S0–S3 land as designed. Nothing was moved for this note. Paths are relative to the repository root;
`core/…` is short for `vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/…` and `render/…`
for `vektor-render/src/commonMain/kotlin/com/parsleyj/vektor/render/…`.

**Short answer.** After P5.1 the final gate still lists 141 declarations and 5 packages, all in core
and render. No step owns them: each earlier step left them as "not this phase". Seven move slices
bring the gate to 0 / 0, four in core and three in render. The two modules share no Kotlin file, so
the two can move in parallel, and neither has to wait for P5.1. An eighth slice closes the
gate and corrects the documents.
Samples, hosts, conventions, conformance and test support need no code change: apart from three lines
in the KSP processor they are byte-identical to the baseline. What P5.2 has left there is proof. Most of
the evidence runs on this host today; the gaps are an Android phone, an iOS device run and Compose
on JS in Karma.

## Runs on this head

| Run | Result |
|---|---|
| `:vektor-konsist:finalGateTest` | Fails by design: 194 declarations, 5 packages (75 core, 66 render, 53 compose). Minus the 53 that P5.1 moves: **141 / 5**. The third check, every library module is scanned, passes. |
| `:webApp:jsBrowserDistribution :webApp:wasmJsBrowserDistribution` | Both build. Served locally and opened in headless Chrome 159, both load Skia and draw the catalog and the linear-gradient demo. The two gradient screenshots are byte-identical. The only console error is a missing `favicon.ico`. |
| `:vektor-render:wasmJsBrowserTest`, turned on for one run by an init script | 105 of 105 pass. The reason given for disabling it (`vektor-render/build.gradle.kts:101–108`: Karma cannot load Skiko) no longer holds on this host. |
| `xcodebuild` of `iosApp` for an iPhone 17 Pro simulator (iOS 26.5), then install and launch | Builds, starts and draws the catalog. No demo was opened. |
| Exceptions against the baseline | Detekt baselines 128 rows → 125 (`config/detekt/baseline.xml` 95 → 92, `baseline-analysis.xml` 33 → 33). Three rows gone, three rewritten for a new package, none added. All `config/konsist/K-*.txt` are empty. |
| Public API dumps against the baseline | No diff in any `*/api/*` file |

Everything else below is read, not run, unless it says so.

## Inventory A: the 141 declarations and 5 packages

Why each group is still there, and where it should end. "Named for no phase" quotes the table in
`p4-2-design.md:97–107`.

| Group | Count | Where | Why it is still there | Right end |
|---|---|---|---|---|
| Style table | 54 | `core/style/StyleProps.kt`: `StyleProp` :26, 51 `*Prop` rows :59–559, `presentationProps` :582, `StyleAccumulator` :652 | P4.2 moved the cascade and left the table for "a style-model step" (its D5 = A). None followed. | `core.style.internal.domain`. The public `presentationPropertyNames` :771 stays in `StyleProps.kt`, so the JVM class `StylePropsKt` survives. |
| Style defaults | 2 | `Style.kt:726 SvgInitialValues`, `ResolvedStyle.kt:182 resolved` | Same | Same package |
| Node rewriters | 6 | `core/model/SvgNode.kt` :900 `emptyChildren`, :910 `withNodeId`, :947 `withStyle`, :977 `withTransform`, :1017 `withData`; `Attribute.kt:54 attribute` | Left at P4.1 for "the node-model step" | `core.model.internal.domain`, beside the edit kernels. `emptyChildren` has no caller in main or test: **delete**. |
| Paint resolution | 6 | `core/paint/GradientResolution.kt` :25, :55, :72, :124, :381; `PatternResolution.kt:40` | Named for no phase | `core.paint.internal.domain`, whole files |
| Paint internals | 1 package | `core/paint/internal`: `PaintProjection`, `PatternProjection`, `CssColorParser`, `CssNamedColors` | Same | Projections → `core.paint.internal.domain`. The colour parser and its keyword table → `core.paint.internal.inbound`: parsing a text format is not domain work (ADR-0035 §1). Only the public `Color.parse` calls them (`Color.kt:4–7, :89`). |
| Colour prefixes | 2 | `Color.kt` :9 `HEX_COLOR_PREFIX`, :11 `RGBA_FUNCTION_PREFIX` | Same | With the shared vocabulary, in `core.internal.domain`. The writer uses them too (`writer/internal/inbound/Colors.kt:5–6`) and may not import another adapter. |
| Shared vocabulary | 1 package | `core/internal/SvgVocabulary.kt` (2 constants) | Out of scope at P4.3 (`p4-3-design.md:28`) | `core.internal.domain`, which exists |
| Geometry | 1 + 1 package | `core/geometry/Length.kt:7 PERCENT_SCALE`; `core/geometry/internal/FloatMath.kt` (5 tolerances) | Named for no phase | `core.geometry.internal.domain` |
| Path kernels | 4 + 1 package | `core/path/PathBounds.kt` :14, :32, :120; `PathLength.kt:392 flattenedChords`; `core/path/internal/ShapeGeometry.kt` | Named for no phase; P4.4 confirmed no move of its own (`p4-4-design.md:148–154`) | `core.path.internal.domain`. `flattenedChords` shares the private `flatten` :325 and `FlattenedPath` :160 with four public functions, so the flattening engine moves and `PathLength.kt` keeps the public four. |
| Colour and angle constants | 12 | `render/ColorEncoding.kt` (11), `render/AngleConversion.kt:4` | Drawing stayed outside the role packages at P3.2 | `render.internal.domain` |
| Android effect decisions | 6 | `render/AndroidEffectGaps.kt` :45, :69, :110; `AndroidEffectPlan.kt` :21, :197, :216 | P3.2 kept `AndroidEffectPlan` in place "to keep the API dump stable" (`p3-2-render-preparation.md:17`). Checked: true for the KLIB dump, see D1. | `render.internal.domain`: pure, no platform import |
| Dropped-effect report | 5 | `render/EffectDegradation.kt` :29, :44, :61 and its two actuals | Not extracted | :44 and :61 are pure → domain. The `expect` :29 and its actuals → `render.internal.outbound`; its only production caller is there (`DocumentPreparationBindings.kt:27`). |
| Brushes, bitmaps, measurer, paths | 19 | `GradientBrush*` 6, `PatternBrush*` 3, `ImageDecoding*` 4, `TextMeasure*` 3, `ComposeInterop.kt` 2, `PathTranslator.kt:42` | "Not this phase" | `render.internal.outbound`: every file binds Compose or platform graphics. The public `DefaultImageDecoder` stays (`ImageDecoding.kt:25`). |
| Rasterizer leftovers | 2 | `VektorRasterizer.kt` :66 `MAX_QUALITY`, :674 `documentFit` | "Not this phase" | `MAX_QUALITY` beside `encodeImage`. `documentFit` is called only by `DocumentFitTest` and `PerfProbe`; the live fit is :586–620. **Delete** it (D4). |
| Encoding | 1 package | `render/internal/EncodeImage.kt` and two actuals | Known since P3.2 (`:120`) | `render.internal.outbound` |
| Text and canvas renderer | 22 | `ComposeCanvasRenderer.kt` :67, :747, :769; `ComposeTextInterop.kt` 5; `FontMatching.kt` 4; `TextDrawing.kt:47`; `TextLayoutHorizontal.kt` 4; `TextLayoutVertical.kt` 3; `TextPathLayout.kt` 2 | P3.3 ruled the boundary stays `TreeRenderer` itself and extracted nothing further. That was about use cases; the files' package was not decided. | `render.internal.outbound`, the adapter behind the public `TreeRenderer`. `FontMatching.kt` splits: `reportUnresolvedFonts` :111 is public and stays; `genericFontFamily` :69 has no outside caller and becomes **private**. |

Totals: 138 move, 2 are deleted, 1 becomes private, none needs to become public. Only
`AndroidEffectPlan` was a candidate for a named exception; the ruling on D1 moved it instead.

**What the moves cost.** No friend access changes: the 11 core internals `vektor-build` has
rows for (`config/konsist/edges.tsv`) are none of these. No `@PublishedApi` exists in core, build or render. The
path-keyed rules that follow the files:

| Rule | Rows |
|---|---|
| K-07 (`vektor-konsist/…/ReadabilityChecks.kt`) | :47 style table, :61 `ShapeGeometry`, :66 `CssNamedColors`, :460 `ComposeInterop`, :465 `TextLayoutVertical` |
| K-15 (`BoundaryChecks.kt:18`) | `ImageDecoding.skiko.kt` |
| Detekt | Same-name moves keep their rows. Rewritten: 3 that embed the package (`CssColorParser`, `PathBounds`, `PatternProjection`), 3 for the rewriters leaving `SvgNode.kt`, 2 for `flattenCubic`/`flattenQuad` leaving `PathLength.kt`. No new rows. |
| Source guard | `PaintResolutionSourceGuardTest.kt` :41, :44, :47 read three paint files by path |
| Documents | `ARCHITECTURE.md` :206–210, :282–288; `CONTEXT.md` :17, :100; `docs/adding-a-feature.md` :41–55, :92; `docs/filters.md` :12, :77; `docs/talkative-code.md:107`; ADR-0001 :51, :79–80 |

## Inventory B: samples, hosts, conventions, conformance, test support

`git diff 7ed9e393 HEAD` over `vektor-samples`, `androidApp`, `desktopApp`, `webApp`, `iosApp`,
`vektor-test-support`, `vektor-conformance`, `build-logic`, `vektor-build-ksp` and the settings files
shows one file: `BuildTwinsProcessor.kt`, 3 lines added and 2 removed.

| Area | Today | Already satisfied | Left |
|---|---|---|---|
| Samples (`vektor-samples`, 62 main and 22 test files) | Depends on compose and build only (`vektor-samples/build.gradle.kts:25–26`) | No `.internal.` import anywhere; no friend grant, so the compiler enforces it. 108 tests, with the reference spread among them. | Nothing in code |
| Hosts (`androidApp`, `desktopApp`, `webApp`, `iosApp`) | One entry file each, over `vektor-samples` | Same. No prior wiring to restore: it never changed. | Launch evidence. No earlier checkpoint records a started host; the web and iOS simulator starts above are the first. |
| Conventions (`build-logic/…/convention.kmp-library.gradle.kts`) | Targets, `explicitApi()`, composition filter, per-module detekt | Unchanged; gate 1 covers it | Nothing |
| Conformance | `ConformanceTraceabilityTest` over `docs/conformance/` | Green at every step | Nothing |
| Test support (`vektor-test-support`, 6 files) | `api(kotlin.test)` from `commonMain` (`build.gradle.kts:48`) | Every consumer is a test source set | Record the edge as intended (`ownership-map.md` §8, B5) |
| Architecture checks (`vektor-konsist`) | `FinalGateTest` runs in the default test task since S8 | Edge manifest, role and layout checks run by default | Nothing |
| Replay and probes (`verification/`) | 7 replay cases, JVM link check, 16 perf workloads, edit microbenchmark | JVM only | Swift and browser probes are promised and absent (`verification/consumers/README.md`, "Not covered yet") |

**Physical splits.** An artifact split has to show a forbidden dependency that the current checks let
through, and that the split would stop. One blind spot was found (first row). It does not pay for a new
artifact.

| Candidate | What it would stop | Today | Verdict |
|---|---|---|---|
| Core edit kernels in their own artifact, to end the whole-module friend grant of `vektor-build` | A 12th core internal used by `vektor-build` | Fails when it is imported or named in full: the manifest lists 11 allowed symbols and K-20 rejects others. K-20 does not see constructor calls (`Build.kt` and `BuildDsl.kt` call 26 internal node constructors that have no row) or a member call on an already imported type (`ownership-map.md` §8, B1). | Defer. It would add a published artifact and move ABI to close one blind spot. |
| Domain packages as Gradle modules | A domain file importing Compose or an adapter | Fails K-19 | Defer |
| Test support without `api(kotlin.test)` | A production module inheriting a test library | No production consumer; a new edge fails K-20 | Defer |
| Separate Compose slots artifact | Slots code reached from the plain painter | Same adapter by design (P5.1) | Defer |

## Gaps

1. **The divergence ledger** (`verification/alignment.md`) was empty, though two main commits after the
   baseline were in this branch: `3348057f` (documentation) and `8684351a` (projection cache key). Replay
   still passed after that merge, so no replay case sees the second one. **Filled** since: four rows.
2. **Oracle revision.** The oracle and the performance baseline sit at `7ed9e393`. Two more core and
   render fixes are on their way to main, so the final comparison needs a new recording (D5).
3. **Paint has no timing.** No perf workload draws a gradient, pattern, marker, mask or clip
   (`verification/consumers/perf/…/Workloads.kt`, `SlotMatrix.kt`). S4 moves exactly that code. **Closed**
   for gradients and patterns by `project/paint-servers` and `raster/paint-servers` (`PaintServers.kt`);
   markers, masks and clips still have none.
4. **Hit testing has no timing** either; `flattenedChords` (S1) serves only it.
5. **Fonts, touch and disposal in a started host** have no recorded run on any target. Tests cover them,
   the applications do not.
6. **Stale records.** `ownership-map.md`, the alignment table, the status of ADR-0034 and
   `verification/consumers/README.md` described an earlier state. **Corrected** 2026-12-24 (S8).
7. **Neutral wording.** Checkpoint notes under `verification/checkpoints/` and four ADRs carried working
   references that mean nothing to a reader of the repository. **Done** 2026-12-24 (S8).

## Slices

One commit each, all mechanical: package moves, file splits, imports. No logic changes. Two lanes:
core S1 → S2 → S3 → S4 and render S5 → S6 → S7. "Files" counts main and test files that move or change
an import, by a name search, so it is an upper bound. Later slices edit the same import blocks, so roll
back within a lane from the latest commit.

| Slice | Scope | Files (main + test) | Rows and docs | Gate after, alone | Risk | Rollback |
|---|---|---|---|---|---|---|
| **S1** core: constants, geometry, path | `PERCENT_SCALE`, `FloatMath`, `SvgVocabulary`, the 2 colour prefixes, `PathBounds`, `ShapeGeometry`, the flattening engine | 23 + 11 | K-07 :61; detekt `PathBounds`, `PathLength`; ADR-0001 :79 | −7 / −3 | Low. `PathLength.kt` is the one real split. | Revert |
| **S2** core: node model | 4 rewriters and `attribute`; delete `emptyChildren` | 15 + 9 | Detekt `SvgNode.kt` ×3 | −6 | Low. The rewriters are exhaustive `when`s and move whole, with their two private helpers. | Revert |
| **S3** core: style table | `StyleProps.kt` but its one public property; `SvgInitialValues`; `resolved` | 23 + 31 | K-07 :47; `CONTEXT.md:100`; `docs/talkative-code.md:107` | −56 | Medium: largest diff, and the table and `Style.INITIAL` initialise each other across a file-class boundary that moves. `PresentationPropTableStructureTest` and the cascade tests cover it; JS and Wasm initialise files lazily, so run their tests too. | Revert |
| **S4** core: paint | `GradientResolution`, `PatternResolution`, both projections → domain; colour parser → inbound | 15 + 10 | K-07 :66; detekt ×2; source guard paths; `ARCHITECTURE.md:282`; `docs/adding-a-feature.md:48–50, :92` | −6 / −1 | Medium: no timing sees it (gap 3) | Revert |
| **S5** render: neutral decisions | Constants, `AndroidEffectGaps`, `AndroidEffectPlan`, the pure half of `EffectDegradation`; its `expect`/`actual` → outbound | 15 + 4 | `docs/filters.md:12, :77`; the KLIB dump under D1 | −23 | Low, once D1 is ruled | Revert |
| **S6** render: platform drawing | Brushes, decoding, measurer, `ComposeInterop`, `PathTranslator`, `EncodeImage`, `MAX_QUALITY`; delete `documentFit` | 26 + 15 | K-07 :460; K-15 :18; `ARCHITECTURE.md:208–210` | −21 / −1 | Medium: `expect`/`actual` pairs on two platform source sets | Revert |
| **S7** render: text and canvas renderer | The 7 files of the last inventory row | 8 + 10 | K-07 :465; detekt rows keep their file names; `ARCHITECTURE.md:206, :287–288` | −22 | Medium: hottest render path | Revert |
| **S8** close | `FinalGateTest` joins `:vektor-konsist:test`; its task, exclusion and KDoc note go; ADR-0035's "legal until it is moved" sentence, ADR-0035 §2 on areas of one module sharing domain code, `docs/talkative-code.md:212–223`, `ownership-map.md`, ledger, alignment table, gap 7. **Done 2026-12-24**, together with the two slot declarations of D12 | `vektor-konsist/build.gradle.kts`, `FinalGateTest.kt`, documents | — | 0 / 0, and enforced from then on | Low | Revert |

### Gate progression

| Lane | Progression (declarations / packages, this lane's share) |
|---|---|
| Core | 75 / 4 → S1 68 / 1 → S2 62 / 1 → S3 6 / 1 → S4 0 / 0 |
| Render | 66 / 1 → S5 43 / 1 → S6 22 / 0 → S7 0 / 0 |
| Total | 141 / 5 → 0 / 0, in any interleaving of the two lanes |

**S5 landed in two parts.** D1 was still open when the render lane reached it, and each of its options
moves the rest of the row the same way. S6 and S7 therefore went first (66 / 1 → 45 / 0 → 23 / 0), then S5
without `AndroidEffectPlan.kt`: 20 declarations, which leaves 3 / 0. Those three (`AndroidEffectPlan`,
`ShadowGeometry`, `planAndroidEffect`) waited in their file for the ruling, which was A. They moved last
(3 / 0 → 0 / 0). `AndroidEffectPlan` is now a sealed class with `internal` nested types, because Kotlin
does not accept `internal` on a type nested in an interface. The KLIB dump loses the 18 rows and changes
nowhere else; the JVM dump does not change.

**What can run in parallel.** The two lanes, with each other and with P5.1. Core, render and compose do
not see each other's internals, so no Kotlin source file is in two of them. They meet only in
`ReadabilityChecks.kt`, `config/detekt/*.xml`, `ownership-map.md` and `ARCHITECTURE.md`, on different
lines. Each gate count above is therefore the lane's own share; P5.1's 53 entries come off separately.
Inside a lane, run in order: S1 and S3 share 12 files, S3 and S4 12, S1 and S4 8, S6 and S7 8. S2 overlaps
S1 in one test file, so it could run beside S1. S5 needs D1 first; if that waits, S6 can
go ahead of it, with five shared files to merge. S8 comes last, after P5.1 as well.

### Per-slice evidence

- `apiCheck`, core, build, parser and render `jvmTest`, `:vektor-konsist:test`, `finalGateTest` count
  as in the table, `detekt`, `:vektor-conformance:test`; then `spotlessCheck` alone.
- Compiles for JVM, Android, iOS simulator arm64, JS and Wasm. S5 and S6 move `androidMain` and
  `skikoMain` actuals, so for them a JVM build proves little.
- `verification/replay.sh compare` and the three negative controls.
- S3 also `:vektor-core:jsBrowserTest` and `:vektor-core:wasmJsBrowserTest`.
- S7 also the focused text tests (`*TextLayoutTest *TextPathPlacementTest *FontResolverRenderTest`) and
  `-Pcomposition :vektor-compose:jvmTest :vektor-samples:jvmTest`.
- After S8: `check -Pcomposition`.

## Performance

A package move changes no call graph. The JVM risk is a function that crosses into another file class,
and S1 and S3 have those. A small holder class added during an earlier move cost 24 bytes per parse until
`perf.sh` caught it (`p4-3-design.md:320`), so measure at the end of each lane, not only at the end of
the step.

| Slice | Workloads that see it (`verification/perf.sh`) | Not seen |
|---|---|---|
| S1 | `project/render-tree-100`, `raster/*`, all eight `splice/*` (`pathTightBounds`) | Hit testing |
| S2 | `parse/synthetic-100`, `build/dsl-100`, `project/render-tree-100` | Edits: `verification/edit-bench.sh` times them |
| S3 | `project/render-tree-100`, `raster/*`; `root-fill-set`, `parse-style` and `write` in the edit benchmark | — |
| S4 | Solid paint only, through `project/*` and `raster/*` | Gradients, patterns (D6) |
| S5 | None: the constants are inlined and the Android half does not run on the JVM | Android |
| S6 | `draw/synthetic-100`, `raster/synthetic-100`, `raster/nested-images` | Gradient and pattern brushes |
| S7 | `raster/text-labels`, `raster/text-free-control`, `draw/synthetic-100` | Vertical and path text |

One `perf.sh` run takes 4 to 4.5 minutes (12 pairs) and needs an idle host. The last recorded run
passed on all 16 workloads. The one before was UNSTABLE on `raster/text-labels` alone (spread 0.158), so
plan for a repeat.

## Final evidence checklist

All of it runs on one commit, the final candidate, against one baseline revision. "Now" means before
the code is final. Times come from logs where there is one, otherwise the cell says "no log".

| # | Item | Command or device | On this host today? | Missing | Time |
|---|---|---|---|---|---|
| 1 | Main merged, baseline moved, oracle re-recorded | Merge main; new detached baseline worktree with the resvg submodule; `replay.sh record`; new `DEFAULT_BASELINE`; ledger rows | Yes | The fixes still on their way to main | Replay compare about 20 s; record captures twice |
| 2 | Baseline self-replay and negative controls | `replay.sh compare <baseline>`, `negative-controls.sh` | Yes | — | About 20 s each |
| 3 | JVM and KLIB public API | `apiCheck`, plus an empty `*/api/*` diff against the baseline | Yes | Two reviewed diffs: D1 removes 18 KLIB rows, D12 renames one generated class in the JVM dump | In gate 1 |
| 4 | Precompiled client linkage | `verification/consumers/link-check.sh <baseline> <candidate>` | Yes | — | No log |
| 5 | Gate 1: unit tests, Konsist with the final gate, detekt, conformance | As in "Per-slice evidence" | Yes | — | 0.3–1.5 min warm |
| 6 | Full check | `check -Pcomposition` | Yes, with one known failure: Compose on JS in Karma (106 of 172 in compose, 9 of 108 in samples) because Skia is not loaded | — (D8: item 12 stands in, the Karma failure is a recorded exception) | 1.5–3.5 min warm, 23 min cold |
| 7 | JVM replay, headless | `replay.sh compare`, 7 cases, 9,403 corpus rows | Yes | — | About 20 s |
| 8 | Slot suites and group stress | `*SlotSpliceTest`, `*SlotGeometryTest *SlotInputTest *SlotRecompositionTest`, `*SlotsReferenceSpreadTest`; the eight `splice/*` workloads | Yes | Layout with memo reuse has a benchmark only once P5.1's is merged; paint and input have counters, not times | Tests seconds; workloads in item 9 |
| 9 | JVM performance | `verification/perf.sh`; `edit-bench.sh`; `RUN_PERF=1` `*PerfProbe*` | Yes, on an idle host | — | 4–4.5 min per run |
| 10 | iOS simulator | `iosSimulatorArm64Test` for every module, inside item 6; build, launch and screenshot of `iosApp` | Tests yes. Host app: **yes, tried** on this head, up to the catalog screen | A way to tap into a demo: the simulator command line cannot | In item 6; app about 1 min warm |
| 11 | iOS device: launch, fonts, clipping, touch, frame times | `iosApp` on a device | **Possible, not tried.** An iPad mini (6th generation) is paired and available, one signing identity is valid and the project names a team | Someone to unlock it and accept the install; no automated test task exists for a device | No log |
| 12 | Browsers, JS and Wasm host | Both `:webApp:*BrowserDistribution`s served locally and opened in pinned Chrome with the installed browser CLI | **Yes, tried by hand** on this head: both hosts start and draw | A small script that keeps the steps repeatable | Both distributions: under 3 min; the check itself seconds |
| 13 | Render tests on Wasm | `:vektor-render:wasmJsBrowserTest`, on by default since D7 | **Yes, tried:** 105 of 105 | — | 35 s warm |
| 14 | Android API 31+ device: render and Compose | `-PandroidDeviceTests=true :vektor-render:connectedAndroidDeviceTest`, same for compose | **No: no device attached.** Ran before on API 35: render 105 of 105, compose 162 of 172 with the same 10 failures on the baseline | The phone over USB | No log |
| 15 | Android performance | The perf workloads on that phone | No | The phone, and a runner: `perf.sh` is JVM only | No log |
| 16 | Android API 24–30 | — | No. Device tests need API 31 | Ruled: reported "not verified" | — |
| 17 | Android artifact: AAR signatures and resources | The AAR of each Android library module, both revisions, compared | Should build (not run) | A comparison step; `apiCheck` has no Android dump | No log |
| 18 | Desktop and Android hosts start | `:desktopApp:run`; `:androidApp:assembleDebug`, installed on the phone | Desktop yes; Android build only | The phone | No log |
| 19 | Exceptions and edges | Detekt and Konsist rows against the baseline; `config/konsist/edges.tsv` | Yes, done above for this head | — | Seconds |
| 20 | Comparison index | One note: commit, toolchain, each item's outcome, blocked targets named as blocked | Yes | — | — |

**Prepare now, before the code is final:** the ledger rows for the two merged commits, the
baseline worktree script, the browser script (12), the Wasm trial (13), the AAR comparison (17), the
iOS device rehearsal (11), the gradient workload (D6, it must exist on both sides before the baseline
run), the empty index (20) and the wording pass (gap 7).

**Only on the final commit:** 1 to 10 in that order, then 11, 12, 14, 15 and 18, then the index. Any
later code change restarts items 3 to 9 and the device runs it can affect.

### Moving the baseline to the final main

1. Merge main into the candidate with a merge commit, once the last fix is on it. One such fix changes
   how overlapping slots are reported. `replace_parent_and_child_reports_child_missing`
   (`SlotSpliceTest.kt:463`) pins today's report, so its expectation changes in that merge.
2. Add one ledger row per main commit since `7ed9e393`, saying whether it can affect a comparison.
3. Check out a clean detached worktree at that main commit, with the resvg submodule.
4. `verification/replay.sh record` there. Keep the old oracle directory beside the new one: both are
   ignored by git and keyed by revision, so neither overwrites the other.
5. Change the revision in `replay.sh`, `negative-controls.sh`, `alignment.md` and
   `verification/consumers/README.md`.
6. Baseline against itself, then the negative controls, then the candidate. A candidate difference here
   is either a merge mistake or a regression. The oracle is not edited to remove it.

## Decisions

Taken as recommended: D2, D3, D4, D5, D6, D7, D10 and D11, all A. D5 follows the rule that the oracle
is re-recorded only at phase boundaries, D10 the rule that a split must first show a violation the checks
cannot express. D8 is A as well: the browser host is the evidence for Compose on JS, and the Karma failure
is a recorded exception. D1 was ruled A, and so was D12, on 2026-12-24. Still open: **D9** (before the final
evidence run).

| # | Question | Options | Recommendation |
|---|---|---|---|
| D1 | `AndroidEffectPlan` leaks into the KLIB dump. The type is `internal`, but its nine subtypes are marked `public`, and the Compose compiler emits a stability property and getter for each: 18 rows, `vektor-render.klib.api:79–87, :95–103`. Moving the file renames those rows. | **A:** move it, mark the subtypes `internal`, and accept one reviewed dump diff that only removes the 18 rows. **B:** move it as is; the 18 rows change name. **C:** leave the file where it is and name its 3 declarations as the gate's only exception. | **A.** No consumer can name the type, so nothing can link to those rows, and the dump becomes truer. Internal types without `public` members have no such rows today (`ShadowGeometry`, `BitmapKey`: verified). That the marking removes them is suspected; S5 proves it first, and falls back to C if any other row moves. |
| D2 | The CSS colour parser | **A:** `core.paint.internal.inbound`. **B:** `core.paint.internal.domain` with the rest. | **A.** ADR-0035 already rules on text formats, and only a public facade calls it. |
| D3 | The style table | **A:** move it (S3). **B:** keep it in `core.style` and exempt the file in the gate. | **A.** It is 56 of the 141 entries. An exemption that large would leave the gate proving little. |
| D4 | `documentFit`, which only tests call | **A:** delete it; the two tests call the public `viewBoxFit` through a private helper. **B:** move it unchanged. | **A.** Production uses another function, so today's test pins code nobody runs. |
| D5 | When to re-record the oracle | **A:** once, at the main revision merged last, after S8. **B:** now, and again at the end. | **A,** if no more than the known fixes land. The slices compare against the current oracle, which passes. Choose B if a fix changes what a replay case records. |
| D6 | Timing for paint before S4 | **A:** add one gradient-and-pattern workload to the perf consumer first. **B:** rely on replay and the source review. | **A.** It is a small addition to an existing harness, and any significant repeatable slowdown is meant to block. Baseline and candidate both run the new consumer, so no recorded number is lost. |
| D7 | Wasm render tests | **A:** delete the line that disables them and its comment. **B:** leave them off and run them by init script for the final evidence only. | **A.** They pass today, and it is the only render evidence on Wasm. One line, test-only, reversible; confirm on CI's browser before the merge. |
| D8 | Compose on JS, which fails in Karma | **A:** item 12 is the evidence for JS; the Karma failure stays a recorded exception. **B:** fix the Karma setup before the merge. **C:** report Compose on JS as not verified. | **A.** The host runs the same Compose and Skia code in a real browser and draws correctly. B is a tooling problem that main has too. |
| D9 | iOS device | **A:** use the paired iPad for launch, fonts, clipping, touch and frame times. **B:** simulator only, device reported "not verified". | **A,** by hand, with a written script. It closes the oldest open target. |
| D10 | Physical splits | **A:** defer all four. **B:** pick one and make its case. | **A.** No forbidden dependency gets past today's checks except the friend-grant blind spot. |
| D11 | The gate after it reaches zero | **A:** it joins the default test task and its separate task goes. **B:** it stays on request. | **A.** Otherwise the first stray `internal` declaration goes unnoticed. |
| D12 | `DefaultVektorSlotScope` and `NoSlots`, the last two `internal` declarations outside a role package (`p5-1-design.md`, "Two declarations that stay") | **A:** make both `private` in `Vektor.kt` and accept one generated class renamed in the JVM dump, `ComposableSingletons$SlotKt` → `ComposableSingletons$VektorKt`. **B:** two named exceptions in the final gate. | **A.** The gate then has no exception. |

## Open

| Item | Status |
|---|---|
| Can `core.paint.internal.domain` and `core.projection.internal.domain` import each other? They do today under other names (`PaintProjection.kt:41` imports `ReferenceResolution`; four projection files import `PaintProjection`). No check forbids it, and ADR-0035 §2 spoke of "the area's own domain". S8 aligned the text, which now allows it and names the cycle; breaking the cycle is not a move. | Known, still there |
| Initialisation order of the style table after S3 on JS, Wasm and iOS | Suspected risk; the tests named in S3 settle it |
| `webApp/src/webMain`: compiled or not (`ownership-map.md` §5, question 4) | Yes. The host's only entry point is in `webMain`, and both distributions built from it start in a browser |
| Does a `DocumentProjectionCache` hit serve another decoder's tree (`ownership-map.md` §5, question 11)? | Open; a behaviour question, not part of these moves |
| Ten Compose tests fail on Android API 35, on the baseline as well | Known; not a regression |
| Fixes that land on main after the last merge | Each one repeats items 1 to 9 |
