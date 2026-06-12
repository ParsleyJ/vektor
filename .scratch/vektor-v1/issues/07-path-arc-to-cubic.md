# 07 — `<path>` with all commands + arc-to-cubic

Status: completed

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

Full SVG `<path>` support with every standard path command, plus the cached arc-to-cubic conversion in `:vektor-render`. The most consequential single shape — most real-world SVG content (icons, illustrations, logos) is path-based.

**Domain (`:vektor-core`):**

`PathData(commands: ImmutableList<PathCommand>)`. Sealed `PathCommand` per R7:

```kotlin
sealed interface PathCommand {
    data class MoveTo(val x: Float, val y: Float) : PathCommand
    data class LineTo(val x: Float, val y: Float) : PathCommand
    data class CubicTo(val c1x: Float, val c1y: Float, val c2x: Float, val c2y: Float, val x: Float, val y: Float) : PathCommand
    data class QuadTo(val cx: Float, val cy: Float, val x: Float, val y: Float) : PathCommand
    data class ArcTo(val rx: Float, val ry: Float, val xRot: Float, val largeArc: Boolean, val sweep: Boolean, val x: Float, val y: Float) : PathCommand
    data object Close : PathCommand
}
```

`ArcTo` is a first-class primitive per D20 — it stays in the domain. Conversion lives in render.

`SvgPath(d: PathData, fill: Paint.Solid, transform: Affine = identity())` + `object SvgPath { val D: Attribute<SvgPath, PathData>; … }` + `Build.path { … }` builder DSL (use Kotlin lambda DSL to chain `moveTo(x, y).lineTo(x, y).cubicTo(…).close()` etc.).

**Parser (`:vektor-parser`):**

- `PathDataParser` ported and cleaned from POC archive (`parse/PathDataParser.kt`, 237 lines — strip the arc-to-cubic math; it moves to render).
- Handles all SVG path command letters: M/m, L/l, H/h, V/v, C/c, S/s, Q/q, T/t, A/a, Z/z.
- Handles relative variants (lowercase letters), implicit `LineTo` after `MoveTo`, comma + whitespace flexibility, exponential float notation, decimal numbers without leading zero (`.5` etc.).
- Returns `PathData` with absolute-coordinate `PathCommand`s (relative-to-absolute conversion done at parse time).

**Render (`:vektor-render`):**

- `PathTranslator` translates `PathData → Compose Path`. Cached by `PathData` identity (`IdentityHashMap` keyed on the `ImmutableList` reference per R7 — structural sharing keeps this cache effective).
- Arc-to-cubic: `PathCommand.ArcTo` is converted to a sequence of `CubicTo`s during translation. Use the standard endpoint-to-center parameterization from SVG spec Appendix A; emit 1–4 cubic segments based on sweep magnitude (`> 90°` splits into multiple cubics for accuracy).
- Cache invalidation: never — `PathData` is immutable; cache lifetime is per-process. Use a `WeakHashMap` or LRU cap (e.g., 1024 entries) to avoid unbounded growth.

**Tests:**

- `:vektor-parser` tests covering every path command letter, relative+absolute variants, edge-case formatting (no space between commands, comma instead of space, scientific notation, negative numbers right after a command letter without separator).
- `:vektor-render` arc-to-cubic test: known arc parameters produce the expected cubic approximation within geometric tolerance (sample N points along both curves; compare).
- Resvg suite: a large new tranche of path-based fixtures graduates (this is where the suite pass count jumps significantly).

**Demo:**

- `App()` gains a `<path>` rendering of something visibly path-based (e.g., a star, a heart, a simple icon). The slider continues to drive the circle radius.

## Acceptance criteria

- [ ] Every path command letter (M/m/L/l/H/h/V/v/C/c/S/s/Q/q/T/t/A/a/Z/z) parses to the correct `PathCommand` sequence (one test per letter).
- [ ] Arc-to-cubic conversion: assert visual fidelity within geometric tolerance for representative arcs (quarter-circle, half-circle, full circle, large-arc + sweep variants).
- [ ] `PathTranslator` cache: same `PathData` reference produces the same `Path` instance (reference equality of cached value).
- [ ] Path-based resvg fixtures graduate in bulk to numbered entries in `expected.toml`; no allowlist regressions.
- [ ] All four KMP demos still build and run; the new path example renders correctly.
- [ ] Headless JVM CI test passes with a path-based stub doc.

## Blocked by

- `06-basic-shapes-a11y-nodes.md`

## Comments

**2026-06-12 (implemented):** Grilled deviations and decisions:

- **`SvgPath` takes `style: Style`**, not the issue's pre-09
  `fill: Paint.Solid` — the post-09 shape convention.
- **The DSL uses Kotlin context parameters** (stable-on in language
  version 2.4 — the planned `-Xcontext-parameters` root flag turned
  out redundant and was dropped): commands are top-level
  `context(scope: PathScope)` functions, so user helpers compose via
  `context(_: PathScope) fun star(...)` without extension syntax. The
  `path { ... }` block itself is a receiver lambda, which satisfies
  context parameters as an implicit receiver. No fluent chaining.
- **Arc center parameterization (F.6.5/F.6.6) is PUBLIC core geometry
  API** (`arcCenterParameterization`), not internal as planned —
  `internal` is module-scoped and the renderer lives in
  `:vektor-render`. Projection uses it for covering arc bounds (full
  rotated-ellipse box; Béziers use control-point hulls — covering,
  not tight, documented on `pathBounds`); the renderer's
  `arcToCubics` lowers ArcTo to 1–4 quarter-turn cubics landing
  exactly on the authored endpoint. D20 holds: ArcTo stays a domain
  primitive; only the parameterization is shared.
- **`d=` errors keep the VALID PREFIX with a warning** (SVG §9.5.4),
  matching `points` and deliberately unlike `transform`'s
  whole-attribute policy. Pinned by `invalid-data-in-L` /
  `missing-coordinate-in-L` (both score 100).
- **Translator cache keys are STRUCTURAL with a 1024-entry LRU**, not
  the issue's identity/WeakHashMap sketch — common Kotlin has neither
  identity hashing nor weak references. Reference-equality of cached
  values is pinned by test; hits refresh recency.
- **Arc flags scan as single positional digits** (`A 5 5 0 1140 20` =
  flags 1,1 then x=40) — the POC tokenizer was position-blind and
  could not parse the resvg `no-commawsp-*` fixtures.
- `PathCommand` needed NO changes — the sealed surface (QuadTo, ArcTo
  with radians) was locked in issue 06-era scaffolding.

Graduations: the FULL `shapes/path` directory (57 fixtures,
99.64–100, floor 95) plus 16 path-gated painting sentinels
(stroke clamping/curves, linecap open-path trio, miterlimit family,
fill-rule pair, paint-order normal+fill at floor 90).
`stroke-linejoin/arcs` re-pinned `"skip"`: the fixture is UB by its
own `<desc>` and only scored 100 while its `<path>` was dropped as
unknown. `paint-order/stroke` stays a `"fail"` sentinel (needs the
real paint-order property). ParseTest's canonical unknown element
migrated `<path>` → `<text>`. Demos: desktop jar, web wasm
distribution, android debug built; iosApp not built in this pass
(unchanged practice). "Full circle" fidelity is asserted as two half
arcs — a single arc command with coincident endpoints draws nothing
per spec.
