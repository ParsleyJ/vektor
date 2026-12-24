# Checkpoint P4.1 — document edits: design

Recorded 2026-12-14 on top of `13264777`, against the baseline `7ed9e393`. No
code changes yet. This note lists what the move covers, the tests that pin
its behaviour, the slices and the open choices.

Scope: `SvgDocument` and its edit kernels (`vektor-core`), the public edit and
reorder extensions declared in `SvgEdits.kt` and `SvgReorder.kt`, the `Build`
factories and the twin and detached forms `:vektor-build-ksp` generates from
them (`vektor-build`).

## Inventory

On `13264777`, `:vektor-konsist:finalGateTest` fails two checks. One lists 248
top-level `internal` declarations in packages that have no `internal` segment.
The other separately lists 8 non-role packages that have one. The second count
is not the set of packages holding the 248 declarations. These 18
declarations are in scope (12 document, 4 index, 2 markers):

| Group | File | Declarations |
|---|---|---|
| Edit kernels (friend-path accessors used by `vektor-build`) | `core/model/SvgDocument.kt` | `setAttrInternal`, `getAttrInternal`, `nodeIdForSvgId`, `appendInternal`, `removeInternal`, `replaceInternal`, `moveInternal`, `parentContainerInternal`, `indexInParentInternal` |
| Pure document logic: container narrowing and rebuild | `core/model/SvgDocument.kt` | `asContainerOrNull`, `asContainerOrError`, `withChildren` |
| Pure document logic: SVG id index | `core/model/SvgIdIndex.kt` | `SvgIdEntry`, `svgIdIndexOf`, `svgIdEntriesOf`, `carriedSvgIdIndex` |
| Generator markers for the KSP twins | `build/DslTwin.kt` | `DslTwin`, `DetachedBlock` |
| KSP-generated code | `BuildDetached.kt`, `BuildDslTwins.kt` | None. The processor emits only `public fun`, and Konsist skips generated sources. |
| Koin wiring | — | None. Edits are synchronous pure functions and `vektor-build` has no container. `CoreKoin.kt` and `ParserKoin.kt` are outside this step. |

Nearby, not in scope: the node rewriters in `core/model/SvgNode.kt`
(`emptyChildren`, `withNodeId`, `withStyle`, `withTransform`, `withData`) and
`attribute` in `core/model/Attribute.kt`. They belong to the node model, not to
document edits. `withData` backs the `Attributes.Data` lens that
`DataAttributeEditTest` exercises, but it does not change when the kernels move.

Who uses the kernels and helpers:

| Declaration | Code references |
|---|---|
| `setAttrInternal` | `SvgEdits.kt` (build), `LoadAssets` (`core.internal.domain`) |
| `removeInternal` | `SvgEdits.kt` (build), `SvgPages.kt:114` (core, public `page`) |
| `moveInternal` | `SvgReorder.kt` (build) |
| `nodeIdForSvgId` | `SvgEdits.kt`: the string `set`/`get` overloads resolve the id, then call the shared attribute kernel |
| other kernels | `SvgEdits.kt` only |
| `asContainerOrNull` | `SvgDocument.kt` (including the member `findById`), `SvgIdIndex.kt`, `SvgNode.kt` |
| `asContainerOrError` | `SvgDocument.kt`, `SvgPages.kt` |
| `withChildren` | `SvgDocument.kt`, `LoadAssets`, `ExpandUses`. `SvgNode.kt` names it only in KDoc. |

Private helpers that move with the kernels: `rebuildRoot`, `pathFromRoot`
(also used by the member `findById`), `detachForMove`, `insertChildInternal`,
`asContainerOrThrow` (inline), `asSvgOrError`, `asPersistent`. `indexSubtree`
and `indexInto` stay with `SvgDocument.fromRoot`.

The `vektor-build` → `vektor-core` friend grant (`edges.tsv` rows 5–11) opens
more than the kernels. `Build.kt` calls 26 distinct `internal` node
constructors and `SvgDocument.fromRoot`, and `BuildDsl.kt:71` constructs
`SvgSvg` directly. The other three model `internal` constructors are
`SvgDocument`, `SvgPage` and `Attribute`. Constructor calls have no rows of
their own in the manifest, but Kotlin visibility still needs the grant for
them.

