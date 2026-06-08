# 02 — Cross-cutting algebra

Status: ready-for-human

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

The cross-cutting value types and their operations that every later phase depends on. Per R4 Phase 0: each gets its own focused unit test file so any regression is localized.

Types to deliver in `:vektor-core`:

- **`Affine`** — 2D affine transform. Operations: `*` (compose), `decompose` (extract translate/rotate/scale/skew), factory ops (`identity()`, `translate(tx, ty)`, `scale(sx, sy)`, `rotate(radians, cx = 0f, cy = 0f)`, `skewX(radians)`, `skewY(radians)`, `matrix(a, b, c, d, e, f)`), `inverse()`, application to a `Point` / `Rect`.
- **`Length`** + **`LengthUnit`** — SVG length values. `LengthUnit` enum covers `USER`, `PX`, `PT`, `PC`, `MM`, `CM`, `IN`, `EM`, `EX`, `PERCENT`. `Length.resolve(context: LengthContext): Float` where `LengthContext` carries viewport width/height + font-size for `%`/`em`/`ex` resolution.
- **`Color`** — RGBA color. Parsing of `#rgb`, `#rrggbb`, `#rrggbbaa`, `rgb(r,g,b)`, `rgba(r,g,b,a)`, `hsl(...)`, named CSS colors. `currentColor` sentinel.
- **`Rect`** — float rect. `union(other)`, `intersect(other)`, `contains(point)`, `isEmpty`.
- **`Size`** — float size (width, height).
- **`NodeId`** — opaque internal identity per D3. Value type (`@JvmInline value class NodeId`), stable hashCode, distinct from SVG `id=` attribute.

All immutable. All structurally-equal (data class / value class). All unit-tested with a focused test file per type covering algebra (identity, associativity, inverse-of-inverse), edge cases (zero/negative values, NaN, infinities), and parsing where applicable.

## Acceptance criteria

- [ ] All six types live in `:vektor-core` `commonMain`.
- [ ] Each type has its own unit-test file under `:vektor-core` `commonTest` (e.g., `AffineTest.kt`, `LengthTest.kt`, …).
- [ ] `AffineTest` asserts: identity is identity element; `(a*b)*c == a*(b*c)`; `a*a.inverse() == identity` (within float tolerance); `decompose(translate(tx,ty)*rotate(r)*scale(sx,sy))` round-trips within tolerance.
- [ ] `LengthTest` asserts: every `LengthUnit` resolves correctly given a `LengthContext`; `%` resolution requires viewport context; `em`/`ex` resolution requires font-size context.
- [ ] `ColorTest` asserts: every CSS named color parses to the expected RGBA; `#rgb` expands correctly; `currentColor` round-trips as a sentinel without becoming a real color until resolved.
- [ ] `RectTest` asserts: `union`/`intersect`/`contains` with overlapping, disjoint, contained, and degenerate (zero-area) rects.
- [ ] `NodeIdTest` asserts: two `NodeId`s minted independently are not equal; `NodeId` is `@JvmInline value class` (no boxing in common cases).
- [ ] `./gradlew :vektor-core:allTests` passes.

## Blocked by

None — can start immediately.
