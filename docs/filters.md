# Filter support — primitive × platform

The filter stage is the one place where VeKTor runs **two genuinely different
backends** behind a single `expect/actual` seam
(`vektor-render/src/commonMain/.../RenderWithEffect.kt`):

| Backend | Source | Mechanism |
|---|---|---|
| **Skiko** — JVM, iOS, JS, Wasm | `skikoMain/RenderWithEffect.skiko.kt` (+ `skikoMain/FilterNodeLowering.skiko.kt`, the per-node `RenderEffectSpec` → `ImageFilter` lowering) | lowers the whole `FilterGraphSpec` to a composed Skia `ImageFilter` graph inside one `saveLayer` |
| **Android** | `androidMain/RenderWithEffect.android.kt` + `commonMain/AndroidEffectPlan.kt` | records children into a `RenderNode` (API ≥ 31, hardware canvas) or an offscreen `Bitmap`, then attaches a single `android.graphics.RenderEffect` |

Skiko is the graded reference: the resvg / Chromium oracles
([docs/testing-map.md](testing-map.md)) only score the JVM path. **Android drift
is invisible to those suites**, which is exactly why it is written down here.

## The table

Status values: **exact** = the primitive is applied per spec (modulo the global
deviations below); **degraded** = applied, but approximated; **no-op** = the
primitive is silently skipped and the element draws *unfiltered*.