## Characterization

| Behaviour | Pinned by |
|---|---|
| Attribute set/get, structural sharing, wrong-type and missing-id errors | `SvgDocumentTest` (26), `ElementIndexTest` (12), `TypedByIdAccessorsTest` |
| Id index carried or rebuilt on every edit kind | `SvgIdIndexCarryTest` (11) |
| Move and reorder: index rules, rejections, same-instance no-ops, sibling sharing, `parentOf`/`indexInParent` after moves | `SvgReorderTest` (29) |
| `data-*` edits through both overloads | `DataAttributeEditTest` (8) |
| Pages built on `removeInternal` | `SvgPagesTest` (parser) |
| Snapshots and slot indices through the public API | replay `DocumentCases`, against the oracle sealed from the baseline. It reads the input document after set, append and remove (`snapshot.x`, `snapshot.children`, `snapshot-present`). After replace it probes only the result (`old-node-present` on `replaced`), and after a move it reads no input. |
| Generated ABI | `vektor-build/api/jvm/vektor-build.api` (`BuildDetachedKt`, the shared `BuildDslKt` facade) and `vektor-build.klib.api` through `apiCheck`. `BuildDslParityTest` checks the method sets and shapes of the twin and detached forms, not their bodies. |
| Banned operators in the edit sources | `BuildSourceGuardTest` (reads `SvgEdits.kt` by path) |

Close these gaps first, written and green on the unmoved code (slice S0):

1. **Index consistency after incremental shifts.** No test compares the
   `parentOf`, `childIndexOf` and `elementsById` that edits keep up to date
   with a freshly built index. `detachForMove` shifts the siblings after the
   old slot. `insertChildInternal` shifts the siblings from the new slot on, and
   the two ranges can overlap. Both also collect subtree ids. A core
   `commonTest` may read the internal maps. Its cases:
   - non-no-op moves in both directions within one parent;
   - moves across parents at different depths, each parent with trailing
     siblings;
   - subtrees with named descendants;
   - a document whose id index was warmed (`getElementById`) before the edit;
   - each kernel, plus `bringToFront`, `sendToBack`, `raise` and `lower`
     through the public API.

   After each edit:
   - assert the expected child order and parent/index values on their own,
     because a wrong edit with consistent maps passes the map check, and so
     does a defect shared with the rebuild;
   - then assert that all three maps equal those of
     `SvgDocument.fromRoot(edited.root)`.
2. **Reuse on an unchanged-id set.** Map equality cannot catch a needless
   rebuild. After a `set` that keeps the node's SVG id, assert that the result
   holds the same `parentOf`, `childIndexOf` and `svgIdLazy` instances as the
   input.
3. **Input snapshot after replace, move and reorder.** Before the edit, record
   the input's child ids, order and `parentOf`/`indexInParent` for every
   affected node, including the shifted siblings in both parents. Afterwards,
   read the input again and assert the values are unchanged.
4. **Generated output.** Before S4, copy both
   `vektor-build/build/generated/ksp/metadata/commonMain/kotlin/com/parsleyj/vektor/BuildDetached.kt`
   and `.../vektor/build/BuildDslTwins.kt` to diff later.

## Slices

Target package for core: `com.parsleyj.vektor.core.model.internal.domain`.
ADR-0001 §3 says internals mirror the public subpackage, and ADR-0035 allows
plain domain functions. Nothing becomes a use case. The kernels have no ports,
no I/O and no orchestration, and they run on the edit path, where a Koin lookup
or a per-call object would add cost.

The delegation already in place is kept exactly as it is on `13264777`:

- each `NodeId` extension in `SvgEdits.kt` calls its own kernel;
- the string `set`/`get` overloads call `nodeIdForSvgId`, then the shared
  attribute kernel;
- `move` calls `moveInternal`;
- `bringToFront`, `sendToBack`, `raise` and `lower` share the private
  `moveWithinParent`. It checks parent and index through the public
  `parentOf`/`indexInParent`, then returns `this` (the same instance) when the
  target equals the current index, or calls the public `move`.

