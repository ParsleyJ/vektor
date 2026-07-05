# Chromium oracle pin

The `corpus/` parity suites (charm-icons, WPT) score VeKTor against reference
PNGs rasterized by **Chromium**, not resvg. This file pins the renderer so the
committed PNGs stay reproducible.

## Why Chromium

Chromium rasterizes SVG through **Skia** — the same lineage as resvg's
**tiny-skia** and VeKTor's **Skiko**. Measured against the pinned
resvg-test-suite, Chromium agrees with resvg's shipped PNGs at a **median
luma×alpha SSIM of 1.000** over a substantial-ink sample (26/28 fixtures ≥ 0.99),
including gradients, patterns, feGaussianBlur and feTurbulence. So Chromium
generates references that keep tight SSIM floors intact while covering features
resvg does not. A non-Skia renderer (librsvg/Cairo, Gecko) would inject
anti-aliasing divergence and force loose floors. See `docs/adr/0022`.

## Pinned renderer

| Field | Value |
|---|---|
| Renderer | Chromium (Playwright bundle) |
| Build | `chromium-1194` (`/opt/pw-browsers/chromium-1194/chrome-linux/chrome`) |
| Flags | `--force-color-profile=srgb --disable-lcd-text`, `device_scale_factor=1` |
| Background | transparent (`omit_background`) |
| Load path | size-forced SVG written to a temp file, loaded via `file://` (XML/SVG parser) |

The reference PNGs are **committed** next to their SVGs, so CI never runs a
browser — determinism lives in this pin, not the CI environment.

## Fonts

Text fixtures depend on the font stack. This first slice is font-free
(geometry/paint only), so no fonts are pinned yet. When a text-bearing corpus is
added, pin the font set here (reuse `resvg-suite/fonts/`) and inject it into
Chromium via fontconfig, or oracle and VeKTor text will diverge regardless of
correctness.

## How to (re)generate

```sh
pip install -r tools/oracle/requirements.txt   # playwright, pillow
# icons: fit viewBox into a square canvas
python3 tools/oracle/render_oracle.py \
  --svg-root vektor-render/test-resources/corpus/charm --mode square:256 --overwrite
# WPT: render at each test's intrinsic size (upscaled to >= 128 short side)
python3 tools/oracle/render_oracle.py \
  --svg-root vektor-render/test-resources/corpus/wpt --mode intrinsic --min-size 128 --overwrite
```

After bumping the Chromium build, regenerate and re-pin floors (the ratchet
below); a Skia bump may shift a fixture by an SSIM point or two.

## Ratchet: pinning real floors

Corpus floors ship **advisory** (`ENFORCE_FLOORS = false` in the corpus tests):
the harness gates structure (parse/render/dimensions) but only reports SSIM-floor
misses, because the parity build cannot run in every environment. To pin:

1. On a host that builds `:vektor-render`, run the corpus tests and read the
   `[corpus:* ADVISORY]` lines (and/or a score probe) for real VeKTor-vs-Chromium
   scores.
2. Edit `corpus/charm-expected.toml` / `corpus/wpt-expected.toml` to
   `floor(liveScore) − MARGIN` (same policy as `RESVG_SUITE_PIN.md`); set
   VeKTor-gap fixtures (e.g. WPT `marker-*`) to `"skip"`/`"fail"`.
3. Flip `ENFORCE_FLOORS = true` in `CharmCorpusSuiteTest` / `WptCorpusSuiteTest`.
