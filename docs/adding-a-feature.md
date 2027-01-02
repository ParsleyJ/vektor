# Adding an SVG feature

The checklist for the two most common changes: supporting a new **presentation
attribute / style property**, and supporting a new **element**. Read
[`ARCHITECTURE.md`](../ARCHITECTURE.md) first — this document assumes you know
the pipeline stages (parse → model → projection → render) and just tells you
where to touch each one.

Throughout, the running example is a real, recent feature: SVG2's
`rx`/`ry: auto` on `<ellipse>` (an absent/auto radius mirrors the other axis).

## A. New presentation attribute or style property

Work the pipeline top to bottom; each stage has a test seam.

1. **Model** ([nodes](../vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/model/) or [style](../vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/style/))
   - Geometry-ish attribute (per-element, like `rx`): add the field to the node
     data class (`Shapes.kt` / `SvgNode.kt`) **and** a typed attribute lens in
     its companion so the edit API can reach it (`SvgEllipse.Rx` style — copy an
     existing lens; its KDoc states the null/auto semantics).
   - Inherited/cascading style property (like `fill` or `vector-effect`): add it
     to `Style` (`Style.kt`), decide inheritance in the `presentationProps`
     table in `style/internal/domain/PresentationProps.kt` (read by
     `CascadeStyle.kt`), and
     give it a resolved default in `SvgInitialValues` — *not* in
     `Style.INITIAL` unless it genuinely cascades from the root.
2. **String → typed value** ([parser](../vektor-parser/src/commonMain/kotlin/com/parsleyj/vektor/parser/internal/inbound/svg/coercion/) `*Coercion.kt` files, split by
   attribute domain — numbers in `NumberCoercion.kt`, paints in
   `PaintCoercion.kt`, fonts in `FontCoercion.kt`, …)
   - Add or reuse a `parseSvg*` coercion. Check the existing helpers first —
     lengths, numbers, paints, angles, and lists all exist; a new grammar is
     rare. Invalid input never throws: return null and let the caller report an
     `SvgIssue`.
3. **Read it** ([parser handlers](../vektor-parser/src/commonMain/kotlin/com/parsleyj/vektor/parser/internal/inbound/svg/handlers/))
   - Element-specific attribute: the element's `parse*` handler in the family
     file that owns it (`ShapeHandlers.kt`, `TextHandlers.kt`,
     `ContainerHandlers.kt`, …); `ElementHandlers.kt` holds only the dispatch
     table.
   - Style property: `StyleAttributeReader.kt` (covers both the presentation
     attribute and `style="…"` forms in one place).
   - If the property is also settable via CSS (`<style>` rules), check the
     cascade merge in `SvgParser.kt` / `CssCascade.kt` handles it — geometry
     properties go through `applyGeometryCssToDoc` (`parser/internal/domain/CascadeApplication.kt`).
4. **Consume it in [projection](../shared-project/domain/src/commonMain/kotlin/com/parsleyj/vektor/shared/project/domain/)**
   - Geometry: the shape's builder in [ShapeProjection.kt](../shared-project/domain/src/commonMain/kotlin/com/parsleyj/vektor/shared/project/domain/ShapeProjection.kt),
     reached from the dispatch arm in `ProjectGeometry.kt` (+ helpers like
     `ShapeGeometry`). Example: auto radii resolve via
     `mirroredEllipseRadius(value, fallback)` at projection time — the model
     stores what was authored, projection resolves it.
   - Paint/style: [PaintProjection.kt](../shared-project/domain/src/commonMain/kotlin/com/parsleyj/vektor/shared/project/domain/PaintProjection.kt) (the one paint owner —
     entry point `PaintProjection.projectPaint`; per-server-type lowering lives
     in `GradientResolution.kt` / `PatternResolution.kt` beside it).
   - Ask: does the *renderer* need to know, or can projection fully resolve it
     into existing `Renderable` fields? Prefer full resolution — the renderer
     should stay dumb.
5. **Renderer** (`vektor-render`) — only if a genuinely new drawing capability
   is required. New `Renderable` field/subtype → `ComposeCanvasRenderer.kt`,
   and if platform-dependent, both `skikoMain` and `androidMain` actuals (if
   you can only do one, make the other degrade gracefully + file an issue —
   see the Android filter stubs precedent).
6. **Build DSL** (`vektor-build`) — add the parameter to the `Build` factory /
   the `StyleScope` setter so documents can be *constructed* with the feature,
   not just parsed.
7. **SVG writer** — write style properties in `writer/internal/inbound/StyleWriting.kt`
   (`styleAttributes` or its helpers), and element attributes in the appropriate
   node-writing code. Add samples to `SvgWriterStyleTest`: its
   `every style property is written` test checks the property list and round trips.
