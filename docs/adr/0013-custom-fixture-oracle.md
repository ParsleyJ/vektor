# ADR-0013 — Custom fixture oracle and unit-test-only acceptance

- Status: Accepted (2026-06-27)
- Deciders: ParsleyJ

## Context

The VeKTor conformance strategy (established since the first pipeline tests) uses
resvg as the pixel oracle: for each SVG fixture the suite runs resvg and VeKTor
against the same input and asserts pixel-identical output. This is robust for
features that resvg implements, but creates a gap for SVG Tiny 1.2 properties that
resvg v0.47 does not implement.

The tiny-4 batch (issues #224–#227) exposes three such gaps:

- `<solidColor>` (SVG Tiny 1.2 §11.8): resvg v0.47 does not render it.
- `viewport-fill` / `viewport-fill-opacity` (SVG Tiny 1.2 §11.12): resvg v0.47
  does not render it.
- `vector-effect="non-scaling-stroke"` (SVG Tiny 1.2 §15.7): resvg v0.47 does not
  implement this effect.

For `<view>` (#224), the situation is different: resvg IS capable of rendering an
SVG document that contains a `<view>` element as-is (the `<view>` element itself is
inert in a plain render with no view-fragment selector). A custom resvg fixture can
therefore serve as an oracle for the `<view>` parse + index path, even though
resvg's own view-fragment rendering is out of scope.

Two design questions arise:

1. **Where do custom (hand-authored) resvg fixtures live**, and how does the test
   runner discover them?
2. **How are features that resvg does not implement accepted**, given that no
   pixel-oracle comparison is possible?

## Decision

### Decision 1 — Custom fixtures under `vektor-render/test-resources/custom-fixtures/`

Hand-authored SVG fixtures that exercise features not covered by the resvg
conformance suite are placed under
`vektor-render/test-resources/custom-fixtures/`. The test class
`CustomFixtureSuiteTest` walks this directory and runs the same resvg-oracle
comparison for each fixture it finds. This mirrors the conformance-suite structure
while keeping hand-authored fixtures in a clearly separate directory.

Custom fixtures are used for features that resvg implements but that the upstream
conformance suite does not cover — specifically, features where VeKTor's behavior
can still be validated against resvg pixel output.

### Decision 2 — Unit-test-only acceptance for features resvg does not implement

For features that resvg v0.47 does not implement, no pixel-oracle comparison is
possible. Acceptance is provided by unit tests in the relevant module (`vektor-core`
or `vektor-parser`) that verify:

- Parse round-trips (attributes map to the expected model fields).
- Projection behavior (the render-tree node carries the expected values).
- Rendering behavior (the canvas receives the correct draw calls, or the correct
  paint/stroke values are emitted).

These unit tests are the authoritative acceptance path for the three non-resvg
features in the tiny-4 batch:

| Feature | resvg v0.47 | Acceptance path |
|---|---|---|
| `<solidColor>` | Not implemented | Unit tests in `vektor-core` / `vektor-parser` |
| `viewport-fill` / `viewport-fill-opacity` | Not implemented | Unit tests in `vektor-core` / `vektor-parser` |
| `vector-effect="non-scaling-stroke"` | Not implemented | Unit tests in `vektor-core` / `vektor-parser` |
| `<view>` + `rasterize(viewId=…)` | Inert in resvg (element present but ignored) | Custom resvg fixture in `custom-fixtures/` |

### Decision 3 — AndroidSVG is not used as a pixel oracle

AndroidSVG is the only renderer in the Tiny-1.2 trio that implements all four
features. However, AndroidSVG's rasterization stack (Android Canvas / Bitmap) is
not available in the JVM test environment without an Android emulator, and its
pixel output is not identical to VeKTor's Skiko-backed renderer. AndroidSVG
correctness is therefore treated as a reference for SVG semantics, not as a
pixel oracle. The unit-test acceptance path encodes the semantic expectations
derived from the SVG Tiny 1.2 specification and AndroidSVG behavior.

## Consequences

- **`<view>` has a resvg custom fixture.** The fixture confirms that a document
  containing a `<view>` element is parsed, indexed, and rendered correctly when
  no view-id is supplied to `rasterize` (the `<view>` is inert). The
  `rasterize(viewId=…)` path is covered by unit tests, not by a resvg fixture,
  because resvg's own view-fragment rendering is not a target oracle.

- **`<solidColor>`, `viewport-fill`, and `non-scaling-stroke` have no resvg
  fixture.** Their acceptance is entirely via unit tests. Future resvg versions
  that add these features would allow upgrading to pixel-oracle fixtures; the
  unit tests remain as regression locks regardless.

- **`custom-fixtures/` grows independently of the conformance suite.** New
  features that resvg implements but the upstream suite does not cover can add
  fixtures here without touching the conformance-suite fixture set.

- **Unit-test-only acceptance carries a known risk.** The unit tests assert VeKTor's
  behavior matches the SVG Tiny 1.2 specification as interpreted by the implementer.
  There is no independent oracle to detect a mis-specification. AndroidSVG behavior
  is used informally as a cross-check during implementation but is not machine-verified.
