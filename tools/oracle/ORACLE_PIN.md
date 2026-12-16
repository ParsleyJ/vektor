# Chromium oracle pin

The `corpus/` parity suites (charm-icons, WPT, Wikimedia) score VeKTor against reference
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
anti-aliasing divergence and force loose floors. See [ADR-0022](../../docs/adr/0022-chromium-oracle-and-svg-corpora.md).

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

### Deviation: `wikimedia/`

The `corpus/wikimedia/` references were rendered with the **macOS** build of
`chromium-1194` (Playwright 1.56, `chrome-mac/Chromium.app`), not the pinned Linux
build, because that build was not available on the rendering host. The flags,
background and load path were the same. macOS Chromium renders fonts differently
from Linux, so this corpus contains no text (files with `<text>`/`<tspan>` were
excluded). `check_sandbox.py` passed against that build before rendering.
Re-rendering these references with the pinned Linux build requires re-pinning the
wikimedia floors.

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
# Wikimedia: same intrinsic mode
python3 tools/oracle/render_oracle.py \
  --svg-root vektor-render/test-resources/corpus/wikimedia --mode intrinsic --min-size 128 --overwrite
```

On macOS, point `--chrome` at the Playwright 1.56 `chromium-1194` Mac build. This
is the build the `wikimedia/` references were rendered with (see § Deviation):

```sh
python3 tools/oracle/render_oracle.py \
  --chrome ~/Library/Caches/ms-playwright/chromium-1194/chrome-mac/Chromium.app/Contents/MacOS/Chromium \
  --svg-root vektor-render/test-resources/corpus/wikimedia --mode intrinsic --min-size 128 --overwrite
```

After bumping the Chromium build, regenerate and re-pin floors (the ratchet
below); a Skia bump may shift a fixture by an SSIM point or two.

## Floors: pinned and enforced

Corpus floors are **pinned from a measured VeKTor-vs-Chromium build** and enforced
(`ENFORCE_FLOORS = true` in all three corpus tests: charm, wpt, wikimedia); below-floor fixtures now fail the
build. Measured on macOS Skiko against the committed Chromium PNGs; the 1–2 point
margins absorb cross-platform Skia AA drift (geometry/paint fixtures are stable).

- **charm** — single floor **95** (measured range 97.18 .. 100.00). Homogeneous
  corpus (30 thin-stroke line icons, one rendering path), so a regression moves the
  icons together; a per-icon floor would only add churn.
- **wpt** — per-feature floors at `floor(score) − MARGIN` (MARGIN 1 for score ≥ 99
  else 2). `<marker>` renders correctly (89.6 .. 100.00) — it is **not** deferred,
  contrary to the earlier assumption. This corpus surfaced two feature gaps that
  rendered visibly wrong (~84–86); both were fixed and are now pinned at 99:
  - `pservers/gradient-transform-01/02` — non-invertible `gradientTransform` now
    falls back to the paint's fallback color (SVG `<paint>` fallback support).
  - `shapes/ellipse-03/06` — SVG2 `rx`/`ry: auto` ellipse radii now resolve to the
    other axis.

### Re-pinning (after adding or regenerating fixtures)

1. Flip `ENFORCE_FLOORS = false` in the affected corpus test and run it on a host
   that builds `:vektor-render`; read the `[corpus:* ADVISORY]` table (also in the
   jvmTest result XML `<system-out>`) for real VeKTor-vs-Chromium scores.
2. Edit `corpus/charm-expected.toml` / `corpus/wpt-expected.toml` /
   `corpus/wikimedia-expected.toml` to
   `floor(liveScore) − MARGIN` (same policy as `RESVG_SUITE_PIN.md`); tag a
   visibly-wrong feature gap `"fail"` (only when its score is safely below 90 — the
   `"fail"` sentinel fires at ≥ 90).
3. Flip `ENFORCE_FLOORS = true` again.
