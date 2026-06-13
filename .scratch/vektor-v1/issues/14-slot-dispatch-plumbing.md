# 14 — Slot dispatch plumbing

Status: completed

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

The flagship feature, plumbing layer. `SlotMarker` Renderable + `slotResolver` parameter on `@Composable Vektor()` + `SlotBox` Compose layout wrapper + `key(nodeId)` adapter wiring. After this issue, a developer can pass a slotResolver and the matched node is replaced by their composable, positioned and clipped by `SlotBox`. The Compose UI tests + recomposition-skip assertion + cross-platform validation land in issue 15.

**Contract (PRD-pinned, repeated here for reference):**

```kotlin
typealias SlotResolver = (SvgNode) -> (@Composable (SlotInfo) -> Unit)?

data class SlotInfo(
    val bounds: Rect,
    val ctm: Affine,
    val node: SvgNode,
)
```

Resolver returns null → node renders normally. Non-null → node is NOT drawn to canvas; `SlotBox(SlotInfo)` renders the composable, applies `ctm`, sizes to `bounds`, clips to `bounds` by default.

**Renderable (`:vektor-core`):**

`SlotMarker` per R5:

```kotlin
data class SlotMarker(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val underlyingKind: SlotUnderlyingKind,
) : Renderable

sealed interface SlotUnderlyingKind {
    data class Geometry(val bounds: Rect) : SlotUnderlyingKind
    data object Text : SlotUnderlyingKind
}
```

**Projection (`:vektor-core`):**

