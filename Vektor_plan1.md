# VeKTor — Clean-Architecture Rewrite Plan (v2: rework)

> Status: **decisions locked.** R1–R9 plus the v1 carry-forward set form the executable plan. Ready for Phase 0.

## Context

The v1 plan (`witty-wandering-flurry.md`) had real architectural insight, but a thermo-nuclear review of the plan itself surfaced eight structural problems that would reproduce the POC's antipatterns under new names:

1. Six-module split doesn't carve at the joints — `edit` is a performative boundary; the "Correction to D9" patch admitted the `Attribute<N,V>` types couldn't actually live in `edit` because of Kotlin's module-scoped `internal`.
2. `renderTree` is the new `Coercion` — paint inheritance + defs resolution + `<use>` expansion + CTM accumulation + gradient resolution + bounds + slot emission + viewBox-fit, all in one entry point.
3. L1 alone is months of work (16+ node types, 7 value-type algebras, full `renderTree`, `toCanvas`) with no integration signal until L5.
4. The immutable+NodeId+PersistentList+Attribute stack solves "single change-propagation mechanism" by deferring the question to the adapter; C5 is still unresolved (linked Q2 doesn't exist).
5. Document internally contradicts itself (D15 vs sealed `Renderable` interface; D17 vs MVP scope statement; D9 vs Correction; orphan Q2 reference).
6. L4's resvg suite + SSIM + HTML report is non-critical-path infrastructure placed on the critical path.
7. L6 (`resolve`) ships *after* L5 (`compose`) yet D7 declares `loadAssets` part of the public pipeline.
8. Domain `ContentScale` enum duplicates a Compose enum to maintain purity — pure ceremony.

The POC weighs in at ~1530 lines of meaningful source (excluding demo app), biggest file 454 lines. The v1 plan was 669 lines of plan for a POC of 1530 lines of code.

This rework's goal: keep the genuine wins (typed domain, geometry-projection separation, polymorphism over `when`, immutable values), resolve the open questions, collapse the ceremony, and reorder for vertical-slice delivery.

## Carried forward from v1 (still locked)

These remain correct and aren't being re-litigated:

- **D1** Domain = SVG-the-spec (named after SVG concepts, not generic vector graphics).
- **D3** `NodeId` as opaque internal identity, distinct from SVG `id=` attribute.
- **D10** POC archived out of build; preserved on-disk as reference.
- **D13** Port POC's `XmlPull` cleanly (fix self-close-pop bug; hoist entity table; `Sequence<XmlEvent>` API).
- **D16** `<use>` expansion keeps the `<use>` node's `NodeId` on emitted geometry.
- **D17** `UnknownPolicy.{Drop, RecurseChildren}`; no `SvgUnknown` in domain.
- **D18** `ImageRef` with opaque `Key` interface; domain never holds image bytes.
- **D20** `PathCommand.ArcTo` survives in `PathData`; arc → cubic conversion lives in render adapter.
- **C1–C11** "do not regress" constraints from the POC review.

## Decisions being reworked

### R1. Pure-functions library. No holder. Slot/canvas recomposition skipping is a structural-sharing property of `renderTree`, not a Compose-coupled API.

The library exports an immutable `SvgDocument` and pure mutation functions (`doc.set(id, attr, v)` returns a new doc). It does **not** ship a `MutableSvgDocument`, a `Flow<DomChange>`, or a `rememberSvgDocumentState`. The app holds state with whatever primitive it prefers (`mutableStateOf<SvgDocument>`, a Redux store, anything).

C5 dissolves: there is no "change propagation mechanism" in the library. There is only "produce new immutable document; consumer redraws."

**The non-trivial part — and the user's explicit ask — is that unchanged slots and unchanged subtrees must not cause unnecessary Compose recomposition or work.** That property is delivered by *structural sharing all the way through `renderTree`*, not by exposing Compose state from the library.

### R1b. Skip mechanism = structural sharing + stable `Renderable` + `key(nodeId)` in the adapter.

The mechanism, end-to-end:

- `SvgContainerNode.children` is `kotlinx.collections.immutable.PersistentList<SvgNode>`. Mutations rebuild only the spine from root to mutation point; unrelated subtrees retain reference equality.
- Domain nodes are immutable data classes — structural equals, free `equals` / `hashCode`.
- `renderTree` is memoized per-subtree, keyed on `(subtree-reference, inherited-paint, parent-ctm)`. A subtree whose reference is unchanged and whose inherited context is unchanged returns the same `Renderable` list **by reference**. The memo is local to a single `renderTree(doc, isSlot)` call's traversal — no global cache, no invalidation problem.
- `Renderable` subtypes are data classes with structural `equals`. Compose treats them as `@Stable`.
- The Compose adapter does:
  ```kotlin
  val tree by remember(document, slotResolver) {
      derivedStateOf { document.renderTree(isSlot) }
  }
  for (r in tree) if (r is SlotMarker) {
      key(r.nodeId) { SlotBox(r, slotResolver!!) }
  }
  ```
  `key(nodeId)` keeps each slot's composition identity stable across re-projections; `SlotBox`'s `Renderable` parameter is `@Stable`-equal across recompositions when the underlying subtree hasn't moved → Compose skips. Canvas redraws whenever any Renderable list-identity changes (acceptable; the unit-of-redraw for the renderer is the Canvas).
- The library does not import compose-runtime anywhere. All `State<T>` plumbing is in the adapter.

This pins **D14** (PersistentList), **D2** (immutable domain), **D3** (NodeId) as load-bearing — they're not just style, they're how recomposition skipping works. The `NodeId → path` index on `SvgDocument` is also kept, because it makes `doc.set(id, attr, v)` O(depth) instead of O(nodes).

### R2. Four modules: `vektor-core`, `vektor-parser`, `vektor-render`, `vektor-compose`. No umbrella aggregator.

| Module          | Contents                                                                                                | Depends on                                | Compose-aware? |
|-----------------|---------------------------------------------------------------------------------------------------------|-------------------------------------------|----------------|
| `vektor-core`   | Domain (`SvgNode`, `NodeId`, `Affine`, `Length`, `Color`, `Paint`, `PathData`, `ImageRef`), edit API (`Attribute<N,V>`, `doc.set/get/append/remove/replace`, `Build.*`), `Renderable` hierarchy + `renderTree` projection, resolve interfaces + `DefaultDataResolver`, `loadAssets` use case. Pure stdlib + `kotlinx.collections.immutable`. | —                                         | No             |
| `vektor-parser` | `XmlPull` port, attribute parsers (`LengthParser`, `ColorParser`, `TransformParser`, `PathDataParser`, `PointsParser`, `StyleParser`), AST builder, `Vektor.parse(xml, strict, unknown)`, `SvgIssue` / `Severity` / `SourceLoc`. | `vektor-core`                             | No             |
| `vektor-render` | `SvgRenderer.draw(scope: DrawScope, tree)`, `PathData → Compose Path` translator (with arc-to-cubic), `Brush` translator, `suspend rasterize(doc, size, ...)`, `DefaultImageDecoder`. No `@Composable`. | `vektor-core` + `compose-ui-graphics`, `compose-ui-text` | Partial (graphics/text only) |
| `vektor-compose`| `@Composable Vektor(...)`, `SlotBox`, slot dispatch wiring, viewBox-fit Affine from Compose `ContentScale`. | `vektor-render` + `compose-runtime`, `compose-ui` | Yes            |

**Why no umbrella.** Real consumer matrix:
- Server-side mutator / validator: `vektor-core` only.
- Server-side rasterizer from XML: `vektor-core` + `vektor-parser` + `vektor-render`.
- Programmatic-only Compose app: `vektor-core` + `vektor-render` + `vektor-compose` (skip parser).
- Typical Compose app: all four.

Every module has a non-hypothetical "consume me without the others" story. The umbrella would only matter if any consumer needed *all four* and found four coordinates annoying — but build files take four lines and the modules align with what the consumer is actually doing.

**Why edit lives inside core.** Kotlin `internal` is module-scoped. `Attribute<N, V>` instances must reach into a node's private constructor — they need to be in the same module as the node. They live in `vektor-core` as a package (`com.parsleyj.vektor.edit`), not their own Gradle module. The v1 plan tripped over this in "Correction to D9"; here it's structurally correct from the start.

**Why resolve lives inside core.** `loadAssets` produces an immutable transformed `SvgDocument`. It's a pure-functions use case. Its only non-domain dep is `kotlinx.coroutines.core` (for `suspend`). Splitting it would create another small-module ceremony module — fold it in.

### R3. `renderTree` is one public entry, factored internally into named private stages.

```kotlin
// vektor-core, public
fun SvgDocument.renderTree(isSlot: (NodeId) -> Boolean = { false }): List<Renderable>

// vektor-core, internal — pipeline stages, each independently unit-tested
internal fun SvgDocument.expandUses(): SvgDocument        // inline <use> targets, preserving the <use>'s NodeId on emitted geometry
internal fun SvgDocument.cascadeStyle(): SvgDocument      // fold paint + style inheritance onto leaves; resolve currentColor
internal fun SvgDocument.projectGeometry(isSlot: (NodeId) -> Boolean): List<Renderable>  // CTM accumulation, defs/gradient resolution, bounds, slot emission

fun List<Renderable>.toCanvas(canvasSize: Size, viewBoxFit: Affine): List<Renderable>  // post-pass, separate memo lifetime
```

`renderTree` is literally `expandUses().cascadeStyle().projectGeometry(isSlot)`. The pipeline is *the* implementation — no inline body that re-tangles the concerns.

Per-stage tests assert:
- `expandUses`: target in `<defs>`, nested `<use>` chains, transform composition (use's `x/y` + use's `transform=` + target's `transform=`), NodeId preservation rule.
- `cascadeStyle`: child overrides parent, child inherits unset, `currentColor` resolution, every inheritable attribute from the SVG spec.
- `projectGeometry`: CTM accumulation, defs lookup, gradient `userSpaceOnUse` vs `objectBoundingBox` math, bounds union for containers, slot predicate → `SlotMarker` emission with subtree exclusion.

`toCanvas` is a separate post-pass because its memo lifetime is different — it changes on canvas resize, while `renderTree` only changes on document mutation. The Compose adapter memos them at different levels:

```kotlin
val viewBoxTree by remember(document, slotResolver) { derivedStateOf { document.renderTree(isSlot) } }
val canvasTree  by remember(viewBoxTree, canvasSize, contentScale) { derivedStateOf { viewBoxTree.toCanvas(canvasSize, contentScale.toAffine(viewBox, canvasSize)) } }
```

The "structural sharing" of R1b carries through `expandUses` and `cascadeStyle` (each is a pure tree-to-tree transform that reuses unchanged subtrees) and is the foundation of `projectGeometry`'s per-subtree memo.

### R4. Phase 0 scaffolds, Phase 1 is a tracer-bullet, Phases 2+ are vertical SVG-feature slices gated by the resvg suite.

Strict bottom-up is abandoned. The resvg suite is pulled forward from a separate "L4 mega-gate" to **the per-feature-set oracle** — it tells us what works and what doesn't at every increment. `expected.toml` starts empty and grows as features land.

**Phase 0 — Scaffold.** No SVG semantics yet. The aim is "four modules compile; cross-cutting algebra has unit tests; resvg harness exists with zero passing entries."
- Four KMP modules wired (`vektor-core`, `vektor-parser`, `vektor-render`, `vektor-compose`) with the dependency graph from R2. Each empty besides scaffolding.
- POC archived per D10 (move to `poc-archive/`, drop from source set, rename `:vektor-core` Gradle project → `:vektor-core` *as the new core module* — careful: the old name is being reused for a different module, so the directory move is `vektor-core/` → `vektor-core-poc-archive/` followed by a fresh `vektor-core/` for the new module).
- Cross-cutting domain algebra fully built and tested *because it's referenced by every later phase*: `Affine` (with `*`, `decompose`, factory ops), `Length` + `LengthUnit` + `resolve`, `Color`, `Rect`, `Size`, `NodeId` value type. Each has its own focused unit test file.
- `kotlinx.collections.immutable` added to `vektor-core`.
- resvg-test-suite added as a git submodule under `vektor-render/test-resources/resvg-suite/`, pinned to a known commit.
- SSIM implementation in `vektor-render`'s test sources (pure-Kotlin, deterministic).
- Test harness skeleton: walks the submodule, calls a stub `rasterize`, reports per-entry SSIM, gates against `expected.toml`. `expected.toml` starts empty — every suite entry is implicitly `skip` until a feature lands and an entry gets a number.
- Demo apps stubbed to `Text("VeKTor rewrite in progress")`.

**Phase 1 — Tracer bullet.** One shape end-to-end. The architecture is on trial: if the design from R1–R3 holds up here, every later phase is just widening.
- `SvgCircle` (typed: `cx`, `cy`, `r`, `fill: Paint.Solid`, `transform: Affine`), `SvgSvg` container, `NodeId` index on `SvgDocument`.
- `Attribute<N, V>` for `SvgCircle.Cx/Cy/R/Fill`. `doc.set / get / append / remove / replace`. `Build.circle(...)`.
- Minimal `Paint` (just `Solid`; no Ref/None yet), minimal `Renderable.PathLike` (just paint + path + ctm; no Brush variants beyond Solid).
- `expandUses` / `cascadeStyle` / `projectGeometry` exist as stubs that pass `SvgCircle` through unchanged (no inheritance yet; no `<use>` yet).
- `vektor-parser` understands enough XML + attributes to parse `<svg><circle .../></svg>`.
- `SvgRenderer.draw` dispatches `PathLike` → `DrawScope.drawPath`.
- `@Composable Vektor` works for the circle. `:desktopApp` shows the circle.
- Slider drives `doc = doc.set(circleId, SvgCircle.Cx, slider)` at 60fps; recomposition verified to skip when other state changes.
- A handful of resvg-suite circle-only fixtures pass at SSIM ≥ some baseline; their entries graduate from implicit-skip to a number in `expected.toml`.

**Phases 2+ — Vertical feature-set slices.** Each phase adds one SVG feature dimension, end-to-end across all relevant modules, gated by the resvg subset for that feature. Each phase ships a green build + a wider `expected.toml` + a demo update where appropriate.

Suggested phase order (the resvg suite's own test categorisation is the natural guide; final ordering decided in execution):
- Phase 2: Remaining basic shapes — `rect`, `ellipse`, `line`, `polygon`, `polyline` with solid fill.
- Phase 3: `<path>` with all path commands (M/L/H/V/C/S/Q/T/A/Z), arc-to-cubic conversion in `vektor-render`.
- Phase 4: Transforms — `matrix`, `translate`, `scale`, `rotate(+cx,cy)`, `skewX`, `skewY`. CTM accumulation in `projectGeometry`.
- Phase 5: Paint inheritance + style cascade (`cascadeStyle` fully populated), `currentColor`, opacity, stroke attributes.
- Phase 6: `<defs>` + `<linearGradient>` / `<radialGradient>` + `Paint.Ref` resolution in `projectGeometry`.
- Phase 7: `<use>` expansion (`expandUses` fully populated).
- Phase 8: `<text>` + `<tspan>` (TextLike), `TextMeasurer` wired in `vektor-render`.
- Phase 9: Slot dispatch — `SlotMarker`, `key(nodeId)` adapter, `SlotBox` graphicsLayer.
- Phase 10: `<image>` + `data:` URI + `loadAssets` + `AssetResolver` interface.
- Phase 11: viewBox + `preserveAspectRatio` → `toCanvas`.
- Phase 12: POC archive deletion (when nothing useful remains).

**Per-phase gate format.** A phase ships when:
- All new unit tests pass.
- Relevant resvg-suite entries graduate to numbers (or `fail` if the feature is deliberately partial); no allowlist regressions.
- `:desktopApp` runs and the new feature is visible.
- (After Phase 9) all KMP targets build.

The resvg suite becomes the test corpus that *defines* what "feature X works" means, instead of a hand-authored expectations file.

### R5. `Renderable` parent declares `nodeId + ctm`; bounds live per-subtype; `Invisible` does not exist.

```kotlin
sealed interface Renderable {
    val nodeId: NodeId            // for slot key(...), for hit-test reverse-lookup, for adapter dispatch
    val ctm: Affine               // every shape has a position-in-world; cheap, shared field
}

data class PathLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val path: PathData,
    val paint: ResolvedPaint,
    val bounds: Rect,             // computed from path geometry in projectGeometry
) : Renderable

data class TextLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val runs: List<TextRun>,
    val paint: ResolvedPaint,     // bounds intentionally absent — adapter measures
) : Renderable

data class ImageLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val source: ImageRef.Resolved,
    val dst: Rect,                // explicit destination rect; bounds for this case
) : Renderable

data class Container(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val children: List<NodeId>,
    val bounds: Rect,             // union of children's bounds
) : Renderable

data class SlotMarker(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val underlyingKind: SlotUnderlyingKind,   // Geometry(bounds: Rect) | Text  — tells adapter whether to use known bounds or measure
) : Renderable

sealed interface SlotUnderlyingKind {
    data class Geometry(val bounds: Rect) : SlotUnderlyingKind
    data object Text : SlotUnderlyingKind          // adapter must measure runs from the original node
}
```

**Why no `Invisible`.** `projectGeometry` skips invisible nodes at the source — `display="none"`, `visibility="hidden"`, `<defs>`, `<clipPath>` content (definitional, not rendered), and `<symbol>` definitional content. They produce no `Renderable`. The renderer's dispatch table is one case shorter; nothing carries empty fields.

**Why `SlotMarker.underlyingKind` is a sealed type rather than `bounds: Rect?`.** A nullable bounds defers the discriminator into runtime checks scattered through the adapter. A sealed `SlotUnderlyingKind` makes "is this a text-slot or a geometry-slot?" a single pattern-match — and if a third case ever appears (e.g., `Image(href)` for slot-over-image), it lands cleanly. C11's "no dead virtuals" stays intact.

**D15 resolved.** TextLike has no `bounds` field. The Compose adapter holds the `TextMeasurer` and computes bounds during its render walk; when a `SlotMarker(_, _, Text)` appears, the adapter measures the original node's text runs and passes the measured `Rect` into `SlotBox`. This is the principled fix to the POC's `100×16` fake bounds.

### R6. Mutation API = typed `Attribute<N, V>` references + `doc.set / get / append / remove / replace`. (Same shape as v1's D5; Kotlin 2.5 constraint still binds.)

```kotlin
abstract class Attribute<N : SvgNode, V> internal constructor() {
    abstract fun get(node: N): V
    internal abstract fun set(node: N, value: V): N    // node-copy lives inside the same module as the node
}

// Per-shape attribute table, in vektor-core.
object SvgCircle {
    val Cx: Attribute<SvgCircle, Float>
    val Cy: Attribute<SvgCircle, Float>
    val R:  Attribute<SvgCircle, Float>
    val Fill: Attribute<SvgCircle, Paint>
    val Stroke: Attribute<SvgCircle, Paint>
    val StrokeWidth: Attribute<SvgCircle, Float>
    val Transform: Attribute<SvgCircle, Affine>
    // ... one per mutable field
}

// Public mutation surface.
fun <N : SvgNode, V> SvgDocument.set(id: NodeId, attr: Attribute<N, V>, value: V): SvgDocument
fun <N : SvgNode, V> SvgDocument.get(id: NodeId, attr: Attribute<N, V>): V
fun SvgDocument.append(parentId: NodeId, child: SvgNode): SvgDocument
fun SvgDocument.remove(nodeId: NodeId): SvgDocument
fun SvgDocument.replace(nodeId: NodeId, new: SvgNode): SvgDocument

// Construction (NodeId minted by the builder).
object Build {
    fun rect(x: Float, y: Float, width: Float, height: Float, /* defaults */): SvgRect
    fun circle(cx: Float, cy: Float, r: Float, /* defaults */): SvgCircle
    // ... one per shape
}
```

Properties (carried from v1 D5; the constraint is genuine):
- Node constructors stay private — `Attribute<N, V>` owns the copy internally.
- Per-attribute invariants (`r ≥ 0`, normalize percentages) live inside the `Attribute` impl, never scattered through the renderer.
- The mutation table per shape forces an explicit enumeration of the mutable surface — a feature, not a cost.
- Single mutation entry point; no `node.copy(...)` leaks to call sites.
- Where v1 placed `Attribute` types in `edit` (a separate module) and then walked it back in "Correction to D9", here they live in `vektor-core` from the start (R2 folded edit into core).

The `Attribute` table per shape *is* the rewrite's "deliberately enumerate the mutable surface per shape" forcing function. Every phase 2+ shape lands with its own `object SvgRect { ... }` / `object SvgPath { ... }` / etc. as part of the same PR.

### R7. `PathData.commands` = `ImmutableList<PathCommand>`.

```kotlin
data class PathData(val commands: ImmutableList<PathCommand>)

sealed interface PathCommand {
    data class MoveTo(val x: Float, val y: Float) : PathCommand
    data class LineTo(val x: Float, val y: Float) : PathCommand
    data class CubicTo(val c1x: Float, val c1y: Float, val c2x: Float, val c2y: Float, val x: Float, val y: Float) : PathCommand
    data class QuadTo(val cx: Float, val cy: Float, val x: Float, val y: Float) : PathCommand
    data class ArcTo(val rx: Float, val ry: Float, val xRot: Float, val largeArc: Boolean, val sweep: Boolean, val x: Float, val y: Float) : PathCommand
    data object Close : PathCommand
}
```

- Paths are never command-edited; they're replaced whole via `doc.set(pathId, SvgPath.D, newPathData)`. PersistentList's structural-sharing buys nothing here.
- `ImmutableList` (from `kotlinx.collections.immutable`) is `@Stable` to Compose — list-typed parameters in composables still permit skipping when contents are reference-equal.
- `PathCommand.ArcTo` remains a first-class primitive per v1 D20. Arc → cubic Bézier conversion lives in `vektor-render` as a cached `PathData → Compose Path` translation, keyed on `PathData` identity.
- Sealed-class `PathCommand` plus per-variant data classes give structural `equals` and natural programmatic construction in `Build.path { … }`.

### R8. Phase 1 tracer-bullet = pure-functions slider + `SvgCircle` projected to `PathLike` via cubic approximation.

Phase 1's job is to validate R1 through R7 end-to-end on the smallest possible feature surface. Concrete scope:

- **Shape:** `SvgCircle` only (`cx: Float, cy: Float, r: Float, fill: Paint.Solid, transform: Affine = Identity`). Other shapes deferred to Phase 2.
- **Container:** `SvgSvg` with `viewBox`. No `<g>` yet (Phase 4 is the right time, when transforms land).
- **Paint:** `Paint.Solid` only. No `Paint.None`, no `Paint.Ref`. No stroke yet.
- **Mutation:** `Attribute<SvgCircle, *>` for `Cx`, `Cy`, `R`, `Fill`. `Build.circle(...)`. `doc.set / get / append / remove / replace`. `NodeId → path` index on `SvgDocument`.
- **Projection:** `expandUses` and `cascadeStyle` are pass-through stubs (return doc unchanged). `projectGeometry` handles only `SvgCircle` and `SvgSvg`. Cubic-Bezier approximation of a circle (the standard 4-cubic ~kappa = 0.5522847... construction) emits one `PathLike(nodeId, ctm=Identity, path=circleAsCubics, paint=Solid, bounds=Rect(cx-r, cy-r, cx+r, cy+r))`.
- **viewBox:** assumed 1:1 with canvas in Phase 1. `toCanvas` exists but is identity. `preserveAspectRatio` math deferred to Phase 11.
- **Parser:** parses `<svg viewBox="0 0 W H"><circle cx="..." cy="..." r="..." fill="#rrggbb"/></svg>` only. `UnknownPolicy.Drop` for anything else. `XmlPull` ported from POC with the self-close-pop bug fix and entity table hoisted.
- **Renderer:** `SvgRenderer.draw` dispatches `PathLike → DrawScope.drawPath` (uses the cached `PathData → Compose Path` translator). `Container` short-circuits to iterate children. Other `Renderable` cases unreachable in Phase 1.
- **Compose entry:** `@Composable Vektor(document: SvgDocument, modifier: Modifier = Modifier)` — no `slotResolver`, no `contentScale` parameter yet (Phase 9 / Phase 11). Internally: `remember(document) { derivedStateOf { document.renderTree() } }` → `Canvas { SvgRenderer.draw(this, tree) }`.
- **Demo:** in `:vektor-samples` (see R9), a composable holds `mutableStateOf(initialDoc)`. A Compose `Slider` calls `doc = doc.set(circleId, SvgCircle.R, slider)` on each change. The library's pure-functions API is being used as intended; the structural-sharing skip is verified by adding a second non-mutated node (a sibling circle with a `Text("constant")` overlay) and confirming via Compose recomposition counter that the sibling's slot does not recompose.
- **Resvg suite:** the harness from Phase 0 is fed `:vektor-render`'s rasterize output. Whatever subset of resvg's circle-only fixtures we can pass at SSIM ≥ 90 graduates to numbered entries in `expected.toml`. Realistically a handful — the floor for Phase 1.

If Phase 1's demo runs and the sibling-skip recomposition assertion passes, R1b is structurally validated. If not, the design needs rework before any other shape ships.

### R9. Demo apps: `:desktopApp` and `:androidApp` live throughout; `:iosApp` and `:webApp` stay stubbed until Phase 12.

- `:vektor-samples` is a new KMP module with the `App()` composable in commonMain. `:desktopApp` and `:androidApp` call `App()` from Phase 1 onward.
- `:iosApp` and `:webApp` keep their `Text("VeKTor rewrite in progress")` stub through Phase 11.
- At Phase 12 (POC archive deletion), `:iosApp` and `:webApp` swap to `App()` and any platform-specific bugs are surfaced and fixed.
- Rationale: desktop is the dev iteration target (fastest build, easiest inspection); Android catches Android-specific Compose / KMP issues continuously (real-device feedback); iOS and Web get one big validation pass at the end rather than continuous tax across every phase. Risk: late surfacing of iOS / Web-specific bugs at Phase 12 — accepted because both targets are Compose Multiplatform-stable and the library has zero platform-specific code by R2.

---

## Module structure (final)

| Module             | Contents                                                                                            | Deps                                                |
|--------------------|-----------------------------------------------------------------------------------------------------|-----------------------------------------------------|
| `:vektor-core`     | Domain types + edit API + Renderable + renderTree + loadAssets + resolver interfaces + DefaultDataResolver | `kotlinx.collections.immutable`, `kotlinx.coroutines.core` |
| `:vektor-parser`   | XmlPull, attribute parsers, AST builder, `Vektor.parse`                                              | `:vektor-core`                                      |
| `:vektor-render`   | `SvgRenderer.draw`, `PathData → Compose Path`, `Brush` translator, `rasterize`, `DefaultImageDecoder` | `:vektor-core`, `compose-ui-graphics`, `compose-ui-text` |
| `:vektor-compose`  | `@Composable Vektor`, `SlotBox`, `ContentScale → Affine` mapping                                     | `:vektor-render`, `compose-runtime`, `compose-ui`   |
| `:vektor-samples`  | Shared `App()` composable (sample / demo)                                                            | `:vektor-compose`                                   |

Consumer matrix (no umbrella; pick what you need):
- Server-side mutator / validator: `:vektor-core` only.
- Server-side rasterizer (XML in, bytes out): `:vektor-core` + `:vektor-parser` + `:vektor-render`.
- Programmatic Compose app (no XML): `:vektor-core` + `:vektor-render` + `:vektor-compose`.
- Typical Compose app: all four (+ samples if cribbing the demo).

---

## Verification

End-to-end gates per phase:

```
# Phase 0 — scaffold compiles and resvg harness exists
./gradlew :vektor-core:assemble :vektor-parser:assemble :vektor-render:assemble :vektor-compose:assemble :vektor-samples:assemble
./gradlew :vektor-core:allTests        # Affine / Length / Color / Rect / Size / NodeId algebra
./gradlew :vektor-render:jvmTest --tests com.parsleyj.vektor.render.suite.ResvgSuiteTest   # green against empty expected.toml (everything skipped)

# Phase 1 — tracer bullet
./gradlew :desktopApp:run              # circle renders; slider drives radius at 60fps; sibling-slot skip-recomposition assertion passes
./gradlew :androidApp:installDebug     # same behavior on Android
./gradlew :vektor-core:allTests        # renderTree pass-through stubs + projectGeometry for Circle + structural-sharing memo test
./gradlew :vektor-parser:allTests      # parses Phase 1's SVG subset; UnknownPolicy.Drop drops other elements
./gradlew :vektor-render:jvmTest --tests com.parsleyj.vektor.render.suite.ResvgSuiteTest   # circle-only resvg subset passes at SSIM ≥ 90

# Phases 2+ — each adds expected.toml numbered entries, all four KMP targets compile, :desktopApp + :androidApp updated
./gradlew build                        # all modules
./gradlew :vektor-render:jvmTest --tests com.parsleyj.vektor.render.suite.ResvgSuiteTest   # no allowlist regression
./gradlew :desktopApp:run              # manual smoke
./gradlew :androidApp:installDebug     # manual smoke

# Phase 12 — iOS + Web online; POC archive deletion
./gradlew :webApp:wasmJsBrowserDevelopmentRun
# iOS: open iosApp/ in Xcode, run
git rm -r vektor-core-poc-archive/
```

Report locations:
- Per-module test reports under each module's `build/reports/tests/`.
- resvg suite HTML report at `vektor-render/build/reports/vektor/suite-report.html` (per-test similarity, sortable).
- Compose recomposition assertion in Phase 1's demo logs to `Logger`-captured output, asserted by a `:vektor-compose`-resident UI test.

---

## Critical files (anchor points for execution)

These exist post-Phase 0 and are the load-bearing files for every later phase:

- `vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/dom/SvgNode.kt` — sealed hierarchy + per-shape `object SvgX { val Attr: Attribute<SvgX, *> }` tables.
- `vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/dom/SvgDocument.kt` — `findById`, `getElementById`, `walk`, NodeId → path index, `set / get / append / remove / replace`.
- `vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/geom/Affine.kt` — `*`, `decompose`, factory ops; used by every phase.
- `vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/projection/RenderTree.kt` — public `renderTree`, internal `expandUses`, `cascadeStyle`, `projectGeometry`, `toCanvas`. The factored pipeline lives here; each stage is its own internal function.
- `vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/projection/Renderable.kt` — sealed hierarchy from R5.
- `vektor-parser/src/commonMain/kotlin/com/parsleyj/vektor/parser/XmlPull.kt` — pull parser ported from POC with bug fixes from `next_steps.md`.
- `vektor-parser/src/commonMain/kotlin/com/parsleyj/vektor/parser/Vektor.kt` — public `parse(xml, strict, unknown)` entry.
- `vektor-render/src/commonMain/kotlin/com/parsleyj/vektor/render/SvgRenderer.kt` — `draw(scope, tree, textMeasurer, imageDecoder)`; dispatches over the 5 `Renderable` cases.
- `vektor-render/src/commonMain/kotlin/com/parsleyj/vektor/render/PathTranslator.kt` — `PathData → Compose Path`, cached by identity, includes arc-to-cubic conversion.
- `vektor-render/src/commonTest/kotlin/com/parsleyj/vektor/render/suite/Ssim.kt` + `ResvgSuiteTest.kt` — the per-phase oracle.
- `vektor-compose/src/commonMain/kotlin/com/parsleyj/vektor/compose/Vektor.kt` — `@Composable Vektor(...)`, slot wiring, `key(nodeId)` per slot.
- `vektor-samples/src/commonMain/kotlin/com/parsleyj/vektor/samples/App.kt` — shared demo App() composable.

Reusable POC code worth porting (with cleanup) *lived* under
`vektor-core-poc-archive/` — now removed in the v1.0.0 hardening pass (issue 18)
once everything below was ported; it remains available in git history:
- `parse/XmlPull.kt` (189 lines) — pull parser shape, entity decoding.
- `parse/PathDataParser.kt` (237 lines) — has the arc-to-cubic math we keep.
- `parse/AttributeCoercion.kt` (225 lines) — split into per-type parsers (`LengthParser`, `ColorParser`, etc.) per C4 during the port.
- `render/SvgRenderer.kt` (454 lines) — the 17-arm `when`-block to *not* reproduce; structural patterns (Brush construction from `Color`) are reusable in isolation.

---

## Decision index (all resolved)

| #  | Decision                           | Resolution                                                                                       |
|----|------------------------------------|--------------------------------------------------------------------------------------------------|
| R1 | State propagation model            | Pure functions; immutable `SvgDocument`; no holder, no Flow.                                     |
| R1b| Recomposition skip mechanism       | Structural sharing through PersistentList + stable data-class Renderable + `key(nodeId)` adapter.|
| R2 | Module split                       | Four: `:vektor-core`, `:vektor-parser`, `:vektor-render`, `:vektor-compose`. No umbrella.        |
| R3 | `renderTree` shape                 | One public entry; private `expandUses → cascadeStyle → projectGeometry`; `toCanvas` separate.    |
| R4 | Implementation ordering            | Scaffold → tracer-bullet → vertical SVG-feature slices, resvg suite as the per-phase oracle.     |
| R5 | `Renderable` hierarchy             | Parent = `nodeId + ctm`; bounds per-subtype; `SlotMarker.underlyingKind` sealed; `Invisible` dropped. |
| R6 | Mutation API                       | Typed `Attribute<N, V>` + `doc.set / get / append / remove / replace`; per-shape `object SvgX`.  |
| R7 | `PathData.commands` storage        | `ImmutableList<PathCommand>`.                                                                    |
| R8 | Phase 1 tracer-bullet scope        | Pure-functions slider + `SvgCircle` projected to `PathLike` via cubic approximation.             |
| R9 | Demo apps                          | `:desktopApp` + `:androidApp` live throughout; `:iosApp` + `:webApp` stubbed until Phase 12.     |
