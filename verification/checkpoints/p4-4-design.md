# Checkpoint P4.4 — slot splice and scene ownership: design

Recorded 2026-12-23 on top of `5a3148bc` (after P4.3), against the baseline
`7ed9e393`. No code changes. This note characterizes the splice paths first,
as the plan row asks, then answers the boundary question. The answer is **no
move**. P4.4 closes with the characterization, an optional test-only slice
and a recorded decision.

Scope: `vektor-core/.../core/projection/SlotSplice.kt` (563 lines),
`SlotSpliceTest.kt` (339 lines, 14 tests) and the private geometry they
share with `core/path/PathBounds.kt:120` (`pathTightBounds`).

**The splice code has not changed since the baseline.** `git diff 7ed9e393 HEAD` is empty for
`SlotSplice.kt`, `SlotSpliceTest.kt`, `core/path/` and `core/geometry/`. In
`core/projection/*.kt` only the imports of `HitTest.kt` changed (P4.2). So the
refactor has not touched the splice yet, and every splice measurement so far
compares identical splice code.

## Characterization

### What B and S are

The plan's command key (`plan-rev3.md` §5, "Command key") defines them:

- **B**, document and ingestion: `:vektor-core:jvmTest :vektor-build:jvmTest
  :vektor-parser:jvmTest`.
- **S**, targeted upstream guards: `*SlotSpliceTest` (core), `*SlotGeometryTest`,
  `*SlotInputTest` and `*SlotRecompositionTest` (compose, `-Pcomposition`), and
  `*SlotsReferenceSpreadTest` (samples). S is a focused selection within B and D.

**Measured on `5a3148bc`** (logs `artifacts/t24-B.log`, `t24-S.log`; some tasks
came from the Gradle build cache, which reuses a result only when the inputs
are the same). B: core 1108, build 115, parser 897 tests, 0 skipped, 0
failed. S: `SlotSpliceTest` 14, `SlotGeometryTest` 6, `SlotInputTest` 5,
`SlotRecompositionTest` 2 and `SlotsReferenceSpreadTest` 4 (all four spread
tests), plus `SlotClipTest` 9 and `SlotPaintOrderTest` 9, which the run added. All pass.

### Group and splice costs

Measured: existing `perf.sh` runs, not rerun. The splice code is identical,
and the existing numbers already answer the question. The workloads are the
`splice/*` matrix (`verification/consumers/perf/.../SlotMatrix.kt:101–108`):
`spliceSlots(slots, fit)` on a prepared canvas tree, 100 operations per
sample. Every row uses `Replace` and `unclipped = false`
(`SlotMatrix.kt:219`). Trees are built by `appendTemplate` :258 and
`appendGroup`:

- **wide-w8-d2**: 8 + 64 groups and 512 paths.
- **deep-w2-d7**: 254 groups and 256 paths.

Each path has 8 random line or cubic commands, and each group has a random
translate, rotate and scale.

Medians, ns/op, candidate side of the latest run
(`candidate/verification/runs/perf/64c71e9518ef-vs-c5ee0712148a/verdict.json`).
The paths column counts the descendant paths whose geometry box is computed:

| Row | Replaced | wide ns/op | Δ vs none | paths | deep ns/op | Δ vs none | paths |
|---|---|---|---|---|---|---|---|
| none | nothing | 11,203 | — | 0 | 20,428 | — | 0 |
| one-path | one leaf | 13,037 | +1,834 | 1 | 21,181 | +753 | 1 |
| one-group | a level-1 group | 18,029 | +6,826 | 64 | 27,332 | +6,904 | 128 |
| disjoint-groups | 4 groups (`disjointGroupIds` :230) | 33,848 | +22,645 | 256 | 27,776 | +7,348 | 128 |

Reasoned from these numbers:

- **Traversal.** Splicing with no slots costs about 19 ns (wide) to 40 ns
  (deep) per node. `rewriteList` copies every `Container`
  (`SlotSplice.kt:204`, :221–224), and `PaintWalk` visits every node (:488).
