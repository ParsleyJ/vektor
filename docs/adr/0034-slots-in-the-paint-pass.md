# 0034 — Slots in the paint pass: recorded layers, canvas-tree splice, shared input

- Status: Proposed (2026-12-11)
- Deciders: ParsleyJ

## Context

Slots were Compose boxes over (or under) the whole canvas, so template elements could not
overlap slot content in paint order, clip it with template clip paths, or blend over it.
Editors had to redraw decor to fake stacking. The slots requirements (R1-R35) ask for
"screen equals print": slot content painted at its place in the template's paint order,
clipped and composited like a raster image there, with runtime slots, host keys, geometry
queries, and per-slot updates without template re-renders.

## Decision

1. **Rendering: recorded layers drawn by the tree walk.** Each slot composable is laid out in
   Compose (input, focus, semantics) at its on-screen pixel size and records its drawing into
   its own `GraphicsLayer`. The renderer's `SlotPainter` draws that layer at the slot's
   `SlotMarker` during the canvas walk, under the full CTM and inside every enclosing clip,
   mask, opacity, blend and filter. The slot's own box, rotation and scale (and the 1/zoom
   factor that maps on-screen pixels back to user units) are layer properties, so moving a
   slot or changing its content does not re-walk the template.
2. **Slots are spliced into the canvas tree, not projected.** A pure `spliceSlots` (vektor-core)
   inserts markers below/above a named element, at the top of a group or the document, or
   replaces an element's leaf with an envelope that keeps the element's own clip, mask,
   opacity, blend and filter. Add, remove, reorder and clip opt-out re-run only the splice;
   projection no longer depends on the slot set. Projection-time `isSlot` is removed.
3. **Geometry outside the document.** Runtime slot geometry is a host lambda read only in
   layout and draw; zoom/pan is a `viewTransform` on `VektorViewState`, which also answers
   geometry queries (slot transform/bounds, point mapping) computed from the same state the
   renderer draws with.
4. **Input: shared sibling hit-testing.** Slot and input-target boxes are z-ordered by paint
   index and share pointer input with siblings (`sharePointerInputWithSiblings`), so every
   slot under the pointer is hit from the top down and the standard consumption rules
   decide fallthrough. Template elements have no Compose nodes and never capture input,
   except declared input targets and `<a>` links, which consume within their exact shape
   (`hitTest`).
5. **API.** `Vektor(slots = { Slot(key, placement, geometry, order, clipping) { … } })`
   replaces `slotResolver`/`SlotResolver`/`SlotInfo`.

## Consequences

- Template and slot content are drawn in one pass under one CTM: alignment under zoom is exact.
- A slot clip opt-out lifts clip paths structurally to siblings; it cannot lift a clip above a
  filter (reported as a warning). Masks are never lifted.
- Android masks and filters render through software bitmaps; slots under them may need an
  explicit redraw per content change (scoped invalidation) or a hardware-layer mask path.
- Skewed ancestors are rendered exactly but slot input mapping ignores skew (warning).
- Fallthrough relies on content handlers honouring consumption.
- Links now stack in paint order instead of above all slots.
- Breaking: Vektor, TreeRenderer, PreparedSvg.drawCanvasTree, VektorRasterizer.draw,
  SlotMarker.node (nullable), SlotUnderlyingKind.Runtime; pre-release, migration in the
  slots guide.

## Alternatives rejected

- **Overlay boxes with fake z-order** (the status quo): cannot interleave with template paint.
- **Rasterising slot content into the document** (doc.set image per frame): reprojection per
  change, no live Compose input, violates R26.
- **Projection-time slot markers** (`isSlot`): every slot-set change invalidates the
  projection cache; markers dropped the element's own clip and effects.
