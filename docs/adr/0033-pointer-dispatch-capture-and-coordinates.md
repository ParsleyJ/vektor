# 0033 — Compose pointer dispatch: capture, coordinates, non-consumption

- Status: Accepted (2026-12-09)
- Deciders: ParsleyJ

## Context

Demos need to drag and transform nodes the way an editor does. ADR-0032 gives
`hitTest` over the projected tree, but a Compose host had no way to receive
pointer input in document space. Its tap hook (`onLinkActivate`) reports only
`<a>` regions, and the slot and link overlays already sit above the canvas.

## Decision

1. `Vektor` (both overloads) takes `onPointerEvent: ((SvgPointerEvent) -> Unit)?
   = null`, after `onLinkActivate`. `null` attaches no pointer input at all, so
   the canvas-only fast path is unchanged.
2. `SvgPointerEvent(kind, pointerId, position, viewBox, hit, scrollDelta, shift)` reports
   `kind` as `Down`, `Move`, `Up`, `Cancel` or `Scroll`. `pointerId` is Compose's
   `PointerId.value`, so concurrent pointers stay apart.
3. Coordinates. `position` is the pointer in document user space: the container's
   pixel point mapped through the inverse of `composeContentFit` (the same fit
   the canvas draws with). `viewBox` is the document-space rectangle that fit was
   built from, taken from the same scene the event was dispatched with, so a
   consumer reads `position` against the event's own `viewBox`, even when the
   document changed and the prepared tree has not caught up yet. A `null` viewBox
   gives the identity fit, and `viewBox` is then the canvas rectangle in pixels.
   `hit` is `prepared.tree.hitTest(position)`, and an empty document has no hit.
4. Capture. A `Down` captures the node it landed on, per pointer id. `Move` and
   `Up` of a pressed pointer report that captured node even after the pointer
   leaves it. `Scroll` uses a fresh hit test. A `Move` whose pointer is not
   pressed is hover: it uses a fresh hit test and releases any capture still held
   for that pointer (its `Up` was lost). `Up` releases the capture. `Cancel`
   releases it too.
5. Consumption. Events are not consumed, so the link and slot overlays keep
   working. The exceptions are consumed only when the reported `hit` is non-null:
   a `Scroll` over a node, and a drag `Move` of a pressed pointer over a captured
   node, so an enclosing scrollable does not move. A press on empty space captures
   nothing, so its drag passes through. Hover and `Down`/`Up` are never consumed.
6. Liveness. The callback and the scene (tree, viewBox, fit inputs) are read
   through `rememberUpdatedState`. A re-projection or a fit change during a drag
   reaches the next event without restarting the pointer loop, so the capture
   survives it.

## Ceilings

- `position` is in document user space, not pixels. Padding passed through the
  caller's `modifier` does not shift it: the pointer input sits after the padding,
  so the pixel offset it is mapped from is already canvas-relative. Pinned by
  `padding on the caller modifier does not shift the document position` in
  `PointerDispatchTest`.
- `Cancel` is part of the API but the Compose adapter does not synthesize it yet.
  Raw pointer events carry no cancel signal.
- `scrollDelta` is the raw wheel delta, not converted into document units.
- Down and Up use the `IgnoreConsumed` variants, so an overlay that consumes a tap
  does not leave a capture open.

## Consequences

- Public surface grows by `SvgPointerKind`, `SvgPointerEvent` and the
  `onPointerEvent` parameter on both `Vektor` overloads, so the `.api` dump changes.
- `.api` break: the new defaulted `onPointerEvent` parameter changes the JVM
  signature of both `Vektor` overloads (the `$default` bridge and the descriptor).
  Compiled Kotlin callers recompile with no source change. Java callers and any
  prebuilt binary that links `Vektor` must be recompiled against this version.
- `PointerScene` and `PointerCapture` stay `internal`. `pointerToDocument` is an
  internal function, unit-tested under each content scale and alignment.
