# 14 — Slot dispatch plumbing

Status: ready-for-human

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