- **Group box.** The cost grows linearly with the number of descendant paths:
  about 90–107 ns per path (wide) and 54–57 ns per path (deep).
  `geometryBox` (:539) runs `pathTightBounds` on every descendant path and
  `Affine.apply` at every level (:543). The deep figure is net of the replaced
  subtree, which leaves the traversal: half the tree for one-group.
- **Allocation** ratios are 1.0000 for all eight rows in this run and in the
  P4.2 (`t22-final-perf.log:23–30`) and P4.3 (`t23-s3-perf.txt:22–29`) runs.
  Time is PASS in all of them, with ratios between x0.97 and x1.01.

**Does this cover what the row asks?** For group costs, yes. The matrix
measures the group box over 64–256 descendants, nested up to five levels, on
two shapes, and its checksum includes every element box and frame
(`spliceChecksum`, `SlotMatrix.kt:138–166`). Replay `slotsReplacementBox`
(`consumers/replay/.../SlotCases.kt:77–96`) pins the boxes of real SVG leaf,
spread and group targets. The "5217aff3 envelope calculation" (path
envelope = geometry box :277–286; group copy keeps `node.bounds`, and only the
marker gets `geometryBox` :268–271) has not changed and does not regress. Its
restore clause has nothing to trigger.

**Not covered:** the clip-lift pass (`ClipLifter` :328; no row sets
`unclipped = true`), runtime anchors (`Below`, `Above`, `TopOf`, `Top`) and
image or text leaves. None of these matters unless the code moves. If D1 B is
chosen, add two **non-gating** cases to the edit microbenchmark:
`splice-unclipped-group` (one group replaced with `unclipped = true` under a
clipped ancestor) and `splice-runtime-anchors` (one slot per runtime anchor
kind on wide-w8-d2). Do not add a gated workload; the 16-workload policy stays
frozen.

## Inventory

`SlotSplice.kt` is a public file in the public package `core.projection`.
Everything in it is `public` or `private`; nothing is `internal`.

### Public replacement entry and contracts (stay put)

| Declaration | Line | Callers |
|---|---|---|
| `SpliceAnchor` (sealed: `Replace` :16, `Below` :21, `Above` :26, `TopOf` :31, `Top` :36) | :14 | `compose/SlotHost.kt:349–363`; consumers `Probe.kt:38–42`, `SlotMatrix.kt:219`, `SlotCases.kt:116` |
| `SlotSplice` | :44 | the same, plus `PreparedSvgTest.kt:109` |
| `FramedClip` | :54 | `compose/SlotInput.kt:139, :146` |
| `SplicedTree` | :65 | `SlotHost.kt:60, :422`; `SlotInput.kt:74` |
| `spliceSlots` | :101 | `SlotHost.kt:113`, the only production caller, behind the memo at :103–110; tests and the three consumers |

These are in `vektor-core/api/*.api`. R2 keeps `spliceSlots` as the
replacement entry point (`plan-rev3.md:12`, :91, :212).

### Private implementation (the move candidates)

| Declaration | Line | Role | Called from |
|---|---|---|---|
| `invertedOrIdentity` | :132 | frame base without the fit | `spliceSlots` :120 |
| `MarkerInsertion` | :141–315 | pass 1, with marker order (`init` sort :157; below/above :200–202; topOf :223; top :189), wrapper handling (`envelope` :262–266), the leaf box (:277, :293, :304) and markers (:236–254) | :106 |
| `LiftAnalysis` | :318 | pass 2 analysis record | `ClipLifter` |
| `ClipLifter` | :328–450 | pass 2: clip lifting and unliftable reporting | :112 |
| `inChildSpaceOf` | :456 | clip re-expression | :392, :469 |
| `PaintWalk` | :474–536 | pass 3: frames, paint index, clip chains | :119 |
| `geometryBox` | :539–563 | group box: union of the children's boxes, each mapped by its own ctm | `envelope` :270, itself :543 |

