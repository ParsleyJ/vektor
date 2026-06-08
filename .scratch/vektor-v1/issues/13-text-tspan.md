# 13 — `<text>` + `<tspan>` + TextMeasurer

Status: ready-for-human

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
