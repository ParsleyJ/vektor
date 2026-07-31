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

## Provenance / modifications

- **charm/** — 30 icons sampled deterministically from `icons/`. Each vendored SVG
  is modified: `currentColor` recolored to `#3366cc` so the luma×alpha SSIM metric
  is non-vacuous (black content is invisible to it — see `RESVG_SUITE_PIN.md`). MIT
  permits modification; attribution retained in `NOTICE`.
- **wpt/** — a curated slice of `/svg` reftests across `shapes`, `painting`,
  `pservers`. Reftest `<metadata>` is visually inert and kept as-is. Fixtures whose
  oracle PNG is near-blank under luma×alpha (e.g. `r=0` renders-nothing tests,
  black-only inheritance tests) were excluded.

Floors are **advisory** until pinned against a real VeKTor build — see
`tools/oracle/ORACLE_PIN.md` (§ Ratchet).
