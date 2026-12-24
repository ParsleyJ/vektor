# Checkpoint P5.1 — Compose adapter (PreparedSvgState, Vektor, SlotHost, SvgPointer, SlotInput): design

Scope of P5.1: after P4.4, use C/D/S, `OnIssueLivenessTest` and the complete slot matrix; include
VektorViewState queries, SlotHitShapes invalidation and eight-element parity; restore the prior
publication and hit routing together if frame ownership diverges.

Worktree head `c0c8a558`. Paths below are relative to
`vektor-compose/src/commonMain/kotlin/com/parsleyj/vektor/compose/` unless they name a module.
Compose has only `commonMain` and `commonTest` source sets, so no platform file names these
declarations.

**Short answer.** The final gate already requires a move. Every one of the 53 vektor-compose entries
in the final gate's list is a top-level `internal` declaration in the public package
`com.parsleyj.vektor.compose`. No later step owns them. The move is mostly mechanical: one inbound
adapter for the Compose-bound code, plus a small `compose.internal.domain` for five functions and
classes that already use only core types. No slot use case: no pure slot logic is large enough to
justify one (see "Boundary question"). Proposed: four slices (S0 tests, S1 domain, S2 slot publication
and hit routing together, S3 the rest). The vektor-compose share of the final gate goes 53 → 47 → 17 → 2;
the totals that really came out are in "Outcome". Two entries, `DefaultVektorSlotScope` and `NoSlots`,
stay in `Slot.kt` until their own decision (see "Two declarations that stay").

## Characterization

### Acceptance letters
- **C**: `:vektor-render:jvmTest` plus the focused text tests (`TextLayoutTest`, `TextPathPlacementTest`,
  `FontResolverRenderTest`).
- **D**: `-Pcomposition :vektor-compose:jvmTest :vektor-samples:jvmTest`.
- **S**: `*SlotSpliceTest` (core), `*SlotGeometryTest *SlotInputTest *SlotRecompositionTest` (compose,
  `-Pcomposition`), `*SlotsReferenceSpreadTest` (samples).

### Runs on this head (JVM)
| Run | Result |
|---|---|
| `:vektor-konsist:finalGateTest` | fails by design: **194 declarations / 5 packages**. All 5 packages are core and render. **53 of the 194 declarations are vektor-compose.** |
| `-Pcomposition :vektor-compose:jvmTest` (full) | pass, 172 tests in 35 classes, 0 failures/skips |
| `-Pcomposition :vektor-samples:jvmTest --tests '*SlotsReferenceSpreadTest'` | pass, 4/4 |

What the scope names, and where it lives (all in `vektor-compose/src/commonTest/.../compose/composition/`
unless noted):
| Item | Tests (count) | Status |
|---|---|---|
| Complete slot matrix | `SlotDispatchTest` 9, `SlotGeometryTest` 6, `SlotPaintOrderTest` 9, `SlotClipTest` 9, `SlotInputTest` 5, `SlotAnimationTest` 1, `SlotLifecycleTest` 8, `SlotTextTest` 2, `SlotRecompositionTest` 2, plus `SlotTextRunTest` 5 | all pass |
| `OnIssueLivenessTest` | 2 (`in_flight_load_routes_to_live_onIssue` :89, `mount_load_warning_routes_to_onIssue` :144) | pass |
| VektorViewState queries | no file of their own. `SlotGeometryTest.slot_bounds_and_transform_match_pixels` :139, `point_mapping_round_trips` :171, `zoom_pan_keeps_content_aligned` :197; `SlotsReferenceSpreadTest.load_proxy` :132 (`slotBounds` of eight slots) | pass; gaps below |
| SlotHitShapes invalidation | no test names `SlotHitShapes`. One clipped hit shape is exercised statically by `SlotInputTest.top_first_then_fallthrough` :177 (clipped corner falls through, :210–211) | **not pinned** |
| Eight-element parity | `vektor-samples/.../SlotsReferenceSpreadTest.parity_slots_vs_flattened` :203 (six photo and two text-box slots against a flattened document), plus `drag_proxy` :75 (120 frames, no template draw), `load_proxy`, `memory_proxy` :162 | pass |
| Memo reuse ("content-only change must not re-splice") | `SlotRecompositionTest.content_and_geometry_change_do_not_redraw_template` :34 asserts equal `templateDraws`, `projections` and `splices` across content and geometry changes (:65–67) | pass |
| Prepared state | `PreparedSvgReplacementTest` 3, `PreparedSvgCancellationTest` 1 | pass |
| Pointer | `PointerCaptureTest` 8, `PointerConsumptionTest` 6, `PointerToDocumentTest` 10 (plain unit tests, no Compose UI), `PointerDispatchTest` 9 | pass |