`edges.tsv` rows are per provider symbol, not per extension. Restore this
delegation before any later step removes the grant.

| # | Slice | Kind | What moves where | Rollback seam |
|---|---|---|---|---|
| S0 | Characterization | delicate (behavioural test design) | Gaps 1–4 above. Main sources unchanged. | Test-only commit |
| S1 | Id index | mechanical | `SvgIdIndex.kt` → `core.model.internal.domain` (4 declarations). Import fixups in `SvgDocument.kt`. `SvgIdIndex.kt` imports `asContainerOrNull` from `core.model` until S2. | Revert one commit. No API or edge rows. |
| S2 | Container narrowing | mechanical | `asContainerOrNull`, `asContainerOrError`, `withChildren` → `core.model.internal.domain` (one file). Imports in `SvgDocument.kt`, `SvgIdIndex.kt`, `SvgNode.kt`, `SvgPages.kt`, `LoadAssets`, `ExpandUses`. KDoc links in `SvgNode.kt` that name `withChildren` need the import or a qualified link. The K-07 exemption is keyed on the caller files (`SvgDocument.kt`, `SvgPages.kt`), which do not move here. | Revert one commit |
| S3 | Edit kernels | delicate | The 9 kernels and their private helpers → `core.model.internal.domain` (for example `DocumentEdits.kt`), bodies unchanged. `pathFromRoot` becomes `internal` there, and `SvgDocument.kt` imports it for the member `findById`. Imports change in `SvgEdits.kt`, `SvgReorder.kt`, `SvgPages.kt` and `LoadAssets`. In `edges.tsv`, rename exactly rows 14–22: `appendInternal`, `getAttrInternal`, `indexInParentInternal`, `moveInternal`, `nodeIdForSvgId`, `parentContainerInternal`, `removeInternal`, `replaceInternal`, `setAttrInternal`. Rows 12 (`fromRoot`) and 13 (the `parentOf` name match) and the grants in rows 5–11 stay. In `ReadabilityChecks.kt:287–289`, the K-07 path moves from `SvgDocument.kt` to the new file, for both `asContainerOrError` and `asSvgOrError`. `SvgPages.kt` stays on the list. No extra path is added, because an extra path would leave an unused permission behind. | Revert the one commit. Code, manifest rows and the K-07 path change together, and the revert works with S1 and S2 in place. Public signatures, ABI dumps and grants are untouched. |
| S4 | Generator markers | delicate (generated code) | `DslTwin`, `DetachedBlock` → `com.parsleyj.vektor.build.internal.inbound`. Detail below. | Revert processor, markers, both imports and the manifest row together, then regenerate. |

### S4 detail

The edge scanner reads only plain string literals. It skips interpolated
strings, even in `const val` (`EdgeChecks.kt:249–263,607–612`).

- **Processor constants.** Today `TWIN` is the full literal
  `"com.parsleyj.vektor.build.DslTwin"` and `DETACHED` is interpolated
  (`"$PACKAGE.$DETACHED_ANNOTATION"`).
  - Keep `TWIN` a full literal with the new FQN.
  - Add an annotation-package constant and interpolate only `DETACHED` from
    it.
  - Do not build `TWIN` from the new constant. Interpolation would hide the
    edge, and the renamed `edges.tsv:25` row would be reported stale
    (`EdgeChecks.kt:163`).
  - If both become full literals, the manifest needs two string-edge rows.
- **Packages and matching.** `PACKAGE` stays the twins' output package and the
  source of the scope imports. `BUILD_PACKAGE` and the short-name argument
  matching stay as they are.
- **`Build.kt`.** Update both marker imports (lines 14 and 16).
- **`edges.tsv`.** Rename row 25 to the new `DslTwin` FQN.
- **Checks.** `BuildDslParityTest` stays unchanged. Regenerate and diff both
  files against the S0 copy: only the copied marker import lines may differ.
  `apiCheck` shows no diff.

### Final-gate progression

From the 248 on `13264777`: S1 → 244, S2 → 241, S3 → 232, S4 → 230. The
second check stays at 8 packages, because the new packages
(`core.model.internal.domain`, `build.internal.inbound`) are role packages.