| Primitive | Skiko (JVM/iOS/JS/Wasm) | Android | Android gap tracked by |
|---|---|---|---|
| `feGaussianBlur` | exact | **degraded** — `RenderEffect.createBlurEffect` (API ≥ 31, hardware canvas) or a CPU stack-blur approximation | — |
| `feDropShadow` | exact | **degraded** — composed offset+tint+blend `RenderEffect`, or a `BlurMaskFilter` silhouette on the fallback tier | — |
| `feFlood` | exact | **degraded** — fills the *filter region* rect; an authored primitive subregion is not applied | — |
| `feColorMatrix` | exact | exact on API ≥ 31 (`createColorFilterEffect`); **no-op below API 31** | [#197](https://github.com/ParsleyJ/vektor-svg/issues/197) |
| `feComponentTransfer` | exact | **no-op** | [#198](https://github.com/ParsleyJ/vektor-svg/issues/198) |
| `feOffset` | exact | **no-op** | [#199](https://github.com/ParsleyJ/vektor-svg/issues/199) |
| `feMorphology` | exact | **no-op** (a radius ≤ 0 is the spec's own pass-through on both platforms, not a gap) | [#203](https://github.com/ParsleyJ/vektor-svg/issues/203) |
| `feConvolveMatrix` | exact (see the `bias` deviation below) | **no-op** | [#204](https://github.com/ParsleyJ/vektor-svg/issues/204) |
| `feBlend` | exact | **no-op** | [#207](https://github.com/ParsleyJ/vektor-svg/issues/207) |
| `feComposite` | exact (Porter-Duff + arithmetic) | **no-op** | [#208](https://github.com/ParsleyJ/vektor-svg/issues/208) |
| `feMerge` | exact | **no-op** | [#209](https://github.com/ParsleyJ/vektor-svg/issues/209) |
| `feDisplacementMap` | exact | **no-op** | [#211](https://github.com/ParsleyJ/vektor-svg/issues/211) |
| `feDiffuseLighting` / `feSpecularLighting` | exact (distant/point/spot) | **no-op** | [#212](https://github.com/ParsleyJ/vektor-svg/issues/212) |
| `feTurbulence` | exact | **no-op** | [#213](https://github.com/ParsleyJ/vektor-svg/issues/213) |
| `feImage` (raster and `href="#id"` fragment) | exact | **no-op** | [#214](https://github.com/ParsleyJ/vektor-svg/issues/214) |
| `feTile` | exact | **no-op** | [#215](https://github.com/ParsleyJ/vektor-svg/issues/215) |

Primitives outside this list are dropped at **parse** time with an Info issue —
they never reach either backend.

## Two whole-graph Android gaps

Beyond the per-primitive rows, two properties of the graph itself degrade:

1. **Only the final node is applied.** Android collapses an `in`/`result` chain
   to its last primitive; every earlier node is skipped. A two-node
   `feGaussianBlur → feOffset` renders as neither blur nor offset (the offset is
   a no-op stub *and* the blur was collapsed away).
2. **`color-interpolation-filters` is ignored.** The skiko path brackets
   colour-mixing nodes with sRGB↔linearRGB transfer LUTs
   ([ADR-0018](adr/0018-filter-graph-model-and-color-interpolation.md));
   Android computes in sRGB regardless.

One rule is *shared*, and is therefore **not** a gap: an in-error
`feConvolveMatrix` anywhere in the graph (SVG §15.18) suppresses the whole
element — transparent on both platforms.

## How the runtime tells you

Since [#294](https://github.com/ParsleyJ/vektor-svg/issues/294) the degradation
is no longer silent. At **prepare/projection time** — `prepareSvg`,
`prepareSvgUnloaded`, `rasterize`, i.e. once per document, never per frame — the
Android build reports one `SvgIssue(Severity.Warning, …)` per distinct dropped
primitive through the caller's `onIssue`:

```
filter primitive feTurbulence is not supported by the Android effect backend
on this device; affected elements render without it
```

Observe them with `rememberSvgIssues()` in Compose, or via
`RasterizeResult.issues` headlessly. The decision table behind those warnings is
`commonMain/AndroidEffectGaps.kt` — pure, commonly tested
(`AndroidEffectGapsTest`), and mirroring `RenderWithEffect.android.kt` arm for
arm. **When you close one of the issues above, delete its arm there in the same
change** and update the row in this table; the reporting shrinks automatically.

The Skiko `actual` of that seam is an intentional no-op — nothing is dropped, so
nothing is reported (`EffectDegradationSkikoTest` pins it).

## Deviations that apply to *both* backends

These are documented limitations of the model, not platform drift:

- **Anisotropic blur**: `stdDeviation="sx sy"` uses the first value only.
- **`feConvolveMatrix` `bias`** is applied on a premultiplied surface by Skia;
  SVG defines it on unpremultiplied values — a permanent, deliberate deviation
  ([ADR-0021](adr/0021-feconvolvematrix-bias-premultiplied-wontfix.md)).
- **`primitiveUnits="objectBoundingBox"`** is not applied to `feOffset`,
  `feMorphology`, or `feConvolveMatrix`; `kernelUnitLength` is ignored.
- **`BackgroundImage` / `BackgroundAlpha`** inputs are removed from the spec and
  fall back to the default input
  ([ADR-0017](adr/0017-enable-background-wontfix.md)).
- Filters do not apply to `<clipPath>` children, and `filter` does not inherit.

The canonical, always-current version of this list is the KDoc on
`RenderEffectSpec` in `vektor-core`.

## Where to look when a filter bug lands

| Symptom | Start here |
|---|---|
| Wrong pixels on JVM/iOS/web | `skikoMain/FilterNodeLowering.skiko.kt` (the per-primitive `ImageFilter` lowering), then `skikoMain/RenderWithEffect.skiko.kt` (the `saveLayer` composition) |
| Wrong pixels only on Android | this table, then `androidMain/RenderWithEffect.android.kt` |
| Wrong graph *shape* (inputs, subregions, region) on every platform | `vektor-core/.../projection/internal/FilterGraphBuilder.kt` (graph wiring), `FilterRegion.kt` (region/subregion), `FilterPrimitiveLowering.kt` (primitive → spec), all entered from `FilterProjection.kt` |
| A primitive vanishing before render | the parser (`Filter*Handlers.kt`) — unsupported primitives drop there |
