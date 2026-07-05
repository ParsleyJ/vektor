# tools/oracle — Chromium SVG oracle

Rasterizes a directory of `.svg` fixtures to sibling `.png` reference images used
by VeKTor's `corpus/` parity suites. This is the "reference renderer" of issue
#127: feed curated SVG corpora through a trusted renderer, commit the PNGs, and
score VeKTor against them with the existing SSIM harness.

- **What / why / pin:** see [`ORACLE_PIN.md`](./ORACLE_PIN.md).
- **Renderer:** Chromium via Playwright (Skia-based → agrees with resvg/VeKTor).
- **Determinism:** PNGs are committed; CI never runs a browser.

## Usage

```sh
pip install -r requirements.txt
python3 render_oracle.py --svg-root <dir> --mode square:256          # icons
python3 render_oracle.py --svg-root <dir> --mode intrinsic --min-size 128  # W3C/WPT tests
```

`--mode square:N` fits the viewBox into an N×N canvas; `--mode intrinsic` uses
the SVG's own width/height, upscaled to at least `--min-size` on the short side.
Existing PNGs are skipped unless `--overwrite` is passed.

## Adding a corpus

1. Vendor `.svg` files under `vektor-render/test-resources/corpus/<name>/`
   (copy, don't submodule — PNGs must sit beside their SVGs). Record provenance
   + license in `NOTICE` and a corpus `README.md`.
2. Generate PNGs with `render_oracle.py`.
3. Drop fixtures whose oracle PNG is near-blank under luma×alpha (black-only or
   render-nothing tests are vacuous for this metric).
4. Add `corpus/<name>-expected.toml` (provisional floors) and a
   `<Name>CorpusSuiteTest` that calls `runCorpusSuite(...)`.
5. Pin floors and flip `ENFORCE_FLOORS` per `ORACLE_PIN.md`.