Compose `jsBrowserTest` has known environment failures, so it was not used.

### Performance numbers: reasoned only
Neither `verification/perf.sh` nor `verification/edit-bench.sh` exercises vektor-compose. The perf
consumer's workloads are parse, build, project, draw and raster
(`verification/consumers/perf/.../Workloads.kt:45–52`), plus the `splice/*` matrix (`SlotMatrix.kt`).
The draw and raster workloads go through render's Compose canvas with `CanvasDrawScope`, not through
`Vektor`. Nothing measures layout with memo reuse, slot placement, hit shapes or pointer dispatch in
nanoseconds. The only quantitative evidence is the work counters in `VektorInstrumentation`
(`VektorInstrumentation.kt:11–35`: template draws, projections, splices), asserted by
`SlotRecompositionTest` :65–67, `SlotLifecycleTest` :138 and `SlotsReferenceSpreadTest.drag_proxy`
:116. The slices below change no logic, so these counters are enough. No non-gating benchmark is
proposed. For nanoseconds, see D4.

## Inventory

All 53 are top-level `internal` declarations in the public package `com.parsleyj.vektor.compose`.
"Bound" means the declaration needs `androidx.*` (Compose) types. "Pure" means it uses only core types
and stdlib. The target column assumes D1 = A and D2 = B.

| File | Declaration (line) | Callers | Bound / pure | Target |
|---|---|---|---|---|
| `SlotHost.kt` | `SlotFrame` :59 (holds `GraphicsLayer`, `SlotPainter` :65) | `SlotHostState`, `Vektor.kt:465/:502`, `hitZIndex`, `measureTaps` | bound | inbound |
| | `SlotHostState` :76 (snapshot `published` :78, `declared` :82, `hitShapes` :85, memo :87–117) | `VektorViewState.kt:46`, `SlotHost`, `InputTargets.kt:119` | bound (snapshot state, `GraphicsLayer`) | inbound |
| | `SlotHost` :140 (`@Composable` `Layout`) | `Vektor.kt:438` | bound | inbound |
| | `publishedFrame` :195 | `Vektor.kt:465`, `:502` | bound (returns `SlotFrame`) | inbound |
| | `SlotIssueReporter` :212 (`report` :217–273) | `Vektor.kt:437`, `SlotHost` :181 | bound (reads `SlotEntry`, `SlotFrame`) | inbound |
| | `SlotPose` :404, `slotPose` :420–433 | `measureSlots` :384, `SlotHitShapes.shapeFor` (`SlotInput.kt:83`), `VektorViewState.kt:79` | affine math, but takes `SlotEntry` (`GraphicsLayer`, geometry lambda) | inbound (D3) |
| `SlotInput.kt` | `SharedSlotInputNode` :29, `sharedSlotInput` :57 | `SlotBox.kt:66`, `InputTargets.kt:109` | bound | inbound |
| | `SlotHitShapes` :63 (`shapeFor` :72–95, `retain` :98) | `SlotHostState` :85, `SlotHost` :178–179 | bound (Compose `Path`/`Shape`, `clipShape` :145) | inbound |
| | `SpliceRequest` :104, `PlacedTapBox` :110, `measureTaps` :116 | `SlotHost` :170/:180 | bound | inbound |
| | `hitZIndex` :132 | `measureSlots` :392, `measureTaps` :122 | pure logic, takes `SlotFrame` | inbound |
| `SlotBox.kt` | `SlotEntry` :33, `SlotBox` :58, `applyPlacement` :99 | `Slot.kt`, `SlotHost`, `InputTargets.kt:108` | bound | inbound |
| | `overlayPlacement` :130, `OverlayPlacement` :148 | `SlotHost.kt:453`, `InputTargets.kt:101/:108` | pure (`Rect`, `Affine.decompose`) | **domain** |
| `Slot.kt` | `DefaultVektorSlotScope` :115, `NoSlots` :136 | `SlotHost`; `Vektor.kt` slot defaults | bound | stay in `Slot.kt` (see "Two declarations that stay") |
| `InputTargets.kt` | `TapRegion` :45, `TapEntry` :52, `InputTarget` :57, `collectInputTargets` :67, `TemplateTapBox` :96 | `Vektor.kt:425/:452`, `Link.kt:136` | bound (`TemplateTapBox`); pure data | inbound (public `InputTargetTap` :39 stays) |
| `Link.kt` | `collectLinks` :68, `LinkTarget` :71, `collectLinkTargets` :81, `anyLink` :112, `LinkOverlayBox` :136 | `Vektor.kt:249/:418/:446` | mixed; one caller family | inbound (public `LinkActivation` :49 stays) |
| `VektorViewState.kt` | `publishFit` :113, `withView` :91, `toComposeMatrix` :99 | `Vektor.kt:330/:341/:463/:467/:503` | bound | inbound |
| | `viewZoom` :88 | `Vektor.kt:347/:474` | pure | **domain** |
| `SvgPointer.kt` | `PointerCapture` :99 | `svgPointerInput` :229 | pure (`NodeId`, map) | **domain** |
| | `pointerToDocument` :173, `inverseOrNull` :179 | `VektorViewState.kt:59`, `Vektor.kt:454`, `SvgPointer.kt:292`, `SlotInput.kt:92` | pure | **domain** |
| | `PointerScene` :83, `rememberSvgPointerModifier` :193, `svgPointerInput` :224, `PointerFrame` :242 | `Vektor.kt:273` | bound | inbound |
| | `consumesPointerChange` :325 | `SvgPointer.kt:299/:314` | pure, but takes public `SvgPointerKind` :32 | inbound (see D2) |
| `PreparedSvgState.kt` | `producePreparedSvg` :46 | `Vektor.kt:236`, `SvgPainter.kt:130` | bound (`produceState`) | inbound |
| `Vektor.kt` | `DefaultAssetResolver` :54 | `Vektor` defaults | pure | inbound (D2) |
| `VektorInstrumentation.kt` | `VektorInstrumentation` :11, `LocalVektorInstrumentation` :38 | `Vektor.kt`, `SlotHost`, tests | bound (composition local) | inbound |
| `ContentFit.kt` | `composeContentFit` :60 | `Vektor.kt:409`, `VektorViewState.kt:122`, `SvgPointer.kt:265` | bound (`ContentScale`, `Alignment`) | inbound |
| `SvgPainter.kt` | `intrinsicSizeOf` :32 | `rememberSvgPainter` | bound | inbound |
| `DebugOverlay.kt` | `drawDebugOverlay` :212, `FlashRect` :329, `NANOS_PER_MILLI` :34, `drawFlash` :343 | `Vektor.kt:478–526` | bound | inbound |

