# Custom fixtures

Hand-authored fixture set that exercises SVG Tiny 1.2 features against a
resvg v0.47 CLI oracle. Used by `CustomFixtureSuiteTest`.

Unlike the `resvg-suite/` submodule (which runs the full W3C-adjacent corpus)
and the `smoke/` set (which validates the harness itself), these fixtures exist
specifically to prove that SVG Tiny 1.2 features parse through and render correctly
at the same fidelity as resvg — as a per-feature acceptance gate.

## What's here

| SVG | PNG | Expected behavior |
|---|---|---|
| `view/view-inert.svg` | `view/view-inert.png` (500×500, two flat rects) | **pass at SSIM ≥ 90** — proves `<view>` is inert in the default render: the element is parsed but does not suppress or alter the shapes in a plain (non-fragment) rasterization |

## Features NOT covered here (unit-test-only)

The following SVG Tiny 1.2 features are verified by unit tests only because no CLI
renderer (resvg, Chrome, Firefox) supports them — using one as an oracle would
validate the wrong behaviour.

* **`vector-effect="non-scaling-stroke"`** — resvg v0.47 does **not**
  honour this attribute: under `transform="scale(10)"` it renders the stroke at
  the scaled width (~100 px) rather than the authored device width (~10 px).
  Confirmed by measurement. Acceptance is via `VectorEffectParseTest` T6, which
  asserts that the projected `ResolvedStroke.width` equals authored ÷
  accumulated-scale (e.g. authored 2 ÷ scale(4) → projected 0.5).
* **`<solidColor>`** — SVG Tiny 1.2 paint server; no CLI renderer
  implements it. Tested in unit tests that verify parse + paint resolution.
* **`viewport-fill` / `viewport-fill-opacity`** — SVG Tiny 1.2
  presentation attributes; no CLI renderer supports them. Tested in
  `ViewportFillRenderTest` headless unit tests.

## How to regenerate the oracle PNGs

The PNG files are **not** produced by VeKTor's rasterizer — they are
ground-truth expected outputs authored by resvg v0.47. Regenerate them with:

```sh
cd feature-rasterize/test-resources/custom-fixtures

resvg --width 500 --height 500 \
  view/view-inert.svg \
  view/view-inert.png
```

The `--width 500 --height 500` flags set the render canvas; no background
colour flag is passed, so the background is transparent (matching VeKTor's
`rasterize()` default). Do **not** add `--background`.

After regeneration, re-run `./gradlew :feature-rasterize:jvmTest --tests "*CustomFixtureSuiteTest*"`
and update the SSIM floors in `CustomFixtureSuiteTest.kt` if the scores change.
