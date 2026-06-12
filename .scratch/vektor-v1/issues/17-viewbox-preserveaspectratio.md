# 17 — viewBox + preserveAspectRatio + toCanvas

Status: completed

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

Full `viewBox` + `preserveAspectRatio` math in the `toCanvas` post-pass. After this issue, an SVG with a viewBox renders at the correct aspect ratio in any-sized canvas, with the consumer's `ContentScale` choice respected, and rasterize output respects viewBox geometry too. All `meet` / `slice` × alignment combinations work.

**Domain (`:vektor-core`):**

- `PreserveAspectRatio(align: Alignment, meetOrSlice: MeetOrSlice)`.
- `Alignment` enum: `NONE`, `XMIN_YMIN`, `XMID_YMIN`, `XMAX_YMIN`, `XMIN_YMID`, `XMID_YMID` (default), `XMAX_YMID`, `XMIN_YMAX`, `XMID_YMAX`, `XMAX_YMAX`.
- `MeetOrSlice` enum: `MEET` (default — fit inside, may letterbox), `SLICE` (fill canvas, may crop).
- `SvgSvg` gains `viewBox: Rect?` and `preserveAspectRatio: PreserveAspectRatio` fields (parsed in earlier issues; now interpreted).
- `Vektor_plan1.md` says NOT to duplicate a `ContentScale` enum in the domain (drop the v1-plan duplication ceremony). The Compose adapter consumes Compose's `ContentScale` directly.

**Projection (`:vektor-core`):**

`toCanvas(viewBoxTree: List<Renderable>, canvasSize: Size, viewBoxFit: Affine): List<Renderable>`:

- Computes an Affine `viewBoxFit` from `(viewBox, canvasSize, preserveAspectRatio)` — this is the "fit the viewBox into the canvas" transform per SVG spec §7.10.
- Applies `viewBoxFit` as a post-multiply onto every `Renderable.ctm` in the tree (a tree-walking transform).
- Returns a new list of Renderables with their CTMs adjusted.

`viewBoxFit` computation:

```
canvas-aspect = canvasSize.width / canvasSize.height
viewBox-aspect = viewBox.width / viewBox.height

scale-x = canvasSize.width / viewBox.width
scale-y = canvasSize.height / viewBox.height

if (preserveAspectRatio.align == NONE):
    scale = (scale-x, scale-y)   // non-uniform; full stretch
else:
    uniform-scale = case meetOrSlice:
        MEET  -> min(scale-x, scale-y)
        SLICE -> max(scale-x, scale-y)
    scale = (uniform-scale, uniform-scale)

translate = align-based:
    x-shift = case align horizontal:
        XMIN -> 0
        XMID -> (canvas.width - viewBox.width * scale) / 2
        XMAX -> canvas.width - viewBox.width * scale
    y-shift = (same for vertical)

viewBoxFit = Affine.translate(translate.x, translate.y) * Affine.scale(scale.x, scale.y) * Affine.translate(-viewBox.minX, -viewBox.minY)
```

**Compose adapter (`:vektor-compose`):**

- `Vektor(..., contentScale: ContentScale = ContentScale.Fit)` — the `contentScale` parameter is now meaningful.
- Compose's `ContentScale → PreserveAspectRatio` mapping:
  - `ContentScale.None` → `Alignment.NONE`
  - `ContentScale.Fit` → `Alignment.XMID_YMID + MeetOrSlice.MEET`
  - `ContentScale.Crop` → `Alignment.XMID_YMID + MeetOrSlice.SLICE`
  - `ContentScale.FillBounds` → `Alignment.NONE` (treats as Fit-but-stretched-non-uniformly per SVG spec)
  - `ContentScale.FillWidth` / `FillHeight` / `Inside` → composed approximations documented in the API docs.
- Two-level memo per R3:

```kotlin
val viewBoxTree by remember(document, slotResolver) { derivedStateOf { document.renderTree(isSlot) } }
val canvasTree  by remember(viewBoxTree, canvasSize, contentScale) {
    derivedStateOf { viewBoxTree.toCanvas(canvasSize, contentScale.toViewBoxFit(viewBox, canvasSize)) }
}
```

**`rasterize` (`:vektor-render`):**

- `rasterize` and `rasterizeToPng` use the SVG's own `preserveAspectRatio` to fit into the requested `size` (no `ContentScale` parameter — the caller controls geometry via `size` + `padding`).

**Tests:**

- `toCanvas` math: for each `(viewBox, canvasSize, preserveAspectRatio)` combination from a fixture table, assert the computed `viewBoxFit` Affine matches an expected reference within float tolerance. Cover all 9 alignment × 2 meet-or-slice combos + NONE.
- Compose adapter: `ContentScale` mapping produces the expected `PreserveAspectRatio` for each case.
- Render: a viewBox-using fixture at different canvas sizes produces correctly-fitted output (rasterize + SSIM compare against expected).
- Resvg suite: viewBox-using fixtures graduate.

**Demo:**

`App()` adds a `Vektor(...)` rendering of a viewBox-using fixture inside a resizable `Box`; the user can resize the container and observe Fit / Crop / Stretch behaviors via radio buttons that switch `contentScale`.

## Acceptance criteria

- [ ] `viewBox` parses correctly on `<svg>`.
- [ ] `preserveAspectRatio` parses all 9 alignment values + meet/slice + NONE.
- [ ] `toCanvas` produces correct `viewBoxFit` Affine for every combination (asserted by per-combo unit test).
- [ ] `ContentScale` → `PreserveAspectRatio` mapping is documented and tested.
- [ ] Resize behavior: in all 4 KMP demos, switching contentScale visibly changes fit; resizing the container reflows correctly.
- [ ] `rasterize` produces correctly-fitted output for viewBox-using docs at varying `size` arguments.
- [ ] Resvg suite: viewBox fixtures graduate; no regressions.
- [ ] All four KMP demos build and run.
- [ ] Headless JVM CI test passes.

## Blocked by

- `05-tracer-bullet-circle-rasterize.md`

## Comments

**2026-06-11 (finding from issue 06):** Every expected PNG in the resvg
test suite is rendered at 2.5× the fixture's viewBox (500×500 for a
200×200 viewBox). With `toCanvas` as identity, nothing in the suite can
score meaningfully — which makes this issue the gate for the entire
resvg graduation backlog. When implementing, re-run
`ShapeFixtureScoreProbe` (vektor-render jvmTest, env-gated with
RUN_SCORE_PROBE=1) and graduate the basic-shapes tranche from issue 06
plus anything else that clears its floor.

**2026-06-12 (implemented, PR #7):** Landed with two deliberate
deviations from the spec text above, both grilled:

- **No ContentScale→PreserveAspectRatio mapping table.** The Compose
  adapter computes the fit exactly from
  `ContentScale.computeScaleFactor` plus a new
  `alignment: Alignment = Center` parameter (API parity with `Image`);
  PAR math is used only for the document's own `preserveAspectRatio`
  (the `rasterize` path, hence the resvg suite). This makes
  FillWidth/FillHeight/Inside exact instead of "composed
  approximations".
- **The fit applies to root-level CTMs only**, not "onto every
  Renderable.ctm" as written above — CTMs are node-local and the
  renderer nests them via `withTransform`, so a per-node application
  would compound the fit once per depth.

Also landed here: SVG2 ellipse negative-radius auto-mirroring
(surfaced by the graduation pass), a `ManifestTest` pin on the
`"fail"`-sentinel mechanism (the original circle/simple-case sentinel
key carried a `tests/` prefix the harness never matched, so it was
inert), and a non-1:1 smoke fixture (`circle-green-2x-scale`).
49 shapes/* fixtures graduated; the remaining sentinels need Length
units (13/16-era), transforms (08), or ellipse missing-radius `auto`
modeling. The painting tranche graduates with issue 09.