**Public surface that stays.** This is the interaction adapter's surface:
`Vektor` (both overloads), `VektorViewState` and `rememberVektorViewState`, `SlotPlacement`,
`SlotGeometry`, `SlotClipping`, `VektorSlotScope`, `SvgPointerKind`, `SvgPointerEvent`, `InputTargetTap`,
`LinkActivation` and `rememberSvgPainter`. The rest of the module's public surface stays with it:
`documentToCanvas`, `SvgIssues`, `rememberSvgIssues`, `DebugOverlay`, `FlashConfig`, `OverlayItem`,
`OverlayKind`, `computeOverlay`, `overlaySnapshot`, `flashDiff` and `flashAlpha`. All of it keeps its
package and file name in `com.parsleyj.vektor.compose`, so the API dump does not change. The `internal`
members inside `VektorViewState` (`fit` :43, `slotHost` :46) are members, not top-level declarations, so
the final gate does not count them.

**Two declarations that stay.** `DefaultVektorSlotScope` and `NoSlots` remain top-level `internal`
declarations in `Slot.kt`, and in the final gate's list, until their own decision:
- `DefaultVektorSlotScope` implements the public `sealed interface VektorSlotScope`. Kotlin accepts a
  direct implementation of a sealed interface only in the interface's own package, so moving it does not
  compile.
- The Compose compiler generates the class `ComposableSingletons$SlotKt` for the `NoSlots` lambda, and
  the JVM API dump lists that class. Moving `NoSlots` renames the class and its getter, so `apiCheck`
  fails without a new dump.

Neither publishes a frame or reads a hit, so frame publication and hit routing still share one package.

*Note (2026-12-24):* decided. Both are now `private` in `Vektor.kt`, `SlotHost` receives the scope as a
parameter, and the JVM dump lists `ComposableSingletons$VektorKt` instead of `ComposableSingletons$SlotKt`.

## Frame ownership

- **Producer.** `SlotHostState.update` (`SlotHost.kt:95`), called inside `SlotHost`'s measure block
  (:166). On a memo hit (:102–110: same `canvasTree` instance, `fit`, `SpliceRequest` and layers) it
  returns the last frame. Otherwise it counts a splice (:111), splices (:113) and assigns `published`
  (:117).