**Related, outside the file.** `pathTightBounds` is `internal` in the public
package `core.path` (`PathBounds.kt:120`). Its other production caller is
`projection/internal/domain/ShapeProjection.kt:182`. `SlotMarker` and
`SlotUnderlyingKind` live in `SlotRenderables.kt` (public). The rest is `Rect`
(`union` :41, `isEmpty` :33) and `Affine.apply`, both public.

**Role package if moved:** `core.projection.internal.domain`, which already
exists (27 files since P4.2). The ownership map's `core.scene.internal.domain`
(`ownership-map.md:409`) was not created; P4.2 put the scene domain under
`projection`.

### Final gate

On `5a3148bc`, `:vektor-konsist:finalGateTest` fails, as it is meant to, with
**194 declarations and 5 packages**
(`artifacts/t24-finalgate-decls.txt`). Of those, P4.4's area holds:

- **0 declarations from `SlotSplice.kt`**: it has no `internal` declaration.
- **One shared kernel it calls**: `core/path/PathBounds.kt:120
  pathTightBounds`, with `pathBounds` :32 and `CUBIC_CONTROL_COEFFICIENT` :14
  beside it. P4.2 left path kernels with no phase
  (`p4-2-design.md`, out-of-scope table).
- **None of the 5 remaining packages.** `SlotSplice.kt` imports
  `core.geometry.Affine`, `core.geometry.Rect`, `core.model.NodeId`,
  `core.path.pathTightBounds` and kotlinx immutable collections (:3–9). It
  touches neither `core.geometry.internal`, `core.internal`,
  `core.paint.internal`, `core.path.internal` nor `render.internal`.

## Boundary question

Would a move give a real boundary? Each test, answered:

| Test | Answer | Grounding |
|---|---|---|
| Fewer dependencies | No. The passes need the same imports in any package, and a domain file would add imports of the public `Renderable` family, `SlotSplice` and `SplicedTree` from `core.projection`. | `SlotSplice.kt:3–9`; domain already imports `pathTightBounds` (`ShapeProjection.kt:17`) |
| A testable unit | No new one. `spliceSlots` is already a pure function on plain values, tested with synthetic Renderables (`SlotSpliceTest.kt:280–327`). `geometryBox` is reached through `elementBoxes`, which is how both upstream tests pin it (:56–79). An `internal` `geometryBox` would only widen visibility. | `SlotSpliceTest.kt:59, :74` |
| A final-gate package closed or a count lowered | No. 0 declarations and 0 packages from this file. Moved code would sit in a role package, which the gate does not count, so the result is 194 / 5 either way. | Final gate above |
| An owner per ADR-0035 | Neutral. ADR-0035 rules packages under `<area>.internal` (§1), and this code is in none. ADR-0001 §3 ("implementation-only code lives in a per-area `internal` package") reads in favour of moving. ADR-0001 §4 gives about 700 lines as the split signal, and the file has 563. P4.2 moved hit testing because its helpers were already `internal` in a counted package; `HitTest.kt` stayed public and delegates. | `0035…md` §1; `0001…md` §3–4; `p4-2-design.md:69, :102` |
| A distinct concept | Partly. The default box rule (geometry without stroke) is a concept of its own, which plan §2.4 calls "default box selection". But it is spread over `envelope` (:277, :293, :304) and `geometryBox` (:549, :553, :557), the same rule written twice in one file. Moving `geometryBox` alone would split that rule across two packages. | `plan-rev3.md:113` |

**Costs of a move.** No Konsist config, K-07 or detekt baseline row names
`SlotSplice.kt` or its declarations (searched `config/` and
`vektor-konsist/src`; no hit). The costs would be:

- `private` → `internal` on 7 top-level declarations, plus explicit `internal`
  on their members for K-01.
- New imports in both files.
- Line citations in `ownership-map.md:252–256, :316–318` and `CONTEXT.md:239`.
- A splice microbenchmark before and after, plus S and replay.

No `.api` change, since `internal` is not dumped.

