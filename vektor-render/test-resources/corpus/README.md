# Chromium-oracle corpora

Additional SVG parity fixtures whose reference PNGs are rasterized by **Chromium**
(see `tools/oracle/` and `docs/adr/0022`), complementing the resvg-suite submodule.
Each `<name>.svg` pairs with a sibling `<name>.png`; `corpus/<name>-expected.toml`
holds per-fixture SSIM floors. Driven by `*CorpusSuiteTest` via `runCorpusSuite`.

Unlike the resvg suite, these PNGs are **committed** (not submodule-fetched), so no
`git submodule update` is needed for them.

| Corpus | Source | License | Kind | Render size |
|---|---|---|---|---|
| `charm/` | [charm-icons](https://github.com/jaynewey/charm-icons) | MIT | breadth — real-world line icons | `square:256` |
| `wpt/` | [web-platform-tests](https://github.com/web-platform-tests/wpt) `/svg` | BSD-3 | diagnostic — one feature per file | intrinsic, ≥128 |
| `wikimedia/` | [Commons Category:Valid SVG](https://commons.wikimedia.org/wiki/Category:Valid_SVG) | CC0 / public domain | breadth — real-world maps, diagrams, illustrations | intrinsic, ≥128 |

## Provenance / modifications

- **charm/** — 30 icons sampled deterministically from `icons/`. Each vendored SVG
  is modified: `currentColor` recolored to `#3366cc` so the luma×alpha SSIM metric
  is non-vacuous (black content is invisible to it — see `RESVG_SUITE_PIN.md`). MIT
  permits modification; attribution retained in `NOTICE`.
- **wpt/** — a curated slice of `/svg` reftests across `shapes`, `painting`,
  `pservers`. Reftest `<metadata>` is visually inert and kept as-is. Fixtures whose
  oracle PNG is near-blank under luma×alpha (e.g. `r=0` renders-nothing tests,
  black-only inheritance tests) were excluded.
- **wikimedia/** — 21 unmodified files selected via the MediaWiki API: licence
  CC0 or public domain only (extmetadata), ≤ 2 MB each; flags, coats of arms,
  seals, logos and trademark-like art excluded, as are files with `<script>`,
  `on*=` handlers, `foreignObject`, non-fragment `href`s, embedded images or text
  (fonts are not pinned). Per-file provenance in `NOTICE`. Fixtures whose oracle PNG
  is near-blank under luma×alpha (black-only line art), clipped by a missing size, or
  over 5000 px wide were dropped after rendering. `sam-loyd-s-trick-donkeys` renders
  visibly wrong in VeKTor (SSIM 11) and is kept, tagged `"fail"` (issue #358).

Floors are pinned from a measured VeKTor build and enforced — see
`tools/oracle/ORACLE_PIN.md` (§ Floors: pinned and enforced).

## Considered, not vendored

- **W3C SVG 1.1 test suite** (also `svg/import` in web-platform-tests): files carry a W3C
  "All Rights Reserved" / no-derivatives notice. The `wpt/` slice stays as it is and is
  not widened (maintainer ruling 2026-12-06).
- **Wikimedia Commons Category:Large_SVG_files**: superseded by Category:Valid SVG.
- **KDE oxygen-icons**: not vendored; no decision recorded (LGPL licence, to be verified
  from the tarball's COPYING files before any use).
