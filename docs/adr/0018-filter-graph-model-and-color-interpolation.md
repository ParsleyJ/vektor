# ADR-0018 — Filter graph model and the two-step color-interpolation rollout

- Status: Accepted (2026-07-02)
- Deciders: ParsleyJ
- Related: issue #196 (FLT-1), ADR-0007 (FilterValue model), ADR-0017
  (enable-background wontfix)

## Context

Until FLT-1, the filter pipeline was single-primitive: `FilterProjection`
mapped `primitives.firstOrNull()` to one `RenderEffectSpec` carried on
`Container.effect`, and the renderer applied one Skia `ImageFilter` per
`saveLayer`. The `in`/`in2`/`result` attributes were not even parsed, so
multi-primitive chains truncated to their first primitive — blocking every
graph-shaped primitive (feBlend, feComposite, feMerge, feDisplacementMap) and
~74 `filters/filter/` conformance fixtures.

Two architectural questions had to be settled:

1. **How is the primitive graph represented** between projection and render?
2. **When does the `color-interpolation-filters` linearRGB default land**,
   given that the whole existing filter tranche is pinned in encoded sRGB?

## Decision 1 — an ordered node list, not a general DAG

`Container.effect` is now `FilterGraphSpec?`:

```kotlin
data class FilterGraphSpec(val nodes: ImmutableList<FilterNodeSpec>)
data class FilterNodeSpec(val op: RenderEffectSpec, val inputs: ImmutableList<FilterInputSpec>)
sealed interface FilterInputSpec {
    data object SourceGraphic : FilterInputSpec
    data object SourceAlpha : FilterInputSpec
    data class Node(val index: Int) : FilterInputSpec
}
```

A list suffices because SVG only allows `in` to reference the `result` of an
**earlier** primitive: document order is already a valid topological order,
`Node.index` always points backwards, and the last node is the filter output.
The existing `RenderEffectSpec` sealed type is reused unchanged as the
per-node op payload — F2's two-input primitives add arms and a second
`inputs` entry, feMerge adds N entries.

**Name resolution happens at projection time** (`FilterProjection`), so the
renderer never sees strings: `result` names scope last-definition-wins; an
unset `in` defaults to the previous node (SourceGraphic for the first); an
unknown name — including the removed `BackgroundImage`/`BackgroundAlpha`
keywords (ADR-0017) and the unsupported `FillPaint`/`StrokePaint` — warns and
falls back to the same default, per Filter Effects §9.4.

**Model/parse:** every `FilterPrimitive` arm carries `input: String?` and
`result: String?` (defaulted, so the Build DSL and existing call sites are
unchanged). `SourceAlpha` lowers in the renderer as an RGB-zeroing colour
matrix over the layer source; no new op arm.

**Skiko lowering:** nodes lower front-to-back into memoized `ImageFilter`s,
each consuming its input filters (`null` = layer source); the last filter
lands on the `saveLayer` paint. Single-node parity fast paths preserve the
pre-graph behaviour byte-for-byte: lone `feFlood` still paints the bounds
rect directly; blur σ ≤ 0 / morphology radius ≤ 0 lower to pass-throughs; an
in-error `feConvolveMatrix` anywhere suppresses the element (§15.18).
`feFlood` inside a chain becomes a constant-colour shader node.

**Android degradation (documented):** Android applies only the final node's
op through the existing `planAndroidEffect` machinery. The Skiko backends are
the resvg-graded reference; Android chain parity is future work.

**Bounds:** the layer outset is the **sum** of every node's spread padding —
a conservative superset of any input chain, and exactly the pre-graph outset
for single-node graphs. Real filter regions replace this in the F3 wave
(filterUnits/subregions, #235/#215).

## Decision 2 — sRGB first, linearRGB as its own re-pin PR

The graph landed hard-coded to encoded sRGB with a **zero-regression gate**:
every pre-existing filter floor in `expected.toml` had to hold unchanged
(verified — the full suite passes with only the two pre-existing
font-environment failures).

The `color-interpolation-filters: linearRGB` default flips in a separate,
later wave (F5), implemented by bracketing primitives with sRGB↔linear
transfer tables. That PR is the ONE place existing filter floors may change,
and every re-pin must come from a fresh probe. Rationale: flipping colour
space simultaneously with the graph would make regressions unattributable
between the two changes.

## Consequences

- feBlend/feComposite/feMerge/feDisplacementMap (#207/#208/#209/#211) plug in
  as new `RenderEffectSpec` arms + parse, with no further architecture work.
- 45 `filters/filter/` fixtures graduated with the graph (chains, keyword
  inputs, lenient-error sentinels); the region/subregion cluster stays
  deferred to F3, and the xlink:href attribute-inheritance cluster is a
  separate, currently-unscheduled gap.
- `FilterProjection.resolve` returns `FilterGraphSpec?`; `singleOp` unwraps
  the common one-node shape for fast paths and assertions.