- `projectGeometry` accepts an `isSlot: (NodeId) -> Boolean` predicate (already present in the signature from issue 04).
- When a node's `nodeId` matches `isSlot`:
  - Emit `SlotMarker(nodeId, ctm, kind)` where `kind` is `Geometry(bounds)` for shape nodes (the bounds are known from `projectGeometry`'s normal path) or `Text` for `<text>` (bounds unknown — adapter measures via TextMeasurer).
  - DO NOT recurse into the matched node's subtree (the slot replaces the entire subtree).
  - DO NOT emit the underlying `PathLike`/`TextLike`/`ImageLike`/`Container` for the matched node.

**Compose adapter (`:vektor-compose`):**

- `@Composable Vektor` gains a `slotResolver: SlotResolver = { null }` parameter:

```kotlin
@Composable
fun Vektor(
    document: SvgDocument,
    slotResolver: SlotResolver = { null },
    contentScale: ContentScale = ContentScale.Fit,
    modifier: Modifier = Modifier,
)
```

- Build `isSlot: (NodeId) -> Boolean` from `slotResolver`: walk the doc, ask `slotResolver(node)`, collect ids where non-null. Cached with `remember(document, slotResolver) { ... }`.
- After Canvas draws non-slot renderables, iterate `SlotMarker` entries and render each in a keyed `SlotBox`:

```kotlin
val tree by remember(document, slotResolver) {
    derivedStateOf { document.renderTree(isSlot) }
}

Box(modifier) {
    Canvas(Modifier.matchParentSize()) { SvgRenderer.draw(this, tree, textMeasurer, imageDecoder) }
    for (r in tree) {
        if (r is SlotMarker) {
            key(r.nodeId) {
                SlotBox(
                    info = r.toSlotInfo(document),  // resolves Text kind via textMeasurer if needed
                    composable = slotResolver(document.findById(r.nodeId)!!)!!,
                )
            }
        }
    }
}
```

- `SlotBox(info: SlotInfo, composable: @Composable (SlotInfo) -> Unit)`:
  - A Compose layout that positions itself at `info.bounds` (in local coordinates), applies `info.ctm` via `graphicsLayer { transformOrigin = TopLeft; transform = info.ctm.toComposeMatrix() }`.
  - Clips to `info.bounds` by default — `Modifier.clip(RectangleShape).size(info.bounds.size)`.
  - Invokes `composable(info)` inside.

**Tests:**

- `projectGeometry` test: `isSlot` returning true for a node emits `SlotMarker` and excludes the subtree's other Renderables.
- `:vektor-core` test: SlotUnderlyingKind dispatch — geometry node emits `Geometry(bounds)`, text node emits `Text`.

(The end-to-end Compose UI tests and recomposition-skip assertion are in issue 15.)

**Demo:**

`App()` adds a `<rect>` with a known id; `slotResolver` matches it and returns a Compose `Button(onClick = { /* increment a counter */ }) { Text("Slot!") }`. Clicking the button increments the counter (proves hit testing flows through).

## Acceptance criteria

- [ ] `SlotMarker`, `SlotUnderlyingKind`, and `SlotInfo` live in `:vektor-core` (or `:vektor-compose` for `SlotInfo` if Compose-typed `Rect` makes that cleaner).
- [ ] `projectGeometry` correctly emits `SlotMarker` for matched nodes and excludes their subtrees.
- [ ] `@Composable Vektor` accepts `slotResolver` and renders matched nodes as composables in `SlotBox` wrappers.
- [ ] `SlotBox` applies CTM via `graphicsLayer`, sizes to bounds, clips to bounds by default.
- [ ] Hit testing flows through to the slot composable (clicking the demo button increments the counter).
- [ ] Resvg suite: slot-using fixtures (if any) gated to skip — slot dispatch is a VeKTor feature, not an SVG-spec feature.
- [ ] All four KMP demos build and run; the new slot example works.
- [ ] Headless JVM CI test passes (slot dispatch is a no-op in headless rasterize — slots are a Compose-runtime feature; document this).

## Blocked by

- `08-transforms-g.md`
- `13-text-tspan.md`

## Comments

**2026-06-13 (implemented):** Shipped with issue 15 in one PR (#14),
per-phase commits A–D. Decisions and deviations:

- **`SlotMarker` shape**: carries `bounds: Rect` and `node: SvgNode`
  directly (the spec nested `bounds` under `Geometry` and proposed
  `slotResolver(doc.findById(nodeId)!!)!!`). `SlotUnderlyingKind`
  collapses to a pure `Geometry`/`Text` tag. Carrying the node avoids
  the banned `!!` AND works for `<use>`-cloned slots — expansion mints
  fresh `NodeId`s with no resolvable `id`, so a document lookup could
  never reach them. The renderer never reads `node` (`is SlotMarker ->
  Unit`), so the draw path stays model-free in practice.
- **`isSlot` signature**: the pre-existing (issue 04) projection param
  is `(SvgNode) -> Boolean`, not `(NodeId) -> Boolean` as the spec
  said. It was dead until now; wired at the top of `project`, before
  the shape/container dispatch. Bounds + kind for the marker come from
  the node's NORMAL projection (`projectNode`, which never re-enters
  the slot gate), reusing existing shape bounds math instead of
  duplicating it. A node that would project to nothing (degenerate
  shape, hidden clip, empty text) yields no marker.
- **Exhaustive-`when` fan-out**: the new variant forced arms in five
  production whens (`ToCanvas` root fit, `Rasterize.containsText`,
  `ProjectGeometry.resolveClip` + `boundsLocal`,
  `ComposeCanvasRenderer.drawNode`) plus the sealed-narrowing test
  helpers — exactly the compile-time safety the house rule buys.
- **`SlotBox` placement**: `graphicsLayer` has no arbitrary-matrix
  setter, so the absolute CTM is decomposed (via `Affine.decompose` of
  `ctm·translate(bounds)`) into translate/scale/rotate. **SVG skew on a
  slot's transform chain is dropped** — a documented v1 boundary (the
  underlying geometry is pruned anyway). The box is a `Layout` sized to
  bounds with `clip = true`, child measured at fixed bounds so a
  slot-filling composable fills it and an oversized one clips.
- **`Vektor` fast path preserved**: no-slot documents render through the
  unchanged `Canvas(modifier)` (resize repaints without recomposing);
  the `BoxWithConstraints` overlay path engages only when a node
  matches. `slotResolver` appended as a trailing defaulted param —
  source-compatible for every existing caller.
- **Headless**: `rasterize` has no `slotResolver` and projects
  `isSlot = { false }`, so a would-be-slot node renders normally;
  `SlotMarker` itself draws nothing. Pinned by `SlotRasterizeTest`.