- **Published.** `published` is snapshot state (:78) and is written only on a miss. `declared` (:82) is
  written on every layout (:177). Geometry is not part of `SpliceRequest` (`SlotEntry.splice` :361 and
  `SlotSplice` carry marker, anchor, order, index and clipping), so a geometry-only change reuses the
  frame. `SlotRecompositionTest` :67 pins this.
- **Consumers in the same layout pass.** `measureSlots` (:179) places slot layers from the returned
  frame: pose from `slotPose`, z-index from `hitZIndex` (`SlotInput.kt:132`, paint index of the
  frame), hit shape from `SlotHitShapes.shapeFor` (clip chain from `spliced.clipChains`, cached per
  marker on chain plus template box, `SlotInput.kt:72–95`). `measureTaps` (:180) does the same for tap
  boxes.
- **Consumers in the draw pass.** The template canvas draws `publishedFrame(...)?.spliced?.tree` with
  the frame's painter (`Vektor.kt:465–475`). The debug overlay reads the same frame (:502).
- **Consumers at query and event time.** `VektorViewState.pose` combines `published` with `declared`
  and evaluates the geometry lambda when the query runs (`VektorViewState.kt:76–80`).
  `TemplateTapBox` hit-tests `slotHost.published?.spliced?.tree` when the pointer goes down
  (`InputTargets.kt:119–129`).
- **Not a consumer.** `SvgPointer` hit-tests the unspliced `prepared.tree` (`Vektor.kt:273`). It
  computes its own fit from the pointer-input node's size (`SvgPointer.kt:264–272`) and hits through
  `frame.tree.hitTest` (:294).

**Where publication and hit routing could diverge.** They agree today because one object,
`SlotHostState` (held by `VektorViewState.kt:46`), is both the published frame and the source every hit
decision reads. Two seams could break that:
1. Hit decisions are spread over three files: `SlotHitShapes` and `hitZIndex` (`SlotInput.kt`),
   `measureSlots` (`SlotHost.kt`), and `TemplateTapBox` (`InputTargets.kt`). If a move put `SlotHostState`
   and those readers in different adapters, Konsist would reject the imports (`adapter-imports-adapter`,
   `vektor-konsist/.../EdgeChecks.kt:296`). A workaround, such as copying the frame or passing it
   through a new holder, would create a second owner.
2. Fit is computed three times: from `BoxWithConstraints` max constraints for splicing
   (`Vektor.kt:408–415`), from the measured canvas size for the queries (`publishFit`,
   `VektorViewState.kt:113–132`), and from the pointer node's size (`SvgPointer.kt:264`). They agree
   while constraints are bounded. See Open.

The slices keep publication and every hit reader in one commit (S2) and in one adapter package, which is
what the rollback clause asks for. Two other readers of the published frame stay in the public package by
design: `VektorViewState.pose`, and the template and debug draws in `Vektor.kt`, which read it through
`publishedFrame`.

## Boundary question

| Candidate | Real boundary? | Grounding |
|---|---|---|
| Move the compose internals under a role package at all | **Yes**, a final-gate item. 53 of the 194 entries are here, and 51 of them leave the list. No other step owns vektor-compose (P5.2 covers samples, hosts, conventions and conformance), so if P5.1 does not move them, the final gate cannot reach 0. | final-gate run; `p5-2-design.md` |
| `compose.internal.domain` for `PointerCapture`, `pointerToDocument`, `inverseOrNull`, `overlayPlacement`/`OverlayPlacement`, `viewZoom` | **Small but real.** They already use only core types (`SvgPointer.kt:99–160/:173–185`, `SlotBox.kt:130–156`, `VektorViewState.kt:88`). Konsist would then enforce that they never name `androidx.`/`org.jetbrains.compose.` (`EdgeChecks.kt:69–83`, `domain-imports-platform` :284). They are already testable without Compose UI (`PointerCaptureTest`, `PointerToDocumentTest` sit in plain `commonTest`), so testability gains nothing. It moves pure placement and hit decisions inward, and matches ownership-map O8. | |
| `slotPose` to domain | **No, not without changing its signature.** It takes `SlotEntry` (`SlotHost.kt:420`), which holds a `GraphicsLayer` and the geometry lambda (`SlotBox.kt:33`). A domain version would take frame CTM, box, rotation and scale, which means rewriting all three callers (`SlotHost.kt:384`, `SlotInput.kt:83`, `VektorViewState.kt:79`). The math is 10 lines (:420–433), and moving it adds no dependency cut: those callers stay Compose-bound. | |
| Memo match | **No.** It is a four-term identity/equality check inside a stateful holder (`SlotHost.kt:102–110`). Extracting it gives a one-line function and splits state from its guard. | |
| Slot hit decisions (`hitZIndex`, `SlotHitShapes`) | **No.** `hitZIndex` is one expression on `SlotFrame` (`SlotInput.kt:132–135`). `SlotHitShapes` builds Compose `Path`s (`SlotInput.kt:145–155`). | |
| `consumesPointerChange` to domain | **No.** It takes the public `SvgPointerKind` (`SvgPointer.kt:325`). In domain it would import the facade package. Konsist allows that (facades are not role packages, `EdgeChecks.kt:274`), but the result would be facade → inbound → domain → facade. | |
| A slot use case | **No.** It would be justified only if real pure logic moved. Only placement math and capture move, and neither is a slot stage. If D3 is B, the honest name for it is `PoseSlot` (ADR-0029 verb, after `slotPose`), stateless and bound by constructor (vektor-compose stays container-free, ADR-0035 §4). | |
| Move anything to core | **No.** None of it is document-model logic. Core already owns the splice (`SlotSplice.kt`, P4.4 D1 = A). | |