8. **Docs** — README feature-support table row; a short note in `CONTEXT.md` if
   the feature has non-obvious semantics; an ADR if you made a real design
   decision (see `docs/adr/` for the format).

## B. New element

Everything in section A, plus:

1. **Node type** ([model](../vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/model/)) — a new leaf/container in the sealed
   `SvgNode` hierarchy with an `internal constructor`. Decide its supertype
   honestly: is it stylable? a container? or a *definitional* leaf that is
   neither (like `SvgView`, `SvgSolidColor`)? Adding the type will break every
   exhaustive `when` over the hierarchy — **that is the feature**: the compiler
   is handing you the complete list of dispatch sites to visit (projection,
   edits, expansion, samples). Do not silence any branch with a default.
2. **Handler + dispatch** ([parser handlers](../vektor-parser/src/commonMain/kotlin/com/parsleyj/vektor/parser/internal/inbound/svg/handlers/)) — a `parse<Element>`
   function in the matching `*Handlers.kt` family file, plus its tag-name entry
   in the `elementHandlers` table in `ElementHandlers.kt`.
3. **Build factory** ([Build.kt](../vektor-build/src/commonMain/kotlin/com/parsleyj/vektor/Build.kt)) — add the `Build.*` factory
   and mark it `@DslTwin`; its in-scope DSL twin is generated by
   `build-logic/build-twins-ksp` (one parameter per line). A container element (children,
   text runs or gradient stops) instead marks its list-overload factory
   `@DetachedBlock(param = "children", scope = "ContainerScope")`: the
   detached `Build.name(..., block)` form (an extension on `Build`) and its
   in-scope twin are both generated from it. Add the new name to the expected
   sets in `BuildDslParityTest`.
4. **Referencing semantics** — if the element is referenced by id (paint
   server, `<use>` target, marker…), wire the lookup through the document's
   `elementsById` at *projection* time, never at render time (the renderer has
   no `SvgDocument`). Follow the paint-server dispatch inside
   [PaintProjection.kt](../shared-project/domain/src/commonMain/kotlin/com/parsleyj/vektor/shared/project/domain/PaintProjection.kt) (the `resolvePaintServer` helper under
   `PaintProjection.projectPaint`) as the template.

## C. Prove it: which tests (ADR-0013 decision tree)

See [`testing-map.md`](testing-map.md) for the full suite map. In brief, every
feature needs (a) unit tests at the stage that changed, and (b) *pixel
acceptance* chosen by what the oracles cover:

| Does the resvg suite have fixtures for it? | Then |
|---|---|
| Yes, currently tagged `"fail"`/`"skip"` in `feature-rasterize/test-resources/expected.toml` | Your fix should *graduate* them: run the suite, replace the tag with a measured floor. The harness fails loudly when a `"fail"`-tagged fixture starts passing — that's the prompt. |
| resvg implements the feature but its suite has no fixture | Add a hand-written fixture under `feature-rasterize/test-resources/custom-fixtures/` (ADR-0013). |
| resvg doesn't implement it (e.g. `<solidColor>`, `viewport-fill`) | Unit-test-only acceptance, stated explicitly in the test's KDoc (ADR-0013). |
| It's covered by the WPT/charm corpora | The Chromium-oracle floors in `feature-rasterize/test-resources/corpus/*-expected.toml` pin it; re-pin per [ORACLE_PIN.md](../tools/oracle/ORACLE_PIN.md) if you add fixtures. |

When a test verifies an SVG 1.1 normative statement, add a `@covers
SVG11.<section>.<ordinal>` KDoc tag (or `// covers: <id>`) and update the
requirement status as appropriate. Implemented requirements need covering
tests; see [conformance traceability](conformance/README.md).

The ellipse-auto example did all of the above in one pass: parser + geometry
change, then `expected.toml` graduated three `shapes/ellipse/*` fixtures from
`"fail"` to floor 98, and two WPT fixtures (`shapes/ellipse-03/06`) pinned at 99.

## D. Before you push

```bash
./gradlew spotlessApply   # format
./gradlew check           # KDoc gate + detekt + apiCheck + all suites (needs the resvg submodule)
./gradlew apiDump         # only when the change intentionally alters the public API
```

House rules that will bite you in review if forgotten: no `!!`, no local
functions, exhaustive `when` with no `else` over sealed types, explicit
`public`/`internal` on every main-source declaration (see `CONTRIBUTING.md` /
`CLAUDE.md`).

If `apiCheck` fails, the change moved the public ABI. That is allowed pre-1.0 —
run `./gradlew apiDump` and commit the updated `<module>/api/*.api` files so the
surface change is visible in review.
