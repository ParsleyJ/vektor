# ADR-0017 — `enable-background` / `BackgroundImage` inputs: wontfix

- Status: Accepted (2026-07-02)
- Deciders: ParsleyJ
- Related: issue #216 (FLT-17), issue #196 (FLT-1 filter graph)

## Context

SVG 1.1 §14.4 defines `enable-background: new [<region>]`, which asks the
renderer to accumulate a separate **backdrop buffer** under an element's
subtree so that filters on descendant elements can read it through the
`in="BackgroundImage"` / `in="BackgroundAlpha"` filter-primitive inputs.

Issue #216 was filed to force a disposition (implement / partial / wontfix)
rather than as a feature commitment. The facts that drive the decision:

1. **The feature is dead in the spec.** `enable-background` is deprecated in
   SVG 2, and the `BackgroundImage`/`BackgroundAlpha` filter inputs were
   **removed entirely from Filter Effects Module Level 1** (the spec that
   supersedes SVG 1.1 filters). No modern browser implements them.
2. **resvg — our conformance oracle — does not implement it either.** The
   resvg-suite expected PNGs for `filters/enable-background/` capture resvg's
   *fallback* behaviour, not correct backgrounds; several fixture PNGs render
   exactly as if the property were absent.
3. **The architectural cost is the largest of any open filter item.** A
   correct implementation needs a second, accumulated offscreen ("what has
   been painted so far under the nearest `enable-background:new` ancestor")
   threaded through the entire render walk — a backdrop buffer Skia has no
   primitive for. That cost would buy ~21 fixtures of a feature the oracle
   itself does not honour.

## Decision

### Decision 1 — wontfix

VeKTor will **not** implement `enable-background` accumulation or real
`BackgroundImage`/`BackgroundAlpha` inputs. Issue #216 is closed as wontfix
with a pointer to this ADR.

### Decision 2 — spec-sanctioned fallback in the filter graph (FLT-1)

When the filter graph (#196) parses primitive `in`/`in2` references, the
`BackgroundImage` and `BackgroundAlpha` keywords are accepted and resolved to
**transparent black**, with a `Warning`-severity issue reported through the
usual sink. This is the fallback the Filter Effects spec prescribes for
unsupported background inputs, and it matches what resvg produces for the
`filters/filter/in=BackgroundAlpha-with-enable-background.svg` fixture
(probed SSIM 100.00 against the oracle without any special handling).

### Decision 3 — fixture disposition in `expected.toml`

The `filters/enable-background/` fixtures split by probed SSIM
(2026-07-02 probe, `ShapeFixtureScoreProbe`):

- **Graduate as regression sentinels** (live ≥ 95; VeKTor's
  ignore-the-property behaviour already matches the oracle's):
  `accumulate`, `filter-on-shape`, `new-with-invalid-region-1/2/3` (100.00),
  `new-with-region` (97.21), `stop-on-the-first-new-2` (95.25). These pins
  assert "both renderers ignore the feature the same way", not feature
  support.
- **Explicit `"skip"` with this ADR referenced** for the remaining fixtures
  (live 79.81–94.65): they diverge exactly where resvg's partial fallback
  differs from VeKTor's, and closing that gap is the work this ADR declines.

The `filters/filter/in=Background*` fixtures stay in FLT-1 (#196) scope: the
transparent-black stub of Decision 2 is expected to graduate some of them
when the graph lands.

## Consequences

- Any future request to support `enable-background` re-opens this ADR, not
  issue #216.
- The renderer keeps a single offscreen compositing model (saveLayer stack);
  no backdrop buffer is introduced on its behalf.
- FLT-1's input model carries a `TransparentBlack` input arm from day one, so
  the parser never has to special-case the background keywords.