**Costs:**
- **API dumps.** None for the declarations that move: they are all `internal`, and none of them produces
  a generated class that the dump lists. `apiCheck` proves it. `NoSlots` does produce one, so it stays
  (see "Two declarations that stay").
- **Konsist rows.** `config/konsist/K-*.txt` are empty, and `edges.tsv` rows are per module (:26–28,
  :41), so none change. The one path-keyed rule is the K-07 exemption for
  the `Color` constants of `DebugOverlay.kt` (`vektor-konsist/.../ReadabilityChecks.kt:470`). That file
  splits in S3, because its public half stays. To keep the exemption at one path, the five constants
  move together, so `FlashHighlightColor`, the default of the public `FlashConfig.color`, goes from
  `private` to `internal`.
- **Detekt baseline.** One compose row, `CyclomaticComplexMethod:Vektor.kt:@Composable public fun Vektor`
  (`config/detekt/baseline.xml:45`). It is keyed on a file name that stays, so it does not change.
  `baseline-analysis.xml` has no compose rows.
- **K-07 rows.** None besides the exemption above.
- **Imports.** Main files gain imports from the new packages. Plain `commonTest` tests currently reach
  internals through same-package access and will gain imports: `composeContentFit` 14 uses,
  `PointerCapture` 9, `collectLinks` 8, `intrinsicSizeOf` 8, `consumesPointerChange` 7 and
  `pointerToDocument` 5. `flashDiff`, `computeOverlay` and `overlaySnapshot` are public and stay, so
  their tests do not change. The composition tests import `producePreparedSvg`
  (`PreparedSvgReplacementTest.kt:11`) and the instrumentation.
- **File splits.** `Slot.kt`, `InputTargets.kt`, `Link.kt`, `VektorViewState.kt`, `SvgPointer.kt`,
  `SlotBox.kt`, `ContentFit.kt`, `SvgPainter.kt`, `Vektor.kt` and `DebugOverlay.kt` mix public or bound
  code with code that moves.
- **Docs.** Ownership-map rows C1–C4 and the vektor-compose state table change with S2, C6 and O8 with
  S3. ADR-0035 needs no wording change: the public composables are the facade, which §4 allows.

## Tests and gaps

Already pinned: memo reuse across content and geometry changes (`SlotRecompositionTest` :34), template
draws not repeated while dragging (`drag_proxy`), pose availability (`load_proxy`), eight-element parity,
query round trips and zoom/pan (`SlotGeometryTest` :139/:171/:197), clipped hit fall-through
(`SlotInputTest` :177), onIssue liveness, and pointer capture and consumption.

Gaps for S0 (test-only, `vektor-compose/src/commonTest/.../composition/`):
1. **SlotHitShapes invalidation by template box.** Move a clipped slot's geometry, then tap where the
   old shape was and where the new one is. Today a stale cache entry (`SlotInput.kt:88–91`) would go
   unnoticed.
2. **SlotHitShapes invalidation by clip chain.** Replace the document so the ancestor `clipPath`
   changes, keep the slot, and tap the newly clipped-away area.
3. **Clipping turned off and slot removal.** Switch a clipped slot to `SlotClipping.None` (:78–87),
   and remove a slot and re-add it with the same key. The two evictions, `shapes.remove` (:85) and
   `retain` (:98), only free memory, so no test can pin them: a cached shape is returned only when its
   clip chain and template box still match, and a re-added slot has a new marker.
