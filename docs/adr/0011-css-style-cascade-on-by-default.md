# ADR-0011 — CSS `<style>` cascade on by default

- Status: Accepted (2026-06-27)
- Deciders: ParsleyJ

## Context

A complete inline-CSS cascade engine was introduced in issue #69 and extended
through this PR (#174/STR-1): `<style>` blocks were parsed, selectors matched,
and declarations merged into each node's resolved `Style`. However, the feature
was gated behind an explicit opt-in — `CssPolicy.Inline` — leaving the default
at `CssPolicy.None`, which dropped `<style>` blocks entirely.

This created three problems:

1. **Parity gap with AndroidSVG (the feature-parity target)** and all conformant
   browsers: both process `<style>` and `style=""` selectors by default. SVG
   authors expect author CSS to apply without any renderer-specific configuration.

2. **Silent data loss**: SVG documents that relied on `<style>` rules for
   correctness rendered incorrectly (colours, sizes, visibility, transforms all
   missing) with no error or warning. The only indication was an `Info`-level
   "skipping unsupported element `<style>`" issue, easy to miss.

3. **Incomplete tail**: the stage-1 engine handled simple compound selectors
   (`tag`, `.class`, `#id`) but not complex selectors (descendant, child `>`,
   adjacent sibling `+`), `[attr]`/`[attr=value]` attribute selectors,
   `:first-child`, `@media` type matching, CSS `transform`, or geometry-as-CSS
   (`width`, `cx`, …). These gaps meant leaving the gate open would have produced
   divergent output for common real-world SVG patterns.

STR-1 stages 2 and 3 closed all these gaps. Stage 2 added the node-level CSS
write channel (`transform` and geometry attributes via per-shape lenses). Stage 3
added complex selectors, attribute selectors, `:first-child`, and `@media` type
routing. With the tail complete, keeping the gate was no longer justified.

## Decision

**Flip the `parse` function's `css` parameter default from `CssPolicy.None` to
`CssPolicy.Inline`.** `CssPolicy.None` is retained as an explicit opt-out for
callers that need the pre-STR-1 byte-identical output.

Three technical decisions accompany the default change:

### Decision 1 — CSS resolves at parse time; model and render stay selector-unaware

The cascade runs once, immediately after the SAX walk, before `Parse.parse`
returns. `applyCssCascade` walks the parsed tree, builds `ElementContext`
entries (ancestor stack + preceding-sibling for complex selectors), calls
`matchAndMerge` per stylable node, and writes each `CascadeResult` back through
the typed `SvgDocument.set` / attribute-lens API. The resulting `SvgDocument`
carries only resolved `Style` values, `Affine` transforms, and typed geometry
fields — no selectors, no `CssRule`s, no raw declaration strings.

Consequences: `vektor-render`, `vektor-compose`, and all projection code are
completely unchanged. The cascade is a parser concern only.

### Decision 2 — `transform` and geometry are node-level write channels, distinct from `Style`

CSS `transform` and geometry properties (`x`, `y`, `width`, `height`, `cx`,
`cy`, `r`, `rx`, `ry`, `x1`, `y1`, `x2`, `y2`) are NOT `Style` fields: they
live on the node's `transform: Affine` and its typed geometry attributes
(`SvgRect.x`, `SvgCircle.r`, …). The cascade routes declarations for these
properties through `NODE_LEVEL_CSS_PROPERTIES` into `CascadeResult.transform`
and `CascadeResult.geometry`, then applies them via the typed lens API. This
preserves the strict separation between presentation style and geometry that the
model was designed around, while still honoring the SVG spec's requirement that
these properties be writable via CSS.

This matches the SVG2 geometry-as-CSS requirement. VeKTor applies it; resvg
skips it. Oracle-divergence test cases for geometry-via-CSS are recorded in
`expected.toml` as deferred / wontfix, because VeKTor's behavior is
spec-correct and resvg's is the outlier.

### Decision 3 — `@media` type matching: screen and all apply, print dropped, unknown is forward-compat all

VeKTor renders to a screen-like surface. `@media screen` and `@media all` rules
(and rules with no media qualifier) are processed; `@media print` rules are
dropped. Any unrecognised media type or media-feature expression is treated as
`all` (conservative forward-compatibility, matching browser behavior).

Media features (`(min-width: …)`, `(prefers-color-scheme: …)`, etc.) are
out of scope entirely — neither parsed nor evaluated.

## Consequences

- **Behavior change for existing callers**: SVG documents that carry `<style>`
  blocks and were previously parsed without CSS will now have their author CSS
  applied. Callers that relied on `<style>` being dropped must opt out explicitly
  with `css = CssPolicy.None`.

- **AndroidSVG parity restored**: inline `<style>` blocks, `style=""` attributes,
  complex selectors, attribute selectors, `:first-child`, CSS `transform`, CSS
  geometry, and `@media screen/all` all match AndroidSVG's behavior as of
  STR-1.

- **External/linked CSS remains unsupported**: `@import`, `<?xml-stylesheet?>`,
  and any form of external stylesheet reference are out of scope. VeKTor has no
  CSS resolver. This is an honest, documented gap — not an oversight.

- **Selector coverage gap — general sibling (`~`) and complex pseudo-classes**:
  The `~` general-sibling combinator is not supported (the parser drops selectors
  containing it). Only `:first-child` is implemented; all other pseudo-classes
  never match. These are documented gaps, not silent failures.

- **Cascade resolves once at parse time**: incremental re-cascade on document
  mutation is not supported. If a caller mutates the `SvgDocument` after parse
  (via `SvgDocument.set`), the cascade is not re-run. This is consistent with
  the `ProjectionCache` design and the batch-edit model.

- **`CssPolicy.None` is the backward-compat escape hatch**: callers that need
  the pre-STR-1 contract (no author CSS, `<style>` logged as `Info` and
  discarded) pass `css = CssPolicy.None` to `Parse.parse`. `SvgParser`'s
  internal default also remains `None` for call sites that bypass the public
  `parse` function directly.

## Amendment — 2026-12-24

- **Elements that are no stylable node of the tree take their rules while they
  are read.** These are gradients, gradient stops, `<solidColor>`, text runs, and
  the filter primitives with a colour. They use the matching and ordering code of
  the cascade. When a `<style>` block comes after such an element, the tree is
  built a second time, with all rules known. The cascade over the nodes still runs
  once, after the walk (Decision 1).
- **`!important` is honoured** in rules and in `style=""`.
- **`initial`, `unset`, `revert` and `revert-layer` clear a property**, as
  `inherit` does. So `initial` on an inherited property takes the value of the
  parent, not the initial value.

## Amendment — 2026-12-27

- **Media conditions are checked, against a situation the caller can choose**
  (replaces Decision 3). `CssPolicy.Inline` stands for a screen in light mode with
  the size of the drawing. `CssPolicy.Inline(media = MediaSituation(…))` takes
  print, dark mode and another size. For that, `CssPolicy` is a class now and no
  longer an enum.
- **They are checked once, at parse time** (Decision 1 stays). The document keeps
  no conditions, so another situation means parsing the file again.
- **The size of the drawing** is the `width` and `height` of the root `<svg>`, else
  that of its `viewBox`. When the root has only one of the two, the `viewBox` gives
  the aspect. A percentage counts as not given. An `em` is measured with the font
  size from the root's own attributes and `style`, not from `<style>` rules, because
  those can depend on the answer.
- **What is read:** the media types (one other than `all`, `screen` and `print` is
  false), `width` and `height` with `min-` and `max-` in absolute units and `em`,
  `orientation` and `prefers-color-scheme`, combined with `not`, `only`, `and` and
  commas. The `media` attribute of `<style>` follows the same rules; it had no effect
  before.
- **A condition that can't be checked is false, also behind `not`**, and its rules are
  skipped with one warning. Before, they applied. The combinations follow Media
  Queries 4: when one entry of the list is true, or when `print and (min-resolution: 2dppx)`
  is false because the situation is a screen, the rest doesn't matter and there is no
  warning.
- **The rules in other at-rule blocks**, such as `@supports` and `@layer`, still apply
  as if they stood outside the block.
