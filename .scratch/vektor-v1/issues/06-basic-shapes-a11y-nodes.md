# 06 — Basic shapes + a11y nodes

Status: ready-for-human

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

Extend the tracer-bullet pipeline to the remaining basic shape elements + parse-but-don't-render the accessibility nodes. Same end-to-end path as `SvgCircle` from issue 04: parse → `SvgNode` → `Attribute<N, V>` table → `projectGeometry` → `PathLike` Renderable → render → demos updated → resvg fixtures graduate.

**Shapes to add** (all with `fill: Paint.Solid`, `transform: Affine = identity()`, plus per-shape geometry):

- `SvgRect` — `x`, `y`, `width`, `height`, `rx`, `ry`. Projects to a `PathLike` (rounded-rect → cubic Béziers for `rx`/`ry` > 0; sharp rect otherwise).
- `SvgEllipse` — `cx`, `cy`, `rx`, `ry`. Projects to 4 cubic Béziers (standard κ-based approximation).
- `SvgLine` — `x1`, `y1`, `x2`, `y2`. Projects to a `PathLike` with one `MoveTo` + one `LineTo`.
- `SvgPolygon` — `points: ImmutableList<Point>`. Projects to a closed `PathLike` (MoveTo + LineTos + Close).
- `SvgPolyline` — `points: ImmutableList<Point>`. Same as polygon but no Close.

Each shape:
- Has its own `object Sv gX { val Attr: Attribute<SvgX, *> }` table per R6.
- Has a `Build.foo(...)` builder in `Build`.
- Lands in `projectGeometry` as a new dispatch arm.

**A11y nodes** (parse only; no render):

- `SvgTitle(text: String)`, `SvgDesc(text: String)`, `SvgMetadata(rawXml: String)` — parsed by `:vektor-parser` and stored in the document tree as `SvgNode` subtypes. `projectGeometry` skips them (no `Renderable` emitted). They are reachable via `doc.walk()` / `findById` for future tools.

**Parser updates:**

- `:vektor-parser` recognizes `rect`, `ellipse`, `line`, `polygon`, `polyline`, `title`, `desc`, `metadata` elements + their attributes.
- `PointsParser` for `points="x1,y1 x2,y2 …"` (whitespace + comma tolerant).
- All five shape attributes (`x`, `y`, `width`, `height`, `cx`, `cy`, `rx`, `ry`, `x1`, `y1`, `x2`, `y2`, `points`) parsed via existing or new attribute parsers from issue 02's algebra.

**Demos:**

- `App()` is updated to a multi-shape composition that exercises every new shape type — e.g., a small grid of `rect`, `ellipse`, `line`, `polygon`, `polyline` with the circle from issue 04. Still no transforms, no cascade — just shapes side by side. The slider continues to drive the circle's radius.

**Tests:**

- Per-shape unit test in `:vektor-core` asserting projection produces the expected `PathLike`.
- `:vektor-parser` tests for each new element + `PointsParser`.
- A11y nodes: assert parse round-trips text + raw XML; assert `projectGeometry` emits zero `Renderable`s for them.
- Resvg suite: in-scope fixtures for each new shape graduate to numbered entries.

## Acceptance criteria

- [ ] All five new shapes render correctly in all four demo apps and in `rasterize` output.
- [ ] `:vektor-parser` parses `<title>`, `<desc>`, `<metadata>` into `SvgNode` subtypes that survive `doc.walk()`.
- [ ] `projectGeometry` emits zero Renderables for a11y nodes (asserted by unit test).
- [ ] Resvg suite: in-scope basic-shape fixtures pass at SSIM ≥ 90 on all 5 surfaces; numbered entries added to `expected.toml`.
- [ ] `./gradlew :vektor-core:allTests :vektor-parser:allTests :vektor-render:jvmTest :vektor-compose:allTests` all pass.
- [ ] All four KMP demos build and run.
- [ ] Headless JVM CI test still passes.

## Blocked by

- `05-tracer-bullet-circle-rasterize.md`