4. **Query edge cases.** `templateToScreen`, `slotTransform` and `slotBounds` are `null` before the
   first layout, `null` for an undeclared key and for a slot whose anchor is missing
   (`VektorViewState.kt:42–80`). After a geometry-only change, `slotBounds` follows the new geometry
   while `splices` stays the same.
5. **Tap routing after a re-splice.** After a document change that re-splices, a `TemplateTapBox` tap
   resolves against the new published tree (`InputTargets.kt:124–129`), with slots present and absent
   (`publishedFrame` returns `null` without slots, :195, but `TemplateTapBox` reads `published`
   directly).

Gaps 1, 2 and 5 cover the place where the rollback clause would bite.

## Slices

One commit each. Every slice keeps behaviour identical. S1–S3 are package moves, file splits and import
changes, with no logic edits.

| Slice | Scope | Files | Rows/docs | Final gate after | Rollback seam |
|---|---|---|---|---|---|
| S0 | Characterization (gaps 1–5) | new tests in `composition/` (or added to `SlotInputTest`/`SlotGeometryTest`) | none (slots are VeKTor API, no conformance markers) | 194 / 5 | revert one test-only commit |
| S1 | Pure domain (D2 B) | new `compose/internal/domain/`: `PointerCapture.kt`, `PointerMapping.kt` (`pointerToDocument`, `inverseOrNull` and its private threshold), `OverlayPlacement.kt`, `ViewZoom.kt`; edit `SvgPointer.kt`, `SlotBox.kt`, `VektorViewState.kt`; test imports | none | 188 / 5 | revert; callers return to same-package access |
| S2 | **Delicate** (rollback clause): slot publication and hit routing together | to `compose/internal/inbound/`: all of `SlotHost.kt`, `SlotInput.kt`, `SlotBox.kt` (rest); the internals of `InputTargets.kt` and `Link.kt`; `publishFit`/`withView`/`toComposeMatrix` from `VektorViewState.kt` (to `ViewTransform.kt`). `DefaultVektorSlotScope` and `NoSlots` stay in `Slot.kt` | ownership-map C1–C4 and state table; `ARCHITECTURE.md` | 158 / 5 | revert as one commit: publication (`SlotHostState`) and every hit reader return together |
| S3 | The rest | to `inbound`: `producePreparedSvg`, the remaining `SvgPointer.kt` internals, `DefaultAssetResolver`, `VektorInstrumentation.kt`, `composeContentFit`, `intrinsicSizeOf`, the internals of `DebugOverlay.kt` | K-07 path at `ReadabilityChecks.kt:470`; ownership-map C6, O8; `ARCHITECTURE.md` | 143 / 5 | revert; independent of S2 |

S2 is "delicate" because it is the only slice that could split frame ownership. Its moves are still
mechanical. The review checks that `SlotHostState`, `measureSlots`, `SlotHitShapes`, `hitZIndex` and
`TemplateTapBox` all land in the same package (`...compose.internal.inbound`, no adapter segment, so
there is one adapter and no peer imports). With D1 = B, S3 covers only `PreparedSvgState.kt`,
`SvgPointer.kt`, `Vektor.kt` and `VektorInstrumentation.kt` (6 declarations, 150 / 5), and the other 9
remain in the final gate's list.

### Final-gate progression
194 / 5 (today and after S0) → 188 / 5 (S1) → 158 / 5 (S2) → 143 / 5 (S3). The vektor-compose share goes
53 → 47 → 17 → 2. The two entries left are `DefaultVektorSlotScope` and `NoSlots`, which wait for their
own decision. The other 141 declarations and the 5 packages belong to core and render, outside P5.1.
These totals start from the head this note was written on. Moves in core and render lower the total
independently of the vektor-compose share, so S2 and S3 ended at other totals (see "Outcome").

### Per-slice evidence
- **S0:** gate 1, then `./gradlew -q --no-watch-fs
  -Pcomposition :vektor-compose:jvmTest :vektor-samples:jvmTest --tests '*SlotsReferenceSpreadTest'`, then
  `spotlessCheck` alone. The new tests must pass on today's code (characterization, not intent).
- **S1–S3:** the same, plus `verification/replay.sh compare $PWD` and
  `verification/negative-controls.sh $PWD`, because main sources change. Gate 1 already includes
  `apiCheck` (no API change), `:vektor-konsist:test` (role imports, K-07 path) and `detekt` (all
  modules, compose included). Read the final-gate count from
  `vektor-konsist/build/test-results/finalGateTest/*.xml` and compare it with the table.
- **S2 also:** the full compose jvmTest (172 tests) must keep `SlotRecompositionTest` :65–67 and
  `drag_proxy` counters equal, and S0's gap 1, 2 and 5 tests must pass.
