# ADR-0022 — Chromium as a second pixel oracle; charm-icons + WPT corpora

- Status: Accepted (2026-07-05)
- Deciders: ParsleyJ

## Context

The parity suite scores VeKTor against **resvg**'s reference PNGs (ADR since the
first pipeline tests). resvg is a tight oracle: its rasterizer, **tiny-skia**, shares
Skia lineage with VeKTor's **Skiko**, so agreement clusters at 99.x SSIM. But resvg
is a *single, partial* implementation — it renders nothing for features it lacks
(e.g. `pattern overflow=visible`), and the resvg-test-suite is a fixed corpus.
Issue #127 asks to widen coverage by feeding more SVG corpora through a "trusted
renderer" to generate reference PNGs.

ADR-0013 (Decision 3) previously rejected a *second* pixel oracle: AndroidSVG's
output "is not identical to VeKTor's Skiko-backed renderer," so it was demoted to a
semantic reference. That reasoning is renderer-specific, and it does not generalize
to every candidate.

An experiment measured Chromium against resvg's shipped PNGs on the pinned
resvg-test-suite (same luma×alpha SSIM the harness uses):

- Substantial-ink passing fixtures: **median SSIM 1.000**, 26/28 ≥ 0.99, one outlier
  (`preserveAspectRatio=…-slice`, a genuine semantic disagreement, not AA).
- Gradients, patterns, feGaussianBlur, feTurbulence all agree at 0.98–1.00.
- Coverage wins exist but are narrow (e.g. `pattern overflow=visible`: resvg blank,
  Chromium renders); most resvg "fail"/"skip" fixtures are VeKTor gaps, not resvg gaps.

The reason: **Chromium rasterizes SVG through Skia** — the same lineage as tiny-skia
and Skiko. So the AA-divergence objection in ADR-0013 Decision 3 does **not** apply to
Chromium (it *does* apply to librsvg/Cairo or Gecko).

## Decision

### Decision 1 — Chromium is an approved pixel oracle

Chromium (Playwright bundle, pinned build) may serve as a pixel oracle for parity
fixtures. This narrows — does not overturn — ADR-0013 Decision 3: a second oracle is
acceptable when it shares VeKTor's Skia rasterization lineage. `tools/oracle/render_oracle.py`
generates the reference PNGs; `tools/oracle/ORACLE_PIN.md` pins the build, flags, and
font policy. PNGs are committed, so CI never runs a browser.

### Decision 2 — Two vendored corpora under `test-resources/corpus/`

- **charm-icons** (MIT) — a *breadth* corpus of real-world line icons; proves VeKTor
  renders ordinary icons like a browser. `currentColor` is recolored to `#3366cc` in
  the vendored SVGs so the luma×alpha metric is non-vacuous.
- **WPT `/svg`** (BSD-3) — a *diagnostic*, one-feature-per-file corpus; the
  actively-maintained W3C conformance successor to the 2011 suite.

Corpora are **copied** (not submoduled) because oracle PNGs must sit beside their
SVGs. Each has a `corpus/<name>-expected.toml` manifest and a `*CorpusSuiteTest`
reusing the existing `runSuite` harness. They are independent of the resvg
`expected.toml` acceptance gate.

### Decision 3 — Floors ship advisory; structure gates immediately

Corpus SSIM floors are transitively grounded (VeKTor ≈ resvg ≈ Chromium) but not yet
measured against VeKTor directly, because the parity build cannot run in every
environment. So `runCorpusSuite` gates **structure** (parse/render/dimensions) now and
treats SSIM floors as **advisory** (`ENFORCE_FLOORS = false`) until a build host pins
them via the ratchet in `ORACLE_PIN.md`.

## Consequences

- New features that resvg lacks but a browser renders can now be pixel-tested
  (Decision 1), instead of falling back to unit-test-only acceptance (ADR-0013 D2).
- Real-world corpora catch regressions and build confidence but do **not** localize a
  failure to one feature (an icon exercises many at once); WPT keeps one-feature
  diagnosis. The two kinds live in separate suites with separate floor policy.
- "More complete" is directional: Chromium renders *fewer* external-file refs than
  resvg (sandbox), so it is not a strict upgrade — resvg stays the primary oracle.
- Determinism now depends on a pinned Chromium build + font stack (`ORACLE_PIN.md`),
  a new maintenance surface alongside the resvg-suite SHA pin.

## Amendment — 2026-12-07

The decisions above are kept as written; the state has since moved on:

- There are now **three** vendored corpora: `charm/`, `wpt/` and `wikimedia/`.
- The [corpus source list](../../vektor-render/test-resources/corpus/README.md) includes
  the W3C SVG 1.1 Second Edition Test Suite as an external reference only. No W3C suite
  files are vendored; the existing `wpt/` and `wikimedia/` sets are not expanded.
- Floors are **enforced** (`ENFORCE_FLOORS = true` in all three corpus tests), superseding
  Decision 3's advisory phase.
- `wikimedia/` is drawn from Commons Category:Valid SVG, CC0 / public domain only,
  ≤ 2 MB per file. Its references were rendered with the macOS `chromium-1194` build, a
  deviation from the Linux pin (see `tools/oracle/ORACLE_PIN.md` § Deviation).
- Oracle sandbox hardening is tracked in #356.
