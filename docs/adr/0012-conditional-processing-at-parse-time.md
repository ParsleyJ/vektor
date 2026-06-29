# ADR-0012 — Conditional processing resolved at parse time

- Status: Accepted (2026-06-27)
- Deciders: ParsleyJ

## Context

SVG 1.1 §5.8.1 defines three conditional-processing attributes —
`requiredFeatures`, `requiredExtensions`, `systemLanguage` — and the `<switch>`
element that uses them to select content branches at render time. AndroidSVG (the
VeKTor feature-parity target) supports `<switch>` and the two feature/language
attributes (extensions always fail; `requiredFeatures` matched against a known-set
of SVG 1.1 feature strings).

VeKTor previously dropped `<switch>` as an unknown element (the whole subtree
was discarded regardless of conditions), and ignored the three conditional
attributes on all other elements.

Two design questions arise once conditional processing is introduced:

1. **When** should evaluation happen — at parse time or at render/projection time?
2. **What** model node should `<switch>` lower to, and where should the
   conditional-attribute data live?

### Why parse time (not render time)?

- `renderTree` carries no parse configuration; conditional evaluation would
  require threading `systemLanguages` through every projection stage, or adding
  it to a new config object visible to the render pipeline — a large cross-cutting
  change.
- Parse-time resolution is the same pattern as CSS cascade (ADR-0011): the
  downstream model and render pipeline operate on resolved values only.
- A prune that runs after the CSS cascade but before `Build.document` fits
  cleanly in the existing `SvgParser.parse()` pipeline.

### Why lower `<switch>` to `SvgG`, not a new sealed subtype?

Adding a `SvgSwitch` subtype to the sealed `SvgNode` hierarchy requires updating
every exhaustive `when` in the codebase. Because `<switch>` is fully resolved at
parse time, the output model carries no trace of the switch element — it is
equivalent to a transparent group holding the winning child, matching how resvg
renders it (resvg output for `<switch>` is indistinguishable from a `<g>`).

### Why a side-map on `ParseContext`, not new node fields?

Adding `requiredFeatures`, `requiredExtensions`, `systemLanguage` fields to every
node type that can carry them would widen `SvgNode`, require serialization and
copy plumbing, and leak a parse-time concern into the core model that is unused
after the prune. The CSS `matchKeys` side-map (ADR-0011) established this pattern:
data needed only during the one parse-time pass is kept in a `NodeId`-keyed map on
`ParseContext`, not on the node itself.

## Decision

### Decision 1 — Resolve at parse time, after the CSS cascade

`applyConditionalProcessing` runs as a structural prune in `SvgParser.parse()`,
after `applyCssCascade` and before `Build.document`. This ordering ensures:

- CSS declarations (e.g. `display: none` via `<style>`) are applied before the
  conditional prune reads the tree — the order matches what authors expect.
- `ExpandUses` and all projection/render stages operate on an already-pruned tree.

### Decision 2 — `<switch>` lowers to a transparent `SvgG`

`parseSwitch` produces a `SvgG` and registers its `NodeId` in
`ParseContext.switchGroups`. `applyConditionalProcessing` gives switch groups
first-passing-child semantics; non-switch groups are left untouched. No new
`SvgNode` sealed subtype is introduced.

### Decision 3 — Conditional attributes captured in a `NodeId` side-map

`ParseContext.conditionalAttrs` maps each element's `NodeId` to a
`ConditionalProcessing` value (sparse — only elements that carry at least one
conditional attribute are recorded). This mirrors `ParseContext.matchKeys` and
keeps the core model free of parse-only fields.

### Decision 4 — `systemLanguages` config param, default `["en"]`

The caller supplies a `List<String>` of BCP-47 language tags against which
`systemLanguage` attributes are matched. The default `["en"]` aligns with resvg's
`--languages en` oracle environment. Primary-subtag prefix matching is used
(case-insensitive): config entry `"en"` matches `"en"`, `"en-US"`, `"en-GB"`.

### Decision 5 — `requiredExtensions` non-empty always fails; `requiredFeatures` matched against a static set

VeKTor implements no SVG extensions; a non-empty `requiredExtensions` list always
evaluates to false, matching AndroidSVG parity. `requiredFeatures` is matched
against `SUPPORTED_SVG_FEATURES`, a best-effort set of SVG 1.1 §F.2 feature URIs
covering VeKTor's implemented subset; both canonical (`http://www.w3.org/TR/SVG11/`)
and legacy (`org.w3c.*`, `http://www.w3.org/TR/SVG/`) prefix forms are included.

### Decision 6 — Definitional elements are immune to outside-switch pruning

Outside a `<switch>`, conditional attributes on definitional elements (`<clipPath>`,
`<defs>`, `<symbol>`, gradients, `<filter>`, `<pattern>`) are ignored — they are
never pruned on the outside-switch path. This is grounded empirically in the resvg
oracle: with `--languages en`, resvg renders documents where a definitional element
carries `systemLanguage="ru-RU"` with the definition fully active (the referencing
element still resolves its paint/clip). Only directly-rendered elements (`<g>`,
shapes, `<use>`, `<image>`, `<text>`, and the root `<svg>`) are subject to
outside-switch conditional removal.

## Consequences

- **`<switch>` identity is not preserved in the model.** The output `SvgG` is
  indistinguishable from a plain group containing only the winning child. This
  matches the resvg oracle and is consistent with the parse-time-resolution design.

- **A failing root `<svg>` renders empty.** If the root element's own conditional
  attributes fail, `applyConditionalProcessing` returns a root with no children
  (blank canvas). This matches resvg's `on-svg.svg` oracle output.

- **`<tspan>` conditional processing is deferred.** `<tspan>` content is modeled
  as `SvgTextRun` (not a standalone `SvgNode`), so conditional attributes on
  `<tspan>` elements cannot be pruned by the current tree-walk pass. This is a
  documented gap, not a silent failure.

- **Nested `<switch>` works by construction but is untested.** Recursion into the
  winner of a switch group applies the same prune logic transitively, so nested
  switches are handled correctly. No fixture exists for this case.

- **AndroidSVG parity for `<switch>` and language/feature conditionals**: both
  `<switch>` collapse and standalone conditional pruning match AndroidSVG's
  behavior. Extension support remains an explicit gap in both renderers.

- **Known v1 narrow limitation — outside-switch prune recurses into definitional
  containers.** `applyConditionalProcessing` on the outside-switch path visits
  children of immune containers (`<defs>`, `<clipPath>`, `<symbol>`) and would
  prune a renderable child whose *own* `systemLanguage` attribute fails — even
  though resvg keeps the whole definitional subtree intact for `url()`/`<use>`
  resolution. No conformance fixture exercises this case (definitional elements
  in the suite do not carry inner elements with failing conditionals), so the
  mismatch is latent. Documented here; fix deferred to post-v1.

- **`systemLanguages` is exposed on the public `parse` function** (default `["en"]`).
  The default covers the conformance-suite oracle environment. Callers needing a
  different language environment pass `systemLanguages` to `parse()` directly.
