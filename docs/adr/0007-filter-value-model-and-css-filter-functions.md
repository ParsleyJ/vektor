# ADR-0007 — `FilterValue` model and CSS filter-function desugaring

- Status: Accepted (2026-06-24)
- Deciders: ParsleyJ

## Context

Before FLT-8 (issue #206), `Style.filter` was typed `String?` and carried only
the bare fragment id from a `url(#id)` reference. ADR-0005 (clip-path value
model) explicitly recorded that `filter` deliberately stayed `String?` because
it only ever carried that one form and widening it would add complexity with no
benefit.

The CSS `filter` property also accepts an ordered list of **filter functions**
(`blur()`, `grayscale()`, `sepia()`, `saturate()`, `hue-rotate()`,
`brightness()`, `contrast()`, `invert()`, `opacity()`, `drop-shadow()`) that
have no `url(#id)` reference at all. These require structural representation
at both the style layer (to distinguish from a url reference) and the
projection layer (to produce a `RenderEffectSpec`). A bare `String?` can
represent neither: it cannot distinguish the two forms, and it cannot carry the
desugared `FilterPrimitive` list needed for the projection.

## Decision 1 — Widen `Style.filter: String?` to `FilterValue`

**This decision reverses the note in ADR-0005** that stated "`filter` stays
`String?` because it only ever carries a `url(#id)` reference": CSS filter
functions need an inline primitive list, so the field must be widened.

Introduce `sealed interface FilterValue` with two arms, mirroring the
`ClipPathValue` `Ref`/`Shape` precedent from ADR-0005:

- `Ref(id: String)` — the `url(#id)` form; preserves the observable
  behaviour of the old `String?` field exactly (the bare fragment id is still
  the only carried data).
- `Inline(primitives: ImmutableList<FilterPrimitive>)` — the CSS
  filter-function form; carries the desugared primitive list directly.

`Style.filter` becomes `FilterValue?`, where `null` encodes `none`/unset (the
SVG initial value). There is no non-null variant for "no filter"; `null` IS
the concrete initial value, consistent with `clipPath` and `fontFamily`.
`Style.INITIAL` leaves `filter` null by design.

`Inline` carries the desugared `ImmutableList<FilterPrimitive>` directly — it
does NOT wrap a synthetic `SvgFilter` element. Injecting a synthetic filter
into the document's `elementsById` index would mutate a shared data structure
at parse time; instead the projection consumes the `Inline` list the same way
it consumes a resolved `<filter>`'s primitive list (Decision 3 below).

## Decision 2 — Desugar CSS filter functions onto existing `FilterPrimitive`s

Each of the ten CSS filter functions lowers at parse time to an existing
`FilterPrimitive`, reusing all FLT-2..FLT-7 lowering math without introducing
new model types or render paths:

| CSS function              | `FilterPrimitive` arm      | Notes                                                                        |
|---------------------------|----------------------------|------------------------------------------------------------------------------|
| `blur(<length>)`          | `GaussianBlur`             | stdDeviation = resolved px; negative → 0; empty → 0.                        |
| `grayscale(<amount>)`     | `ColorMatrix(Matrix(...))`  | 20-float matrix (spec §14.4; sRGB luma 0.2126/0.7152/0.0722); clamped [0,1]. |
| `sepia(<amount>)`         | `ColorMatrix(Matrix(...))`  | 20-float matrix (spec §14.4); clamped [0,1].                                |
| `saturate(<amount>)`      | `ColorMatrix(Saturate(s))` | No clamp; over-saturation is valid per spec.                                 |
| `hue-rotate(<angle>)`     | `ColorMatrix(HueRotate(°))`| Angle units: deg, rad, grad, turn; bare number = degrees; empty → 0.        |
| `brightness(<amount>)`    | `ComponentTransfer`        | `Linear(slope=a, intercept=0)` on R/G/B; A = Identity.                      |
| `contrast(<amount>)`      | `ComponentTransfer`        | `Linear(slope=a, intercept=(1−a)/2)` on R/G/B; A = Identity.                |
| `invert(<amount>)`        | `ComponentTransfer`        | `Table([a, 1−a])` on R/G/B; clamped [0,1]; A = Identity.                   |
| `opacity(<amount>)`       | `ComponentTransfer`        | `Table([0, a])` on A; R/G/B = Identity; clamped [0,1].                      |
| `drop-shadow(<args>)`     | `DropShadow`               | Color token identified by `Color.parse`; may appear first or last.          |

**Grayscale and sepia matrix formulae** (CSS Filter Effects Level 1 §14.4,
using sRGB luma weights 0.2126 R / 0.7152 G / 0.0722 B). For amount `a`,
let `b = 1 − a`:

Grayscale:

```
R: [0.2126 + 0.7874·b,  0.7152 − 0.7152·b,  0.0722 − 0.0722·b,  0, 0]
G: [0.2126 − 0.2126·b,  0.7152 + 0.2848·b,  0.0722 − 0.0722·b,  0, 0]
B: [0.2126 − 0.2126·b,  0.7152 − 0.7152·b,  0.0722 + 0.9278·b,  0, 0]
A: [0, 0, 0, 1, 0]
```

Sepia:

```
R: [0.393 + 0.607·b,  0.769 − 0.769·b,  0.189 − 0.189·b,  0, 0]
G: [0.349 − 0.349·b,  0.686 + 0.314·b,  0.168 − 0.168·b,  0, 0]
B: [0.272 − 0.272·b,  0.534 − 0.534·b,  0.131 + 0.869·b,  0, 0]
A: [0, 0, 0, 1, 0]
```

`amount` values expressed as percentages are normalised to fractions at parse
time (`50%` → `0.5`). An unknown function name or malformed argument
invalidates the entire list (Decision 3).

## Decision 3 — Single-primitive render limitation

The CSS filter-function grammar allows an ordered **list** of functions
(e.g. `grayscale(50%) blur(4px)`). `parseCssFilterFunctions` parses the
entire list into an `ImmutableList<FilterPrimitive>`, making the full function
chain available in the model.

However, `FilterProjection.resolve` maps only the **first** primitive via
`firstOrNull` — the same `firstOrNull` used for the `url(#id)` path. The
multi-primitive DAG compositor (FLT-1, issue #196, chaining multiple
`RenderEffectSpec`s in a pixel pipeline) is deferred and out of v1 scope. Once
FLT-1 lands, the full list is already present in `FilterValue.Inline.primitives`
and no re-parse is required.

**Invalid-function-in-list rule:** if any function in the list is unrecognised
or has malformed arguments, `parseCssFilterFunctions` returns `null` and the
`filterProp` handler leaves `Style.filter` unset (null), matching resvg's
behaviour. The whole filter is discarded, not truncated.

**Mixed `url()` + function-list** forms (`url(#f) blur(2px)`) are out of v1
scope; the parser's `url(`-prefix branch handles one form and the function-list
branch handles the other — a value that starts with `url(` is always treated as
a `Ref`, never as a mixed list.

## Consequences

- **ADR-0005 note reversed:** `filter` no longer stays `String?`. Call sites
  that previously passed a bare `String` id now construct `FilterValue.Ref(id)`;
  the `urlRefProp` helper in `StyleAttributeReader` was superseded by the
  dedicated `filterProp` handler.
- **No new model types or render paths:** all ten CSS functions lower to
  `FilterPrimitive` variants already defined for FLT-2..FLT-7. The projection,
  LUT builders, and color-matrix expanders are completely unchanged.
- **Exhaustive dispatch:** because `FilterValue` is a sealed interface, every
  projection and cascade site branches exhaustively with `when` and no `else` —
  adding a new arm breaks all sites at compile time.
- **Known limitation — multi-function chains (FLT-1, deferred):**
  Only the first primitive of a CSS function chain renders in v1. Fixture pairs
  that exercise multi-function composition (`grayscale-and-opacity.svg`,
  `two-drop-shadow-function.svg`) remain deferred pending the FLT-1 DAG.
- **Known limitation — mixed `url()` + function (FLT-1, deferred):**
  Values such as `url(#f) blur(2px)` are not composited; the `url(`-prefix
  takes the `Ref` path exclusively.
- **Known limitation — em / two-value blur length units:**
  `blur(<length>)` takes only the first space-separated value and resolves
  at 96 dpi with zero font/viewport context, so `em`/`ex`/`%` units resolve to
  0 and two-value `stdDeviation` (anisotropic blur) is not supported.
  Fixtures: `blur-function-two-values.svg`, `drop-shadow-function-em-values.svg`.
- **Known limitation — `currentColor` in `drop-shadow`:**
  `currentColor` in the shadow colour argument resolves to opaque black in v1.
  The element's computed `color` is not threaded into the filter parser.
- **Known limitation — sRGB working space:**
  VeKTor computes all filter effects in sRGB; the SVG spec default for
  `color-interpolation-filters` is `linearRGB`. The resulting SSIM gap affects
  all channel-mixing CSS functions (`grayscale`, `sepia`, `hue-rotate`,
  `saturate`, `contrast`) and is inherited from the same gap documented for
  FLT-2..FLT-7.
- **Alternatives considered:**
  - *Parser scoped to a single function:* rejected — discards parse coverage
    for the whole list and complicates the FLT-1 upgrade (the full list must
    be available in the model to avoid re-parsing when FLT-1 lands).
  - *Synthetic `SvgFilter` injected into the document index:* rejected —
    `SvgDocument.elementsById` is populated from the parsed XML tree; mutating
    it at style-parse time would require a mutable shared data structure and
    would make the inline primitives appear as if they belonged to a
    document-defined `<filter>` element, breaking any tooling that walks
    `elementsById` by element type.
