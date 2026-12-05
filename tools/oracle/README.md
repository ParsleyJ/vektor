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

## Untrusted input

Fixtures are treated as hostile: each page runs with JavaScript off, service
workers blocked, the context offline, every request except the fixture itself
aborted (this also covers `file://` subresources, so an SVG cannot read other
local files), and in-browser DNS disabled via `--host-resolver-rules` (stops
navigations/preconnects that open sockets before request interception).
Chromium's process sandbox is enabled explicitly (`chromium_sandbox=True`;
Playwright otherwise passes `--no-sandbox`). There is no fallback: on Linux the
sandbox can refuse to start as root or in containers without user namespaces,
so run the oracle as a non-root user in such images rather than disabling it.
Symlinked `.svg`/`.png` files, or any resolving outside `--svg-root`, are
skipped so a hostile corpus cannot redirect reads or writes. Fixtures render from a temp copy, so
relative references to `--svg-root` siblings never resolve (vendored corpora
only carry such refs in non-loading `<h:link>` metadata).

`check_sandbox.py` renders hostile SVGs (inline script, `onload`, remote
image/stylesheet/`@import`, `<meta>` refresh, `file://` image and iframe outside
the root, symlinked or hardlinked PNG) and exits non-zero if any takes effect
(script cases must match the plain green square, load cases the same SVG aimed
at dead targets) or the local listener accepts any TCP connection. It does not
detect a launch without the process sandbox; keep `chromium_sandbox=True`. Run it after touching the
browser setup:

```sh
python3 check_sandbox.py --chrome <chromium>   # default: the pinned build
```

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
