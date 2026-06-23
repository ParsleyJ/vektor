# 0004 — Attribute DSLs (Style / Transform / Color)

- Status: Accepted (2026-06-23)
- Deciders: ParsleyJ

## Context

The vektor-build extraction (ADR-0003) and the detached-twins amendment (ADR-0003 §5)
improved structural ergonomics but deliberately added **no new authoring capability**.
Attribute values still require verbose construction at every call site:

```kotlin
Style(fill = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)), strokeWidth = 2f)
Affine.translate(10.0, 20.0) * Affine.rotate(Math.PI / 4)   // radians footgun
```

The nested `Paint.Solid(Color.Resolved(...))` construction and the raw-radians
`Affine.rotate` parameter are friction points that accumulate across any non-trivial
SVG authoring session. This ADR reverses the "no new authoring surface" stance in a
**scoped way**: add ergonomic DSLs that are pure sugar over the existing model types
(`Style`, `Affine`, `Color`, `Paint`) — no new *model* capability.

## Decision

### 1 — Color / Paint helpers

Top-level functions in `com.parsleyj.vektor.build`:

- `rgb(r: Int, g: Int, b: Int): Color` — channels 0..255
- `rgba(r: Int, g: Int, b: Int, a: Float): Color` — channels 0..255, alpha 0..1
- `hex(value: String): Color` — CSS hex string (`#rrggbb` / `#rrggbbaa`)
- `color(css: String): Color` — delegates to core's `Color.parse`; uses
  `requireNotNull` with an explanatory message on bad input (never `!!`)

`StyleScope`'s `fill`, `stroke`, and `color` setters accept a `Color` argument and
auto-wrap it into `Paint.Solid`; `Paint` overloads remain available for callers that
need an explicit `Paint` value.

### 2 — `StyleScope` + `style { }: Style`

A `@VektorDsl` scope class with **one setter per `Style` field**, named identically to
the field (mirror, no translation layer):
`fill`, `stroke`, `strokeWidth`, `strokeLineCap`, `strokeLineJoin`, `strokeMiterLimit`,
`strokeDashArray`, `strokeDashOffset`, `fillRule`, `opacity`, `fontSize`, `textAnchor`,
etc. `strokeDashArray` accepts a `vararg Float` for convenience.

The block-returning function:

```kotlin
style { fill = rgb(255, 0, 0); strokeWidth = 2f }  // : Style
```

Implementation: a copy-accumulator (`var Style` updated by `copy(field = …)` per
setter call); the block returns the final value. No side effects outside the scope.

### 3 — `TransformScope` + `transform { }: Affine`

A `@VektorDsl` scope class whose setters mirror the `Affine` companion factories:
`translate`, `scale`, `rotate`, `skewX`, `skewY`, `matrix`. Each setter composes the
new transform onto the current accumulator left-to-right (`*`); an empty block yields
`Affine.identity`.

Angle helpers, also in `com.parsleyj.vektor.build`:

- `deg(value: Float): Float` — converts degrees to radians
- `rad(value: Float): Float` — identity pass-through; expresses intent at the call site

These fix the `Affine.rotate(radians)` footgun without changing the core signature.

```kotlin
transform { translate(10.0, 20.0); rotate(deg(45f)) }  // : Affine
```

### 4 — Wiring: value blocks, builder signatures unchanged

`style { }` and `transform { }` produce `Style` and `Affine` **values** that are
dropped into the existing `style =` / `transform =` parameters of every builder.
Builder signatures are not changed.

This was preferred over the alternative — a leaf-only trailing `context(StyleScope)`
block appended to leaf-builder signatures — because the value-block form:

- is symmetric across leaf and container builders (both accept a pre-built `Style`);
- preserves the ability to pass a pre-built constant (`Style` / `Affine`) without a
  block;
- avoids per-builder signature churn that would invalidate existing call sites.

### 5 — Packaging and convention

All scopes (`StyleScope`, `TransformScope`) and the color / angle helpers live in
`com.parsleyj.vektor.build`, consistent with ADR-0003's package-identity rule. Scopes
carry `@VektorDsl` for DslMarker isolation. They are **receiver-free** (Kotlin context
parameters), consistent with ADR-0003's DSL house style.

## Consequences

- Attribute authoring becomes terser: `rgb(255, 0, 0)` replaces
  `Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f))`; `deg(45f)` names the unit at the
  call site.
- New public API surface to maintain: `StyleScope`, `TransformScope`, the color
  helpers, and the angle helpers.
- Strictly sugar: no model or projection change; render output is identical to
  equivalent hand-written value construction.
- Mirror-field-name setters in `StyleScope` eliminate Style↔DSL name translation but
  retain verbose enum forms (`strokeLineCap(StrokeLineCap.Round)`).
- Explicitly **deferred** as marginal for v1: a filter-primitive DSL and a
  polygon/polyline `points` helper — both remain value parameters for now.
