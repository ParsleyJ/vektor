# 07 — `<path>` with all commands + arc-to-cubic

Status: ready-for-human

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