- **Perf:** no hot path changes algorithm. Package moves and new imports change neither call graphs nor
  allocation, and no perf workload reaches vektor-compose, so `perf.sh` could not observe these slices
  anyway. The work counters above stand in (D4).

## Performance

No measurement was run: existing workloads cannot see this code, and the slices change no logic. The
risks the group cost matrix names (layout with memo reuse, paint and input) are pinned by
counters, not times: splices, projections and template draws (`SlotRecompositionTest`), at most one
template draw per content change (`SlotLifecycleTest` :138), and 120 drag frames with zero template
draws (`drag_proxy`).

## Decisions

| # | Question | Options | Recommendation |
|---|---|---|---|
| D1 | Scope of the move | **A:** all 53 vektor-compose final-gate entries, including `DebugOverlay.kt`, `SvgPainter.kt`, `ContentFit.kt`, `Link.kt`, `InputTargets.kt` and `Slot.kt`, which the scope does not name. **B:** only the files the scope names plus what S2 must carry with them; 9 entries stay listed with no owning step. | **A.** No later step owns vektor-compose. The peer-adapter rule already pulls `InputTargets.kt`, `Link.kt`, `SlotBox.kt` and `Slot.kt` into S2, and the four extra files are one mechanical slice. |
| D2 | Shape inside vektor-compose | **A:** one flat `compose.internal.inbound`, no domain. **B:** A plus a `compose.internal.domain` holding the five pure pieces of S1 unchanged (`consumesPointerChange` and `DefaultAssetResolver` stay inbound because of the facade type / resolver role). **C:** several adapters (`inbound.slots`, `inbound.pointer`, …). Konsist rejects the cross imports (`SlotHostState` from `InputTargets`; `inverseOrNull` from `SlotInput` and `SvgPointer`; `overlayPlacement` from `SlotHost` and `InputTargets`), so this only works with an extra adapter segment over all of them, which is A by another name. | **B.** Same slice count as A, matches ownership-map O8, and Konsist then keeps those five Compose-free. |
| D3 | `slotPose` | **A:** stays inbound unchanged. **B:** rewrite it to take frame CTM, box, rotation and scale, move it to domain as `PoseSlot`, and change its three callers. | **A.** It cuts no dependency (all callers are Compose-bound), the math is 10 lines, and B turns a mechanical slice into a logic change with its own perf and replay burden. |
| D4 | Perf evidence for S2 | **A:** counters only (above). **B:** also run `perf.sh` once after S2, knowing it cannot see vektor-compose. **C:** add a non-gating compose layout microbenchmark to `edit-bench.sh` (memo hit, geometry-only move). | **A.** B measures code that did not move. C costs a Compose UI harness in the perf consumer for a slice with no logic change. Revisit C only if D3 becomes B. |
| D5 | Land S0 | **A:** land the test-only S0 first. **B:** skip it and record the gaps only. | **A.** The scope names SlotHitShapes invalidation and query behaviour, and neither is pinned today. |

**Rulings:** D1 = A (all 53), D2 = B (inbound plus a small domain),
D3 = A (`slotPose` unchanged), D4 = C (a non-gating Compose layout
microbenchmark in `edit-bench.sh`, baseline taken before S2 moves code),
D5 = A (S0 first). S0 and the benchmark run in parallel; S1 to S3 follow once
the overlap-report fix from P4.4 D3 has reached this branch.

Exception to D1: `DefaultVektorSlotScope` and `NoSlots` have not moved, because neither can move as a pure
package move (see "Two declarations that stay").

## Open

| Item | Status |
|---|---|
| The P4.4 missing-anchor message: an overlapping `Replace` child was reported as "not in the painted tree". | Fixed on `main` (P4.4 D3 = C) and merged into this branch before S2: the reporter names the slot that replaces the anchor (`SlotIssueReporter.warnConsumed`). S2 moved it unchanged |
| The three fits disagree under unbounded constraints. `BoxWithConstraints` reads `constraints.maxWidth/maxHeight` (`Vektor.kt:408–415`), while `publishFit` reads the canvas's measured size (`VektorViewState.kt:120–128`). With unbounded constraints (for example `Vektor` inside a scroll with no size), the splice fit and the query fit would differ, so `slotBounds` would not match the placed slots. No move changes this. | Suspected (from reading the code) |
| Query and layout can see different geometry. `VektorViewState.pose` evaluates the geometry lambda when the query runs (`VektorViewState.kt:79`, via `slotPose` :427), while the layout evaluated it at measure time. A lambda that reads state changed between layout and draw gives the query a pose one frame ahead of the placed slot. This contradicts the KDoc's "frame for frame" (:29–30) only in that case. | Doubt |
| `SvgPointer` hit-tests the unspliced tree (`Vektor.kt:273`, `SvgPointer.kt:294`). Under a `SlotPlacement.Element` slot it reports the replaced template node. This may be intended (the template is the hit model), but it is not documented next to the slot input rules. | Doubt |
| A cancelled load can still assign `produceState` (ownership-map C-09; `PreparedSvgState.kt:68–74`). Covered by `PreparedSvgCancellationTest` and commit `7ed9e393` (in this branch). S3 moves the file unchanged. | Known, out of scope |
| Compose tests off the JVM: iOS simulator arm64 passes from S2 on. JS browser tests have environment failures, and Android compose runs are deferred to the target-evidence pass. | Known |

