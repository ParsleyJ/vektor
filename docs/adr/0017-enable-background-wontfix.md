# ADR-0017 — `enable-background` / `BackgroundImage` inputs: wontfix

- Status: Accepted (2026-07-02); amended by [ADR-0037](0037-custom-shaders-and-backdrop-roots.md):
  `enable-background="new"` marks backdrop roots for shader effects; the filter inputs stay
  wontfix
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

When the filter graph (#196) resolves primitive `in`/`in2` references, the
`BackgroundImage` and `BackgroundAlpha` keywords are treated as
**non-existent references**: Filter Effects Level 1 removed the keywords, and
its §9.4 rule for a reference that does not match any result is "as if no
value were specified" — i.e. the **default input chain** (previous primitive's
output, or SourceGraphic for the first primitive). A `Warning`-severity issue
is reported through the usual sink.

This also matches the resvg oracle: in
`filters/enable-background/filter-on-shape.svg` an
`<feOffset in="BackgroundImage">` visibly offsets the SOURCE graphic in the
reference PNG (VeKTor scores 100.00 with the default-input fallback and 89.75
with a transparent-black fallback, which was this ADR's original wording —
corrected during FLT-1 implementation when the graph made the difference
observable).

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
- FLT-1's input model needs no dedicated arm for the background keywords —
  they route through the same unknown-reference fallback as any other
  unresolvable `in` name.
