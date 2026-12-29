# ADR-0014 — The `<mask>` element: projection + luminance compositing

- Status: Accepted (2026-06-28)
- Deciders: ParsleyJ

## Context

SVG `<mask>` enables **soft (per-pixel) coverage** — each pixel of the masked
element's rendered output is multiplied by a coverage value derived from the
mask's own content. This is fundamentally different from `<clipPath>`, which
produces a hard 1-bit boundary: a clip either fully includes or fully excludes
each pixel; a mask can produce any coverage from 0 to 1.

An anti-aliased clip can have partial coverage at its boundary. Clips containing
text are represented by alpha masks because the projection cannot obtain glyph outlines.

Two coverage channels are defined by the SVG spec:

- **Luminance** (the SVG default, `mask-type="luminance"`): coverage equals
  `luma(color) × alpha` of the mask's rendered pixel
  (ITU-R BT.709: 0.2125R + 0.7154G + 0.0721B, per SVG §16.6.3). A white
  mask passes fully; a black mask blocks completely; a grey mask attenuates.
- **Alpha** (`mask-type="alpha"`): coverage equals the raw alpha channel of
  the mask's rendered pixel. Color is irrelevant; `rgba(0,0,0,0.5)` and
  `rgba(255,255,255,0.5)` produce the same 50% coverage.

`<mask>` was a critical gap in VeKTor's AndroidSVG feature-parity list
(issue #167, cluster C9): AndroidSVG supports `<mask>` fully, and the
conformance suite's `masking/mask` category provides 39 fixture pairs.

## Decision

### 1 — `SvgMask` model node

A new `SvgMask` data class is added to the sealed `SvgNode` hierarchy as an
`SvgContainer`. It carries:
- `maskUnits` ([MaskUnits]) — coordinate system for the region rect
  (`x`/`y`/`width`/`height`). Default: `OBJECT_BOUNDING_BOX`.
- `maskContentUnits` ([MaskContentUnits]) — coordinate system for the child
  geometry. Default: `USER_SPACE_ON_USE`.
- `x`/`y`/`width`/`height` (`Length?`) — the optional mask clipping region.
  `null` on any dimension means "use the SVG default −10%..120% outset".
- `style` ([Style]) — carries the cascaded `mask-type` via [Style.maskType].

`mask-type` is modeled on the `<mask>` node's own `style` (not on the
referencing element), consistent with the SVG spec: `mask-type` is a property
of the mask element, not of the masked element.

### 2 — `MaskProjection` — region / units / content CTM / cycle guard

A stateless internal object `MaskProjection` (mirroring `ClipProjection`)
resolves a `mask: url(#id)` reference against the document's mask index and
produces a `MaskResolution`:

- **`None`** — mask is unset, `none`, the ref id is missing, or the cycle
  guard fires (lenient, no issue emitted; matches resvg oracle).
- **`Hidden`** — the `<mask>` resolves but has no children: every pixel is
  zero coverage; the masked element renders nothing (container pruned at
  projection time).
- **`Masked(spec)`** — normal case: the children are lowered to `Renderable`s
  and packaged in a `MaskSpec` with the computed region rect and coverage mode.

**Region computation:** absent `x`/`y`/`width`/`height` attrs fall back to
the `−10%..120%` outset of the masked element's geometry bounding box for
BOTH `maskUnits` modes (matching the resvg oracle behavior).

**Content CTM:** when `maskContentUnits=objectBoundingBox`, a
`translate(bx,by)·scale(bw,bh)` CTM is pre-multiplied into each child's
node-local transform before lowering. The mask element's own `transform`
attribute is IGNORED per SVG spec and confirmed by the resvg oracle.

**Cycle guard:** the ref id is added to the `visited` set before lowering
children; any nested `mask` reference that resolves back to an id already in
`visited` returns `None` (lenient).

### 3 — `Container.mask` threading and compositing order

The projection's post-effects chain for leaf shapes is:

```
clip → mask → opacity → filter
```

implemented as:

```
mask( filter( raw ) )
```

