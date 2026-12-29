# ADR index

One line per ADR, grouped by area — a topic → number map for maintainers who
meet ADR references by number in code comments and `CONTEXT.md`. Append new
entries under their area; don't rewrite old ones. Two entries are load-bearing
**wontfix** decisions — finding them here saves re-litigating them.

## Package layout & DI

- [0001](0001-core-package-and-file-organization.md) — vektor-core package &
  file organization (public API at the package root, per-area `internal/`
  subpackages, file-size split signal)
- [0002](0002-koin-di-isolation-per-module.md) — Koin DI isolation per module
  (no shared global Koin; each module wires its own); partly superseded by 0030
- [0030](0030-module-classes-and-constructor-injection.md) — One public class
  per module, constructor injection, Mokkery mocks in tests
- [0035](0035-role-subpackages-inside-internal.md) — Role subpackages inside
  `internal` (`domain` / `inbound` / `outbound` / `di`), inward dependencies,
  `invoke` use cases

## Build DSL

- [0003](0003-vektor-build-extraction-and-dsl-convention.md) — vektor-build
  extraction, receiver-free DSL convention, and the internal edit kernel
- [0004](0004-attribute-dsls.md) — Attribute DSLs (Style / Transform / Color)
- [0031](0031-reorder-move-and-typed-child-access.md) — `move` reorder primitive
  (keeps `NodeId`), `bringToFront`/`raise`/…, and `childNodes`/`parentOf`

## Model & style

- [0005](0005-clip-path-value-model.md) — `clip-path` value model (sealed
  `ClipPathValue`)
- [0006](0006-transform-origin-value-model.md) — `transform-origin` value model
  and viewBox-relative pivot resolution
- [0007](0007-filter-value-model-and-css-filter-functions.md) — `FilterValue`
  model and CSS filter-function desugaring
- [0008](0008-paint-order-data-driven-paint-sequence.md) — `paint-order` and
  the data-driven paint sequence
- [0010](0010-bidirectional-text-direction.md) — Bidirectional text:
  `direction` and `unicode-bidi`
- [0025](0025-data-attribute-map.md) — `data-*` attribute map on every node:
  prefix-free keys, `Attributes.data(name)` lens, data-blind defs epoch

## Parse

- [0011](0011-css-style-cascade-on-by-default.md) — CSS `<style>` cascade on by
  default, resolved at parse time
- [0012](0012-conditional-processing-at-parse-time.md) — Conditional processing
  (`<switch>`, `systemLanguage`, …) resolved at parse time
- [0019](0019-nested-svg-parse-time-viewport-lowering.md) — Nested `<svg>`:
  parse-time viewport lowering

## Render & compositing

- [0032](0032-hit-testing-semantics.md) — `hitTest`/`hitTestAll` over the
  Renderable tree: painted leaves, clips, and the stroke/text ceilings
- [0009](0009-mix-blend-mode-and-isolation-compositing.md) — `mix-blend-mode`
  and `isolation` compositing
- [0014](0014-mask-element-projection-and-luminance-compositing.md) — `<mask>`:
  projection + luminance compositing
- [0036](0036-gradients-mix-encoded-srgb.md) — Gradients mix encoded sRGB values;
  linear light with `color-interpolation="linearRGB"`
- [0015](0015-textpath-arc-length-glyph-placement.md) — `<textPath>` arc-length
  glyph placement
- [0016](0016-marker-projection-time-expansion.md) — `<marker>` paint:
  projection-time node expansion
- [0017](0017-enable-background-wontfix.md) — **wontfix**:
  `enable-background` / `BackgroundImage` filter inputs
- [0018](0018-filter-graph-model-and-color-interpolation.md) — Filter graph
  model and the two-step color-interpolation rollout
- [0037](0037-custom-shaders-and-backdrop-roots.md) — Custom shaders:
  app-registered effects and backdrop roots
- [0020](0020-feimage-fragment-recursion-guard.md) — feImage fragment lowering
  and the shared recursion-guard policy
- [0021](0021-feconvolvematrix-bias-premultiplied-wontfix.md) — **wontfix**:
  `feConvolveMatrix` non-zero `bias` under premultiplied alpha
- [0024](0024-a-hyperlink-href-retention-and-link-activation.md) — `<a>`
  hyperlink: `href` retention and Compose link activation
- [0026](0026-font-resolver.md) — `FontResolver`: app-supplied fonts by
  `font-family` name, generic fallback, miss warning
- [0027](0027-svg-writer.md) — SVG writer: `writeSvg(doc)` in `vektor-core`,
  supported subset, unsupported content reported as issues
- [0028](0028-svg-pages.md) — SVG pages: nested `<svg data-page>` lookup and
  single-page rendering by re-rooting
- [0033](0033-pointer-dispatch-capture-and-coordinates.md) — Compose pointer
  dispatch: document-space coordinates, per-pointer capture, non-consumption
- [0034](0034-slots-in-the-paint-pass.md) — Slots in the paint pass:
  recorded layers, canvas-tree splice, shared input

## Vocabulary

- [0029](0029-pipeline-stage-verbs.md) — Pipeline stage verbs: Projection
  (stage) vs Resolution (resource lookup), plus Expand/Cascade/Flatten/Lower

## Testing & oracles

- [0013](0013-custom-fixture-oracle.md) — Custom fixture oracle and
  unit-test-only acceptance
- [0022](0022-chromium-oracle-and-svg-corpora.md) — Chromium as a second pixel
  oracle; charm-icons + WPT corpora
- [0023](0023-conformance-requirement-traceability.md) — SVG 1.1 requirement →
  test traceability
