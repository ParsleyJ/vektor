# 12 — `<use>` expansion

Status: ready-for-human

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

`<use href="#id">` (and the legacy `xlink:href`) element expansion. The `expandUses` projection stage is no longer a stub — it inlines `<use>` targets with proper transform composition and NodeId preservation per D16. Symbol libraries, icon sheets, and any SVG that reuses a defined shape now work.

**Domain (`:vektor-core`):**

- `SvgUse(href: String, x: Float, y: Float, width: Length?, height: Length?, transform: Affine = identity())` — references another node by id. Implements `SvgNode` but is NOT a `Container` (its expansion produces the actual nodes during projection).
- `SvgSymbol(id: String?, viewBox: Rect?, children: ImmutableList<SvgNode>)` — definitional symbol container. Like `<g>` but only renders when referenced via `<use>`.

**Parser (`:vektor-parser`):**

- `<use>`, `<symbol>` recognized.
- `href=` and `xlink:href=` both parsed (accept both for compatibility; produce the same `href` field).

**Projection (`:vektor-core`):**

- `expandUses` is no longer a pass-through stub. It walks the tree top-down. For each `SvgUse`:
  - Look up `href` (strip leading `#`) in the document's id index.
  - If found, deep-clone the target subtree (the clone preserves the target's NodeIds where unambiguous; but per D16, the EMITTED RENDERABLES carry the `<use>`'s own NodeId on their top-level node — so that hit tests on rendered geometry resolve to the `<use>`, not the original target).
  - Compose transforms: the cloned subtree's effective transform = `Affine.translate(use.x, use.y) * use.transform * target.transform`.
  - Replace the `<use>` node in the tree with the transformed clone.
  - If the target is `<symbol>` with a `viewBox`, apply viewBox-to-(width,height) fit transform additionally.
- Cycles in `<use>` chains: detect (id seen on the current expansion stack); append `SvgIssue(Severity.Error, "use cycle: A → B → A", source)`; drop the `<use>`.
- Unresolved `href`: append `SvgIssue(Severity.Warning, "unresolved use href", source)`; drop the `<use>` (lenient runtime).

NodeId preservation rule (D16):
- The emitted top-level `Renderable` from a `<use>` expansion carries `use.nodeId`, not the target's nodeId.
- Children inside the expansion can carry the cloned target's NodeIds (or a transformed variant — choose one and document).

**Tests:**

- `expandUses` test: target in `<defs>`; nested `<use>` chains; transform composition (use's `x/y` + use's `transform=` + target's `transform=` compose correctly); NodeId preservation rule asserted; cycle detection appends issue and drops the node; unresolved href appends issue and drops.
- Resvg suite: `<use>` fixtures graduate (large jump — icon sheets and symbol-using fixtures unlock).

**Demo:**

`App()` adds a `<defs>` containing a `<symbol id="star">` (some star path) and three `<use href="#star" x="..." y="..." transform="rotate(30)" />` instances placed at different positions. The same star, drawn three times, with one source definition.

## Acceptance criteria

- [ ] `expandUses` inlines `<use>` targets with correct transform composition.
- [ ] `<use>`'s NodeId is preserved on the emitted top-level Renderable (D16); asserted by unit test.
- [ ] Cycle detection works; cyclic `<use>` chains produce an `SvgIssue` and drop the node.
- [ ] Unresolved href produces an `SvgIssue` and drops the node (lenient runtime).
- [ ] `<symbol>` content is NOT rendered directly; only via `<use>` reference.
- [ ] `<symbol viewBox="...">` fits correctly into `<use width="..." height="...">` bounds.
- [ ] Resvg suite: `<use>` and `<symbol>` fixtures graduate; no regressions.
- [ ] All four KMP demos build and run; the new icon-reuse example renders correctly.
- [ ] Headless JVM CI test passes.

## Blocked by

- `08-transforms-g.md`