— filter is innermost (applied to the shape's own pixels), mask is outermost
(applied to the filter-wrapped result). The `clip` property resolves at the
`SvgContainer` level, outside this chain, and is unaffected.

`<clipPath>` children bypass BOTH filter and mask (`applyFilter = false`):
they contribute only silhouette geometry; neither effect applies per SVG §14.
Their own clip remains effective. For a clip containing text, projection uses an
unbounded alpha mask and applies the filter, glyph clip, authored mask, opacity
and blend in that order.

The `Container` render-tree node carries a nullable `mask: MaskSpec?` field
alongside the existing `clip: ClipDefinition?` and `effect: RenderEffectSpec?`
fields. The renderer draws the mask container using `renderWithMask`.

### 4 — `renderWithMask` — two-platform DST_IN compositing

An `expect/actual` function `renderWithMask` (mirroring `renderWithEffect`)
performs the two-layer DST_IN blend:

**Skiko:** two nested `saveLayer` calls. The inner layer's paint carries
`ColorFilter.luma` for luminance mode, which operates on premultiplied sRGB
and yields `alpha = luma(C·A) = luma(C)·A` — the SVG §16.6.3-correct
coverage in a single pass. `BlendMode.DST_IN` composites the mask layer into
the outer (content) layer.

**Android:** two ARGB8888 offscreen bitmaps. Because Android's
`ColorMatrixColorFilter` operates on **non-premultiplied** color, achieving
`luma(C) × alpha` requires a **two-pass** approach:

1. Pass 1 — apply the luma matrix (`A-out = 0.2125R + 0.7154G + 0.0721B`)
   to extract `luma(C)` into the alpha channel of a `lumaBitmap`. This
   discards the original mask alpha.
2. Pass 2 — DST_IN `lumaBitmap` with the original `maskBitmap` to restore
   the alpha factor, giving `luma(C) × original_alpha`.

Both passes operate on CPU pixel data, making the Android path slower than
the Skiko GPU path. Hardware-accelerated mask rendering (`RenderNode`) is a
deferred improvement (issue #229).

### 5 — Clean-room from AndroidSVG

The mask feature was developed against the SVG spec and the resvg oracle.
AndroidSVG source code was referenced only as a feature-parity checklist, not
as an implementation guide. VeKTor's `MaskProjection` and `renderWithMask`
are independent implementations.

## Known limitation — gradient / partial-alpha mask content (issue #229)

Luminance masks over **gradient or partial-alpha mask content** render at
approximately **89–94 SSIM** vs the resvg oracle (too bright), because:

- VeKTor renders gradient stops in linear light (`linearLightStops`), required
  by the paint-server tranche (issue #70 + follow-up). This is correct for
  gradient rendering.
- Mask luminance is evaluated in sRGB (the SVG §16.6.3 BT.709 coefficients
  apply to sRGB channel values, not linear-light values).
- A gradient rendered in linear light then evaluated for sRGB luminance
  produces higher-than-expected luminance values (linear-light values are
  brighter than their sRGB gamma-encoded equivalents near mid-tones).

**Solid and image mask content matches exactly** (no linearization involved).

No global fix reconciles gradient masks, solid masks, and the paint-server
linear-light requirement simultaneously — all three were measured:

- Linearize-then-luma (evaluate luminance in linear space): solid masks
  regress.
- Bypass `linearLightStops` for mask content: breaks 57 gradient fixtures
  in the paint-server tranche.
- Accept the current behavior: solid/alpha/image masks are correct; gradient
  luminance masks are slightly too bright.

19 of 39 `masking/mask` fixtures graduated to passing. The gradient-luminance
fixtures and a handful of deeper sub-cases stay `skip` in `expected.toml`
with explicit reason comments:
- Gradient-luminance brightness gap (this limitation).
- `color-interpolation-filters: linearRGB` on mask content is unimplemented.
- Recursive-on-child mask application is undefined behavior in the test oracle.

## Consequences

- **`<mask>` is supported** for luminance and alpha modes, both units, all
  region defaults, and the cycle guard.
- **Gradient-luminance fidelity gap** is tracked as issue #229. A true fix
  requires a consistent linear working space for both gradient rendering and
  mask luminance evaluation, which conflicts with the current paint-server
  tranche.
- **Android performance**: the two-pass CPU bitmap path is functionally
  correct but slower than ideal. A `RenderNode` path is deferred.
- **Conformance suite**: 19/39 `masking/mask` fixtures pass; the remaining
  20 skip for the reasons documented above.


## Addendum (2026-07-03) — the #229 gradient-luminance fix, as landed (F6)

The C9 disposition deferred gradient-content luminance masks: solid/image
mask content matched the oracle exactly, but gradients with partial alpha
rendered ~5–10 SSIM too bright because the mask buffer held VeKTor's
LINEAR-LIGHT gradient ramp (`linearLightStops`, which the 57 paint-server
floors require) while `ColorFilter.luma` reads the buffer as sRGB — the
oracle interpolates mask gradients in plain sRGB.

The landed fix is narrower than the "linear working-space offscreen"
sketched in #229, and measured better: **mask CONTENT draws its gradients
with plain UNPREMULTIPLIED sRGB interpolation** (`srgbUnpremulStops`, an
oversampled unpremul-sRGB ramp — the oversampling is still required
because Skia lerps stops premultiplied, which is what collapsed the naive
raw-stops attempt to ~40). A `srgbGradients` flag threads from `withMask`
(luminance masks only) through the node-draw dispatch to `gradientBrush`;
on-screen paint keeps `linearLightStops` untouched.

Outcome: the 14 deferred gradient-mask fixtures graduate at live
99.65–99.99 (`simple-case` 89.7 → 99.97); zero movement across the
paint-server tranche and the solid/image mask floors — the hard gate the
issue set. Remaining skips are unrelated structural gaps (mask-on-self,
region-under-rotation, `color-interpolation=linearRGB` on the mask
element) with corrected reasons in `expected.toml`.

## Amendment (2026-12-24) — the element's box and percentages

The decisions above are kept as written. This changes one part of decision 2, the
default region in user space, and adds what the box and the percentages are:

- **Without `x`, `y`, `width` or `height`, a `userSpaceOnUse` region starts at
  `−10%` and is `120%` large, both of the viewport's size**, the same as if the
  values were written out. It is measured from the origin of the user space, not
  from the corner of the `viewBox`: with `viewBox="-100 -100 200 200"` it runs
  from −20 to 220. Decision 2 takes the masked element's box for both
  `maskUnits` modes. SVG 1.1 §14.4 says that an absent attribute has the effect of
  `−10%` or `120%`, and in user space a percentage is a share of the viewport. The
  box also cut off what an element draws outside it, such as markers and the spread
  of a filter. The reference pictures decision 2 followed show the same thing
  either way: what they mask and what the mask holds stay inside both regions.
  `objectBoundingBox` keeps the outset of the box.
- **The box of a masked element is the bounding box of decision 2**, taken before
  anything is added to it: the box of a shape includes its stroke, but neither its
  markers nor the spread of its filter.
- **A percentage in `maskUnits=userSpaceOnUse` measures the viewport the
  `<mask>` stands in**: the `viewBox` size of the nearest nested `<svg>` around
  it, else that `<svg>`'s own size, else the root `viewBox`, else the root's
  absolute `width` and `height`. The masked element's box is the last resort,
  for a document with none of these. `<pattern>` with
  `patternUnits=userSpaceOnUse` uses the same lookup.
- **Where the box is the last resort, a percentage position of the mask counts from
  its corner**, so a region written out as `−10%` and `120%` is the default one. A
  position given as a number counts from the origin, so
  `x="0" y="0" width="100%" height="100%"` still misses an element that stands
  elsewhere in such a document.
- **The model keeps the percentage.** It is resolved at projection, so writing a
  document gives back the authored text, and an edit of a `viewBox`, of
  `maskUnits` or of the mask's place in the tree takes effect. The hash of the
  definitions that keys the projection cache covers the measured viewports.
- **A `<symbol>` around the definition does not count** as a viewport. Chrome
  and resvg measure the one outside it. Counting it would also make the result
  depend on the order of `<symbol>` and `<use>`, because the id then names both
  the original and its expanded copy.

**Known limitation.** The viewport is the one around the `<mask>`, not around
the masked element. A mask defined outside a nested `<svg>` and used inside it
measures the outer viewport, where the specification asks for the viewport in
force at the masked element. Patterns have the same limit.

## Amendment (2026-12-25) — geometry box without stroke

The masked element's box is its geometry box, without stroke, markers or filter
spread. This corrects the shape-box statement in the preceding amendment.

## Amendment (2026-12-25) — one group for an element's effects

Decision 3 nests two containers around a shape, `mask( filter( raw ) )`, with the clip and
the blend mode inside the filter. A filter then blurred the clip's edge or painted beyond it,
and the blend mode had no backdrop. The projection now makes one container, the same as for a
`<g>`. It carries filter, opacity, mask, blend mode and clip, and the renderer applies them in
that order. The order of filter and mask from decision 3 stays. The blend mode of a masked
container goes around the mask, whose layer has no backdrop either.

## Amendment (2026-12-27) — no gradient path for masks

[ADR-0036](0036-gradients-mix-encoded-srgb.md) makes every gradient mix encoded
sRGB values. `linearLightStops`, `srgbUnpremulStops` and the `srgbGradients` flag
that the known limitation and the addendum above describe are gone from the
renderer, and mask content is drawn like everything else.