**Conclusion: no move.** No test yields a real boundary. The only argument
for moving is consistency with ADR-0001 §3, which the plan row ("only if a
real boundary improves") does not count. The three passes are one algorithm
over one public result type, and today the file holds the whole contract of
`spliceSlots` in one place.

## Tests and gaps

| What is pinned | Where |
|---|---|
| Path box without stroke (upstream, unchanged) | `SlotSpliceTest.kt:56` `replace_uses_geometry_box_without_stroke` |
| Group box = the children's geometry box (upstream, unchanged; does not assert that the envelope shrinks) | `SlotSpliceTest.kt:69` `replace_group_uses_children_geometry_box_without_stroke` |
| Leaf envelope keeps ctm, clip, opacity and blend | :33 |
| Group keeps its effect and opacity; its children are replaced | :83 |
| Wrapper handling: **filter** wrapper only | :97 |
| Marker order: below/above/topOf; ties by order, then declaration (`Above` only) | :111, :157 |
| Runtime frames; no element box | :133 |
| Clip lift, clip chain order, unliftable under a filter | :173, :195, :210 |
| Missing anchor, fit on root markers, paint index | :226, :237, :254 |
| Real-SVG boxes, frames, paint order, envelopes | replay `SlotCases.kt:77–130` (leaf, spread, 3 groups, a missing target) |
| Pixel parity of the spread boxes (8 entries) | `SlotsReferenceSpreadTest` |
| Ancestor clip and mask; filter blocking the lift; mask over the slot | `SlotClipTest.kt:25–45, :199`; `SlotPaintOrderTest.kt:81–102` |
| Group cost, checksum over boxes and frames | `splice/*` (above) |

Gaps, all reachable through `spliceSlots` with synthetic Renderables:

1. **Mask wrapper.** No test has an element with its own mask, at core or
   compose level. Only ancestor masks are tested. `EffectWrapping.kt:182–190`
   builds the same-id wrapper that `envelope` :263–265 unwraps.
2. **Nested wrappers** (mask plus filter on one element), and a **group**
   behind a wrapper, where the recursion reaches the `Container` branch.
3. **Several `Replace` slots on one element:** marker order inside the
   envelope (:249–253) is untested.
4. **Group box edge cases:**
   - no geometry falls back to `node.bounds` (:270);
   - zero-area children are dropped (:544);
   - a rotated child gives the box of the rotated corners;
   - a nested group's ctm is applied once (:543);
   - image `dst` and text `localBounds` children.
5. **Overlapping requests:** a parent group and its child both `Replace`d,
   and `Below`/`Above` on a descendant of a replaced group. Plan §2.4 asks
   for this case ("Exercise overlapping parent and child requests").
6. **`TopOf` on a wrapped leaf id:** the marker lands inside the wrapper
   (:213, :223).

## Slices

No move, so no move slices. P4.4 closes with:

| # | Slice | Kind | Files | Rows | Final gate after | Rollback seam |
|---|---|---|---|---|---|---|
| S0 | Characterization (D2) | test design; delicate only in that it must pin today's behaviour, not intended behaviour | `SlotSpliceTest.kt`: new tests for gaps 1–6. The two upstream tests and the other 12 stay byte-identical. | none; conformance markers only if a test verifies an SVG statement (none expected; slots are VeKTor API) | 194 / 5 | Revert one test-only commit |
| — | Record | docs | this note's Outcome, and the ownership map rows S1–S5 (`ownership-map.md:252–256`) marked "stays in `core.projection`, private (P4.4)" | none | 194 / 5 | Revert the docs commit |

**Per-slice evidence for S0:**

- S passes, with all 14 existing `SlotSpliceTest` tests plus the new ones.
- `spotlessCheck`.
- `:vektor-konsist:test` (test sources are exempt from K-01; K-18 applies to
  comments).

No perf run: main sources do not change.

**If D1 B or C is chosen instead,** it is one mechanical slice after S0. The
passes, or only `geometryBox`, go to
`core.projection.internal.domain/SlotSpliceResolution.kt` (ADR-0001 §4
naming), bodies unchanged, and `spliceSlots` stays in `SlotSplice.kt` and
delegates. Evidence: S, replay, the two non-gating cases above and `perf.sh`
(the `splice/*` rows) against `5a3148bc`. Rollback: revert one commit. The
final gate stays at 194 / 5.

## Decisions

| # | Question | Options | Recommendation |
|---|---|---|---|
| D1 | Move the private splice code? | **A:** no move; record the decision. **B:** move all three passes and `geometryBox` to `core.projection.internal.domain`, with `spliceSlots` delegating. This gives consistency with ADR-0001 §3 and the P4.2 hit-test shape. **C:** move only `geometryBox` (plan §2.4, "move only the private calculation"). This splits the box rule, which is also written in `envelope`, across two packages. | **A.** No test in the boundary table improves. The gate count and package count are the same, and B or C costs visibility churn for nothing a reviewer can check. |
| D2 | Land S0 even with no move? | **A:** land the test-only S0 (gaps 1–6). **B:** skip it; this note records the gaps. | **A.** The plan row says to characterize first. The gaps cover public behaviour described in plan §2.4 that no test runs today, and gap 5 is one the plan names. It adds no main-source change. |

**Rulings:** D1 = A, no move; P4.4 closes with the measurements and this
recorded decision. D2 = A, S0 lands as a test-only slice. If the gap 5 test
confirms the misleading missing-anchor report, it is not fixed in the refactor;
it comes back with options.

**D3, the confirmed overlap report:** C. Fixed on `main` first, in a
separate change, before the refactor moves more code: `SplicedTree` reports
anchors consumed by an ancestor's `Replace` apart from `missingAnchors`, and
`SlotProblemKind` gains a matching value whose warning names the replacing
slot. The fix then merges into the refactor branch, and the S0 test
`replace_parent_and_child_reports_child_missing` follows the new report.

## Open

| Item | Status |
|---|---|
| Overlapping `Replace` on a parent and a child: the parent's envelope consumes the subtree (:199, :210–213), so the child never resolves. It lands in `missingAnchors` (:127), and `SlotHost.kt:235–242` warns that it "is not in the painted tree", which is misleading: the element is painted but consumed. S0 should pin the current result; changing the message is a main-branch change, not refactor scope. | Confirmed by S0, fixed on `main` (D3) |
| Zero-area children are dropped from a group box (:544; `Rect.isEmpty` :33 is `width <= 0 \|\| height <= 0`). A group of only straight horizontal or vertical lines therefore falls back to its stroke-inclusive `node.bounds` (:270). A single such line replaced alone keeps its zero-area box (:277). Plan §2.4 describes the drop as intended. | Suspected inconsistency; behaviour preserved |
| The duplicated box rule (`envelope` :277/:293/:304 and `geometryBox` :549/:553/:557) could drift. Today the two upstream tests pin path and group. Image and text consistency between the two is unpinned (S0 gap 4). | Doubt |
| `none` costs a full copy of every `Container` and a full paint walk on each call (:204, :221–224, :488). The `SlotHost` memo (:103–110) avoids repeats. This is outside P4.4: changing it would change allocation, and R9 makes any regression block. | Observation |
| Non-JVM S and replay runs | Final-gate items, as at P4.2 and P4.3 |

## Outcome

No code moved (D1 = A). `SlotSplice.kt` differs from `main` only in one import.

- **S0** landed as a test-only slice: 15 tests for gaps 1 to 6.
- **D3:** gap 5 confirmed the misleading report. The fix landed on `main` as
  `e95f3d43` and came back with a merge. `SplicedTree.consumedAnchors` maps
  each such slot to the outermost replaced element, and the warning names the
  replacing slots. The two tests that pinned the old report now expect the new
  one: `replace_parent_and_child_reports_child_consumed` and
  `below_above_on_descendant_of_replaced_group_are_consumed`.

The merged branch passes gate 1 (final gate excepted: 119 declarations, 1
package), `check -Pcomposition` without the four browser suites of
vektor-compose and vektor-samples, `spotlessCheck`, replay and the negative
controls.
