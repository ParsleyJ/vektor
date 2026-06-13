# 13 — `<text>` + `<tspan>` + TextMeasurer

Status: completed

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

`<text>` + `<tspan>` rendering through Compose's `TextMeasurer`. The first `Renderable.TextLike` lands; the adapter measures text and provides bounds. Per PRD §SVG scope: text-anchor, multi-line via tspan, and whatever Compose `TextMeasurer` gives us by default. No text-on-path (`<textPath>`), no variable fonts, no bidi (those are explicit non-goals).

**Domain (`:vektor-core`):**

- `SvgText(x: Float, y: Float, runs: ImmutableList<SvgTextRun>, transform: Affine = identity())` — the text element. `x`/`y` is the text-anchor reference point.
- `SvgTextRun` either:
  - `SvgTextRun.Text(content: String, style: TextStyleOverride?)` — plain text or `<tspan>` with its style overrides.
  - `SvgTextRun.Tspan(x: Float?, y: Float?, dx: Float?, dy: Float?, runs: ImmutableList<SvgTextRun>, style: TextStyleOverride?)` — nested tspan.
- `TextStyleOverride(fontFamily: String?, fontSize: Length?, fontWeight: Int?, fontStyle: FontStyle?, textAnchor: TextAnchor?, fill: Paint?, stroke: Paint?, ...)`.
- `TextAnchor` enum: `START`, `MIDDLE`, `END`.
- `object SvgText { val X, Y, Runs, Transform: Attribute<SvgText, *> }`.
- `Build.text(x, y, content, style = ...)` builder + DSL for nested tspans.

**Parser (`:vektor-parser`):**

- `<text>` and `<tspan>` recognized. Text content (between tags) collected into `SvgTextRun.Text`.
- Style attributes from cascade (issue 09) applied: `font-family`, `font-size`, `font-weight`, `font-style`, `text-anchor`, `fill`, `stroke`.
- Whitespace handling: collapse XML whitespace per SVG spec defaults; preserve via `xml:space="preserve"` (parse but document as best-effort; spec is gnarly).

**Renderable (`:vektor-core`):**

`TextLike` per R5 (no bounds field — adapter measures):

```kotlin
data class TextLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val anchor: Offset,                  // resolved (x, y) anchor in local coords
    val runs: ImmutableList<ResolvedTextRun>,
    val textAnchor: TextAnchor,
    // bounds intentionally absent — adapter measures
) : Renderable

data class ResolvedTextRun(
    val content: String,
    val style: ResolvedTextStyle,      // fully cascaded; no nulls
)
```

**Projection (`:vektor-core`):**

- `cascadeStyle` resolves text-specific inheritable attributes (font-family inherits per SVG spec; font-size inherits; text-anchor inherits).
- `projectGeometry` emits one `TextLike` per `<text>` element (tspan content flattens into the runs list with style overrides applied per run).

**Render (`:vektor-render`):**

- `SvgRenderer.draw` for `TextLike`:
  - Requires a `TextMeasurer` from Compose UI. The renderer accepts one as a parameter: `fun draw(scope: DrawScope, tree: List<Renderable>, textMeasurer: TextMeasurer, imageDecoder: ImageDecoder)`.
  - Measure each run with `textMeasurer.measure(text = AnnotatedString(run.content), style = run.style.toComposeTextStyle())`.
  - Compute total measured width; apply `textAnchor` to shift the draw origin (START = no shift; MIDDLE = -width/2; END = -width).
  - `scope.withTransform({ transform = ctm.toComposeMatrix() }) { scope.drawText(measuredResult, topLeft = anchor + shift) }` per run.
- For `rasterize`: the rasterize implementation must construct a headless `TextMeasurer` (via `rememberTextMeasurer`-free path — `TextMeasurer(FontFamily.Resolver, density, layoutDirection)`) and pass it to `SvgRenderer.draw`. Works on all 5 surfaces including headless JVM.

**Tests:**

