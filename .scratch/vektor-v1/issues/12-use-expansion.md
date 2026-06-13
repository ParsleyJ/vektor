# 12 — `<use>` expansion

Status: completed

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

## Comments

**2026-06-13 (implemented):** Shipped in the issue-11/12/16/13 batch
(phase 1). Decisions and deviations:

- **Expansion runs BEFORE the cascade** (pipeline stage 1), so clones
  inherit from the use SITE — spec shadow-tree inheritance for free.
- **Transform order follows SVG2, not the issue text**: the x/y
  translate is APPENDED to the use's own transform
  (`use.transform * translate(x,y)`), the target's own transform
  innermost. The resvg `transform-attribute-*` fixtures pin it.
- **D16 NodeId rule**: SHAPE targets inline as a bare styled clone
  carrying the use's NodeId; CONTAINER targets wrap in a `<g>` that
  carries it; cloned descendants get FRESH NodeIds (one target used
  twice cannot collide).
- **Style folding**: the use's style folds UNDER the target's own
  (own wins per field; `opacity` MULTIPLIES; `clip-path` own-else-use).
- **`<symbol>`**: its own `transform` is IGNORED (SVG 1.1 semantics —
  pinned by `structure/symbol/with-transform`); the viewport is
  synthesized as a REAL `<clipPath>` node + reference (projection
  needs no special case), honouring `overflow="visible"`; the
  issue-17 `viewBoxFit` does the viewBox→(width,height) mapping.
- **Cycles**: the detection stack includes ANCESTOR container ids
  (`indirect-recursive-2/3` self-references); the repeating edge drops
  with an Error, unresolved hrefs with a Warning (lenient runtime).
- **`<use>` inside `<clipPath>` works** — bare shape clones are valid
  clip children (`with-use-child` at SSIM 100); symbol-via-use stays
  excluded (containers are not valid clip children).

Graduations: 31/41 `structure/use` + 16/16 `structure/symbol` + 7
`structure/defs` at floors 90/95 (`complex-style-resolving-order`
followed once gradients landed). Out-of-v1 sentinels: `<use>` →
nested `<svg>` viewports, `display` inheritance, external files.
