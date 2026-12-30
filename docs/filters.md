# Filter support — primitive × platform

The filter stage is the one place where VeKTor runs **two genuinely different
backends** behind a single `expect/actual` seam
(`vektor-render/src/commonMain/.../render/internal/outbound/RenderWithEffect.kt`).
Both backends triage the graph the same way first (`render/internal/domain/EffectTriage.kt`:
an empty graph draws unfiltered, an in-error `feConvolveMatrix` suppresses the element):

| Backend | Source | Mechanism |
|---|---|---|
| **Skiko** — JVM, iOS, JS, Wasm | `skikoMain/.../outbound/RenderWithEffect.skiko.kt` (+ `skikoMain/.../outbound/FilterNodeLowering.skiko.kt`, the per-node `RenderEffectSpec` → `ImageFilter` lowering) | lowers the whole `FilterGraphSpec` to a composed Skia `ImageFilter` graph inside one `saveLayer` |
| **Android** | `androidMain/.../outbound/RenderWithEffect.android.kt` + `commonMain/.../render/internal/domain/AndroidEffectPlan.kt` | records children into a `RenderNode` (API ≥ 31, hardware canvas) or an offscreen `Bitmap`, then attaches a single `android.graphics.RenderEffect` |

Skiko is the graded reference: the resvg / Chromium oracles
([docs/testing-map.md](testing-map.md)) only score the JVM path. **Android drift
is invisible to those suites**, which is exactly why it is written down here.

## The table

Status values: **exact** = the primitive is applied per spec (modulo the global
deviations below); **degraded** = applied, but approximated; **no-op** = the
primitive is silently skipped and the element draws *unfiltered*.