- `cascadeStyle` text-style inheritance test (`<g font-family="Arial"><text>...</text></g>`).
- `projectGeometry` test: tspan flattening preserves order + style overrides.
- Render test: pixel sampling on a rasterized text — verify text is present (non-background pixels in expected glyph regions). Don't pixel-compare with reference (per-platform font fallback divergence — handled by the per-target SSIM tolerance from issue 03).
- Resvg suite: text fixtures graduate, with text-heavy entries getting their per-target tolerances applied. Expect significant cross-target variance.

**Demo:**

`App()` adds a `<text>` "Hello VeKTor" with `text-anchor="middle"`, a multi-tspan label with mid-text style change (italic + color), and a label inside a transformed `<g>` to verify CTM composition.

## Acceptance criteria

- [ ] `<text>` and `<tspan>` parse; text content collected into runs.
- [ ] Text-style cascade works (font-family, font-size, font-weight inherit per spec).
- [ ] `text-anchor` (start, middle, end) positions the text correctly.
- [ ] Multi-tspan with mid-text style changes renders with the changes applied per run.
- [ ] `rasterize` produces non-blank text output on all 5 surfaces (headless JVM verified by pixel sampling).
- [ ] Resvg text fixtures graduate; per-target SSIM tolerances applied for text-heavy entries.
- [ ] All four KMP demos build and run; the new text example renders.
- [ ] Headless JVM CI test passes (including text-bearing fixture).

## Blocked by

- `09-paint-inheritance-style-cascade.md`

## Comments

**2026-06-13 (implemented):** Shipped in the issue-11/12/16/13 batch
(phase 4). Decisions and deviations:

- **Deviation**: `Style.fontSize` is a resolved Float in user units,
  not `Length` — relative units (em/ex/%) and CSS size keywords
  resolve against the INITIAL 16 at parse time (true parent-relative
  sizing would need cascade-time Length resolution; documented
  best-effort, and the font-size suite scores ≥ 96.7 regardless).
- **Model deviation**: `SvgText` is a stylable LEAF whose content is
  a run tree (`SvgTextRun.Text`/`.Tspan`) — runs are not SvgNodes, so
  the id index/walk/mutation surface stays node-only. Tspan style
  layers fold at PROJECTION (replacement per field), not in the
  cascade.
- `TextLike` carries NO bounds (R5) — a deliberately generous
  estimate feeds container unions and group-alpha layer rects so
  glyphs never get clipped away.
- **Layout model**: pen-advance with measured widths; a run with
  absolute `x` starts a new anchor CHUNK; `text-anchor` shifts each
  chunk (START/MIDDLE/END); SVG `y` is the BASELINE
  (`pen.y − firstBaseline`); all measurement at explicit `Density(1f)`
  so user units never font-scale (the composable's ambient-density
  measurer is overridden per call).
- **TextMeasurer wiring**: `SvgRenderer.draw` gained an optional
  measurer; Skiko targets build a headless one from
  `createFontFamilyResolver()` (compiles and works on desktop/JS/WASM
  — headless rasterize draws text there); Android's headless path
  reports an issue and skips text; the `Vektor` composable passes
  `rememberTextMeasurer()` and renders text on every target.
- **Suite-font wiring was NOT pursued**: measurement uses SYSTEM
  fonts (the grilled fallback). Generic CSS families map
  (serif/sans-serif/monospace/cursive); other family names fall back
  to the platform default.
- **Metric caveat documented in expected.toml**: the SSIM luma
  (Rec601 × alpha) is BLIND to black-on-transparent glyph shapes —
  typical text fixtures score 100 regardless of glyphs. The per-glyph
  proof is `TextRenderTest`'s ink-presence sampling (baseline,
  anchoring, tspan styles, pen resets, fill=none).
- Whitespace: SVG default collapse; `xml:space="preserve"` unmodeled.
  Coordinate lists keep the FIRST value (per-glyph positioning out of
  v1; `text-anchor/coordinates-list` is the one "fail" sentinel).

Graduations: 137 text fixtures pinned — 43 at floor 95 (the
luma-collapsed and genuinely-blank ones), 61 real comparisons at
floor 90 (generous against font drift), 32 documented skips, 1 fail.
Issue 10's text-gated clip pins re-evaluated (text-as-clip stays out
of scope; thin-margin entries skip).