### Per-slice evidence

| Group | Checks |
|---|---|
| Gate A, as at P3.2 | `apiCheck`, `:vektor-konsist:test`, `:vektor-conformance:test`; no `.api` diff and no new baseline rows or exemptions |
| JVM tests | `:vektor-core:jvmTest`; `:vektor-build:jvmTest` (`SvgReorderTest`, `DataAttributeEditTest`, `BuildDslParityTest`, the S0 tests); `:vektor-parser:jvmTest` (`SvgPagesTest`) |
| Platform compiles, core and build | JVM, Android, iOS simulator arm64, JS, Wasm |
| Formatting | `spotlessCheck` |
| Replay | `replay.sh compare` (`DocumentCases`, `SlotCases`) |
| Gate and performance | the final-gate count; `perf.sh` on `build/dsl-100` and `parse/synthetic-100`, which build documents through `fromRoot` |

`splice/*` (`SlotMatrix.kt`) times `spliceSlots` on a prepared canvas tree, not
document edits, so it gives no evidence for edits. Edit evidence comes from the
diagnostic in D2.

### Performance-sensitive paths

- `setAttrInternal` runs on every attribute edit and in the `LoadAssets` loops
  over patterns and filters. It is O(depth). It must keep reusing
  `parentOf`/`childIndexOf`, and the id index when the id does not change
  (gap 2).
- `moveInternal` updates the maps incrementally: `detachForMove` shifts one
  sibling suffix, `insertChildInternal` shifts another, and both collect
  subtree ids. A move must not turn into a full `fromRoot` re-index.
- After S3, `findById` (member) calls `pathFromRoot` on another file facade.
  This is expected to be neutral, but the D2 diagnostic is what confirms it.
- Keep `asContainerOrThrow` `inline`. Do not wrap kernels in objects or use
  cases.

## Decisions for the maintainer

| # | Question | Options | Recommendation |
|---|---|---|---|
| D1 | Retire the `vektor-build` → `vektor-core` friend grant? | A: keep it. P4.1 only renames rows 14–22. B: publish the kernels, the 26 node constructors and `fromRoot` behind an opt-in `@InternalVektorApi`, which changes the core ABI dump. C: move the build layer into `vektor-core`. Moving only `Build`, `SvgEdits` and `SvgReorder` is incomplete: `BuildDsl.kt:71` constructs `SvgSvg`, and `Build` uses the `internal` scope members in `BuildDsl.kt:39–40,92–99`. That would leave a friend dependency and split the DSL across modules. A complete C also moves the scopes, the markers and the generation, and changes both ABI dumps and the artifact consumers depend on. | A. The 26 constructors and `fromRoot` need the grant whatever happens to the kernels. B and a complete C both conflict with the frozen ABI. |
| D2 | Perf coverage for edits | A: no new gated workload. A non-gating diagnostic microbenchmark of `set` (unchanged and changed id) and `move` (within and across parents) runs before and after S3 and provides the edit evidence. B: add gated `edit/*` workloads, which reopens the frozen policy (16 workloads, alpha set for 32 tests) and needs a new pilot. | A. S3 moves code without changing it. B is worth doing as a separate policy change if edit performance becomes a goal. |
| D3 | Target package for the kernels | A: `core.model.internal.domain`, a new sub-area role package. B: `core.internal.domain`, next to `LoadAssets`. | A. It follows ADR-0001 §3 and keeps model rules apart from asset loading. |
| D4 | Names of the moved kernels | A: keep the `*Internal` suffixes. B: drop them, since the package already says internal. | A, to keep churn low. `SvgEdits.kt` declares the public `set`/`get`/`append`/`remove`/`replace` beside the kernel calls, so the suffix keeps the two apart. If B is chosen, rename during S3 so the manifest rows change only once. |

## Open

| Item | Status |
|---|---|
| Node rewriters in `SvgNode.kt` and `attribute` | 6 final-gate declarations in `core.model`, left for the node-model step |
| Non-JVM replay, device and browser runs | Final-gate items, as at P0–P1 |