| Primitive | Skiko (JVM/iOS/JS/Wasm) | Android |
|---|---|---|
| `feGaussianBlur` | exact | **degraded** — `RenderEffect.createBlurEffect` (API ≥ 31, hardware canvas) or three box blurs on the CPU, both close to a Gaussian |
| `feDropShadow` | exact | **degraded** — composed offset+tint+blend `RenderEffect`, or the same blur as above on the CPU |
| `feFlood` | exact | exact, up to the edges of its box (see below) |
| `feColorMatrix` | exact | exact |
| `feComponentTransfer` | exact | **no-op** |
| `feOffset` | exact | **no-op** |
| `feMorphology` | exact | **no-op** (a radius ≤ 0 is the spec's own pass-through on both platforms, not a gap) |
| `feConvolveMatrix` | exact (see the `bias` deviation below) | **no-op** |
| `feBlend` | exact | **no-op** |
| `feComposite` | exact (Porter-Duff + arithmetic) | **no-op** |
| `feMerge` | exact | **no-op** |
| `feDisplacementMap` | exact | **no-op** |
| `feDiffuseLighting` / `feSpecularLighting` | exact (distant/point/spot) | **no-op** |
| `feTurbulence` | exact | **no-op** |
| `feImage` (raster and `href="#id"` fragment) | exact | **no-op** |
| `feTile` | exact | **no-op** |

Primitives outside this list are dropped at **parse** time with an Info issue —
they never reach either backend.

## Working colour space

Skiko honours `color-interpolation-filters` on the filter and on individual
primitives. Set it with a presentation attribute, inline `style`, or a
stylesheet rule. The property inherits from the filter's definition site
(for example, through `<svg>`, `<g>` and `<defs>`). Use `sRGB` or `linearRGB`;
`auto` and the initial value are `linearRGB`, and `inherit` uses the parent's
value. Unrecognized values are reported and ignored. CSS filter functions
always use sRGB.

Skiko exchanges sRGB pixels between nodes and converts where a node needs
linearRGB. This uses 8-bit transfer tables, so repeated conversions can round
channel values.

## Whole-graph Android gaps

Beyond the per-primitive rows, these properties of the graph itself degrade:

1. **Only the final node is applied.** Android collapses an `in`/`result` chain
   to its last primitive; every earlier node is skipped. A two-node
   `feGaussianBlur → feOffset` renders as neither blur nor offset (the offset is
   a no-op stub *and* the blur was collapsed away).
2. **`color-interpolation-filters` is ignored.** The skiko path brackets
   colour-mixing nodes with sRGB↔linearRGB transfer LUTs
   ([ADR-0018](adr/0018-filter-graph-model-and-color-interpolation.md));
   Android computes in sRGB regardless. The default is `linearRGB`, so nearly every
   `feColorMatrix`, and the soft edge of a blur between two colours, has other
   colours than on skiko unless the file says `sRGB`. No issue reports this.
3. **The edges of a primitive's box are hard.** Android clips to `x`, `y`, `width`
   and `height` without anti-aliasing, so a box that does not fall on whole pixels
   (or is turned) has stepped edges, where skiko draws soft ones.
4. **A blur or shadow of more than 8 million pixels, or 4,096 along one side, is cut to the
   visible part**, and drawn at a lower resolution if that part is still too large
   (`EFFECT_LAYER_MAX_PIXELS`, `EFFECT_LAYER_MAX_EDGE_PX`).
   On a hardware canvas the visible part ends at the edge of the composable, also when
   the composable does not clip. Skia cuts its own layers and has no such limit.

One rule is *shared*, and is therefore **not** a gap: an in-error
`feConvolveMatrix` anywhere in the graph (SVG §15.13) suppresses the whole
element — transparent on both platforms.

## How the runtime tells you

A dropped primitive is not silent. At **prepare/projection time** — `prepareSvg`,
`prepareSvgUnloaded`, `rasterize`, i.e. once per document, never per frame — the
Android build reports one `SvgIssue(Severity.Warning, …)` per distinct dropped
primitive through the caller's `onIssue`:

```
filter primitive feTurbulence is not supported by the Android effect backend
on this device; affected elements render without it
```

Observe them with `rememberSvgIssues()` in Compose, or via
`RasterizeResult.issues` headlessly. The decision table behind those warnings is
`render/internal/domain/AndroidEffectGaps.kt` — pure, commonly tested
(`AndroidEffectGapsTest`), and mirroring `RenderWithEffect.android.kt` arm for
arm. **When you implement one of the gaps above, delete its arm there in the same
change** and update the row in this table; the reporting shrinks automatically.

The Skiko `actual` of that seam is an intentional no-op — nothing is dropped, so
nothing is reported (`EffectDegradationSkikoTest` pins it).

## Deviations that apply to *both* backends

These are documented limitations of the model, not platform drift:

- **Anisotropic blur**: `stdDeviation="sx sy"` uses the first value only.
- **`feConvolveMatrix` `bias`** is applied on a premultiplied surface by Skia;
  SVG defines it on unpremultiplied values — a permanent, deliberate deviation
  ([ADR-0021](adr/0021-feconvolvematrix-bias-premultiplied-wontfix.md)).
- **`feConvolveMatrix` with a kernel of more than 256 numbers** (larger than 16 × 16) changes nothing and gives a
  warning: Skia refuses it.
- **`primitiveUnits="objectBoundingBox"`** is not applied to `feConvolveMatrix`;
  `kernelUnitLength` is ignored.
- **`BackgroundImage` / `BackgroundAlpha`** inputs are removed from the spec and
  fall back to the default input
  ([ADR-0017](adr/0017-enable-background-wontfix.md)).
- **`feImage` with `href="#id"`** draws the element at a lower resolution when its
  region needs more than 8 million pixels, or more than 4,096 along one side.
- Filters do not apply to `<clipPath>` children, and `filter` does not inherit.

The canonical, always-current version of this list is the KDoc on
`RenderEffectSpec` in `vektor-core`.

## Where to look when a filter bug lands

| Symptom | Start here |
|---|---|
| Wrong pixels on JVM/iOS/web | `skikoMain/.../outbound/FilterNodeLowering.skiko.kt` (the per-primitive `ImageFilter` lowering), then `skikoMain/.../outbound/RenderWithEffect.skiko.kt` (the `saveLayer` composition) |
| Wrong pixels only on Android | this table, then `androidMain/.../outbound/RenderWithEffect.android.kt` |
| Wrong graph *shape* (inputs, subregions, region) on every platform | `vektor-core/.../projection/internal/domain/FilterGraphBuilder.kt` (graph wiring), `FilterRegion.kt` (region/subregion), `FilterPrimitiveLowering.kt` (primitive → spec), all entered from `FilterProjection.kt` |
| A primitive vanishing before render | the parser (`Filter*Handlers.kt`) — unsupported primitives drop there |