## Outcome

All four slices landed, and 51 of the 53 declarations moved. S1 to S3 are package moves, file splits and
import changes. `apiCheck` was clean at every slice without a new dump, so the public API is unchanged.

| Slice | Final gate | vektor-compose share | Notes |
|---|---|---|---|
| S0 | 194 / 5 | 53 | 10 characterization tests in `SlotCharacterizationTest`, for gaps 1 to 5. Two cache evictions only free memory, so no test pins them |
| S1 | 188 / 5 | 47 | 6 declarations → `compose.internal.domain` |
| S2 | 83 / 1 | 17 | 30 declarations → `compose.internal.inbound`, publication and hit routing in one commit |
| S3 | 68 / 1 | 2 | 15 declarations → `compose.internal.inbound`; `ContentFit.kt`, `SvgPointer.kt`, `DebugOverlay.kt`, `SvgPainter.kt` and `Vektor.kt` split |

**Progression.** The vektor-compose share went as planned: 53 → 47 → 17 → 2. The totals of S2 and S3 are
lower than planned (158 and 143) because the core moves of the next step were merged into this branch
between S1 and S2: 75 core declarations and 4 packages left the list. The other 66 entries, and the one
package left, belong to vektor-render.

**The two declarations that stay.** `DefaultVektorSlotScope` implements a sealed public interface, which
Kotlin accepts only in the interface's own package. Moving `NoSlots` renames `ComposableSingletons$SlotKt`,
which the JVM API dump lists. Neither can move as a pure package move, so both wait for their own decision.
None of the other 51 has either property.

**One visibility change.** `FlashHighlightColor` went from `private` to `internal` in S3 (see "Costs"). It
moved with the other overlay colours, and the default of the public `FlashConfig.color` still reads it.

**Evidence.**
- Gate 1 passes at every slice, final gate excepted. At S3 `finalGateTest` lists `DefaultVektorSlotScope`,
  `NoSlots` and the 66 vektor-render entries, and nothing else.
- `-Pcomposition` JVM tests after S3: vektor-compose 185, vektor-samples 108, no failures or skips, the same
  counts as after S2. The vektor-compose tests also pass on the iOS simulator (arm64, 185).
- vektor-compose and vektor-samples compile for JVM, Android, iOS simulator arm64, JS and Wasm, and the
  desktop, Android and web apps compile for their own targets.
- `spotlessCheck` passes, replay reports `verdict: PASS`, and both negative controls fail as they should.
  Replay does not run vektor-compose, so S2 and S3 rest on the Compose tests and the bytecode comparison.
- Bytecode of vektor-compose after S3 against S2, method by method, the same on JVM and Android: of 932
  members, 923 are identical once the moved classes are renamed. Six more differ only in Compose group keys
  (6) and source or trace strings (19), which follow the package and file by design. The last three are the
  `FlashConfig` constructor, which reads `FlashHighlightColor` through a renamed getter, and the two `Vektor`
  overloads, which read `DefaultAssetResolver` through its getter and carry 15 more such strings. All 34
  `$stable` fields are equal, and there is still one `LocalVektorInstrumentation`.
- Timing, measured later on an otherwise idle machine: five alternating runs of `verification/edit-bench.sh`
  after S1 and after S3. Medians after S3 against S1: `compose-memo-hit` x1.000, `compose-geometry-move`
  x0.932, `compose-resplice` x1.015. The eight projection rows lie between x0.957 and x1.017. For every row
  the ranges of the five runs overlap, so the moves show no effect on layout time.
- `verification/perf.sh`, main at `4b9327d7` against `e90abb61`, the merge of P5.1 and S5a: PASS for all 18
  workloads, 12 process pairs. Time ratios lie between 0.987 and 1.026, allocation ratios between 0.954 and 1.003.
