# ADR-0009 — `mix-blend-mode` and `isolation` compositing

- Status: Accepted (2026-06-26)
- Deciders: ParsleyJ

## Context

SVG/CSS `mix-blend-mode` (CSS Compositing Level 1 §8) lets an element choose
one of 16 blending operators for how it composites against the backdrop already
painted beneath it. `isolation` (CSS Compositing Level 1 §3.6) controls whether
a group element forms a fresh, isolated compositing group — confining its
descendants' blending to the group instead of reaching the outer backdrop.

Before PAI-7 (issue #181), `ComposeCanvasRenderer` opened an offscreen
`saveLayer` only when a node's `opacity < 1`. Neither `mix-blend-mode` nor
`isolation` was modelled, parsed, or rendered; every element composited with
plain source-over.

Three decisions were required:

1. **How to model the two properties** in the style and projection layers.
2. **How to parse them** given that both are CSS-only — they have no
   presentation-attribute form in SVG2.
3. **How to render them** via Compose's `saveLayer` + `BlendMode` APIs, and
   which Compose `BlendMode` constant maps to CSS `multiply`.

## Decision 1 — `enum class BlendMode` and `enum class Isolation`

Introduce `enum class BlendMode` (16 members: `Normal`, `Multiply`, `Screen`,
`Overlay`, `Darken`, `Lighten`, `ColorDodge`, `ColorBurn`, `HardLight`,
`SoftLight`, `Difference`, `Exclusion`, `Hue`, `Saturation`, `Color`,
`Luminosity`) and `enum class Isolation { AUTO, ISOLATE }`.

Enums are chosen for both types — not sealed interfaces — because neither
property has payload beyond its keyword. This follows the `FontStyle` /
`PaintOrderSlot` / `Visibility` precedent: sealed sums carry data, enums label
distinct states.

Both properties are **NOT inherited**: only the element's own authored value
applies; parent values never propagate through the cascade. This follows the
`BaselineShift` / `transformOrigin` own-only precedent in `InheritingCascadeStyle`.

Both properties are **NOT seeded in `Style.INITIAL`**: their `Style` fields are
`null` (unset), and the resolved default (`BlendMode.Normal` / `Isolation.AUTO`)
is applied at the `ResolvedStyle` boundary via `?: SvgInitialValues.*`. This
preserves the copy-on-write node-identity invariant that `CascadeStyleTest`
guards with `assertSame`: the overwhelming majority of nodes never set these
properties and must not carry extra object allocations.

`PathLike` and `Container` each grow a `blendMode: BlendMode = BlendMode.Normal`
parameter. `Container` additionally gains `isolated: Boolean = false` (derived
at projection time from `isolation == Isolation.ISOLATE`). Both default to the
initial value so all pre-existing call sites (`copy`, `withCtm`, construction)
remain source-compatible.

## Decision 2 — CSS-only parser surface via `cssOnly` handler flag

Both `mix-blend-mode` and `isolation` are **pure CSS properties** in SVG2 — a
bare presentation attribute (`mix-blend-mode="multiply"`) must be ignored. The
resvg test suite includes `as-property` fixtures that validate exactly this:
the attribute form must produce no effect.

The existing `StyleAttributeReader` architecture dispatches each property via a
`StyleDeclHandler`. A new `cssOnly: Boolean = false` field is added to
`StyleDeclHandler`. `readPresentationOnly()` (the presentation-attribute sweep)
skips any handler where `cssOnly == true`, while the by-name lookup
(`styleHandlersByName`) still contains these handlers so the `style=""`/CSS
cascade path applies them normally.

Both coercers (`parseSvgMixBlendMode`, `parseSvgIsolation`) are registered with
`cssOnly = true` immediately after `baseline-shift` in the handler list.

## Decision 3 — Generalized compositing layer and BlendMode→Compose mapping

### `withCompositingLayer` replaces `withGroupAlpha` for paths and groups

The existing `withGroupAlpha(opacity, bounds)` helper opened a `saveLayer` only
for `opacity < 1`. It is generalized to `withCompositingLayer(opacity, bounds,
blendMode, isolated)`, which opens a layer when **any** of:
- `opacity < 1f` (group-compositing alpha)
- `blendMode != BlendMode.Normal` (non-standard compositing operator)
- `isolated == true` (explicit `isolation: isolate`)

The layer's `ComposePaint` carries both `alpha` and the mapped `ComposeBlendMode`.
The no-layer fast path (opacity ≥ 1, Normal, !isolated) is byte-identical to the
pre-PAI-7 behaviour; all pre-existing fixtures continue to pass at their prior
floors.

`withGroupAlpha` is retained for `drawImage`: raster images have no
`mix-blend-mode` in the projection model and the opacity-only helper remains
correct there.

`withGroupLayer` (the filter-capable group path) is updated to delegate to
`withCompositingLayer` when `effect == null`, and passes `blendMode` /
`isolated` through. The `effect != null` path continues to route through
`renderWithEffect` (opacity only — blend on a filtered group is a known
limitation; no fixture combines them).

### BlendMode→Compose mapping: `Multiply` → `ComposeBlendMode.Multiply`, NOT `Modulate`

`BlendMode.toComposeBlendMode()` maps all 16 CSS keywords exhaustively (no
`else` branch) to Compose `BlendMode` constants. The critical mapping is:

- `BlendMode.Multiply` → `ComposeBlendMode.Multiply` (Skia `kMultiply`)

An earlier probe mapped `Multiply` to `ComposeBlendMode.Modulate`. Empirical
fixture comparison against the resvg `multiply.svg` reference showed:
- `ComposeBlendMode.Multiply` → **99.95 SSIM** (passes at floor 94)
- `ComposeBlendMode.Modulate` → **55.83 SSIM** (catastrophic failure)

`Modulate` is a Skia-specific operator that multiplies all four channels
including alpha — fundamentally different from the W3C CSS `multiply` blend. The
correct mapping is `ComposeBlendMode.Multiply`.

Other notable mappings: `HardLight` → `ComposeBlendMode.Hardlight` (lowercase
'l'), `SoftLight` → `ComposeBlendMode.Softlight` (lowercase 'l'), `Normal` →
`ComposeBlendMode.SrcOver` (plain alpha compositing).

## Consequences

- **22 `painting/mix-blend-mode` and `painting/isolation` resvg fixtures
  graduate at SSIM floors 94–98.**
- **Presentation-attribute form is correctly ignored.** `as-property` fixtures
  that use a bare `mix-blend-mode="..."` attribute produce no blending effect.
- **Non-separable HSL modes** (`hue`, `saturation`, `color`, `luminosity`) pass
  at their floors but may carry minor cross-backend divergence between Skiko
  (jvm/ios) and Android `RenderNode`; the separable modes are portable.
- **Known limitation: blend on a filtered group.** The `effect != null` path passes
  through opacity only; no fixture combines `filter` + `mix-blend-mode` on the
  same group.
- **`CascadeStyleTest` `assertSame` invariant is preserved.** Neither property
  is seeded in `Style.INITIAL`; unset nodes stay `null` through the cascade.

## Amendment — 2026-12-24

The known limitation above, a filtered group that ignores its `mix-blend-mode`, is
lifted. When a group has both, `withGroupLayer` draws the filtered result into one more
layer, which is composited with the group's opacity and blend mode. The effect inside it
runs at full opacity, so the group's opacity applies once.

- The layer is limited by the clip only, not by the group's box: a filter that paints
  transparent black reaches beyond that box.
- A filtered group with `mix-blend-mode: normal` takes the same path as before and gets no
  layer more.
- An element's own effects work like those of a group. A shape, a text or an image with a
  filter or a mask is projected to one group that carries its filter, mask, opacity, clip
  and blend mode. Before, the clip and the blend mode stayed inside the filter.
- `mix-blend-mode` works on `<image>` and `<text>`, which decision 3 leaves out: with a
  blend mode they are projected to a group too. `withGroupAlpha` stays for an image's own
  opacity.
- The blend mode of a masked group goes around the mask: inside it the group is drawn into
  an empty layer, where there is nothing to blend with.
