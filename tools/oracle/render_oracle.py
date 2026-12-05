#!/usr/bin/env python3
"""Chromium SVG oracle: rasterize a directory of `.svg` fixtures to sibling
`.png` reference images for VeKTor's parity suites.

Why Chromium: it rasterizes SVG through Skia — the same lineage as resvg's
tiny-skia and VeKTor's Skiko — so its output agrees with resvg at ~1.0 SSIM on
the pinned resvg-test-suite (median 1.000 over a substantial-ink sample) while
covering features resvg does not. See docs/adr/0022 and ORACLE_PIN.md.

The generated PNGs are COMMITTED alongside their SVGs; CI never runs a browser.
Reproducibility therefore lives in the pin (Chromium build + font stack in
ORACLE_PIN.md), not in the CI environment.

Usage:
    python3 render_oracle.py --svg-root <dir> --mode square:256
    python3 render_oracle.py --svg-root <dir> --mode intrinsic --min-size 128

Each `<dir>/**/<name>.svg` is rendered to `<dir>/**/<name>.png` (transparent
background, sRGB). `--mode square:N` fits the viewBox into an N x N canvas
(icons); `--mode intrinsic` uses the SVG's own width/height, upscaled uniformly
to at least `--min-size` on the short side (W3C/WPT one-feature tests).
"""
import argparse
import pathlib
import re
import sys
import tempfile

from playwright.sync_api import sync_playwright

# Pinned Chromium build shipped with Playwright in the VeKTor dev image.
# Keep in sync with tools/oracle/ORACLE_PIN.md.
DEFAULT_CHROME = "/opt/pw-browsers/chromium-1194/chrome-linux/chrome"

_SVG_TAG = re.compile(r"<svg\b[^>]*>", re.IGNORECASE | re.DOTALL)
_DIM = re.compile(r'\b(width|height)\s*=\s*"([0-9.]+)(?:px)?"', re.IGNORECASE)


def intrinsic_size(svg_text, fallback=256):
    """Read width/height off the root <svg>; fall back when absent/non-numeric."""
    m = _SVG_TAG.search(svg_text)
    if not m:
        return fallback, fallback
    dims = {k.lower(): float(v) for k, v in _DIM.findall(m.group(0))}
    w = dims.get("width", fallback)
    h = dims.get("height", fallback)
    return w, h


def target_size(svg_text, mode, min_size):
    """Canonical (W, H) render dimensions for a fixture under `mode`."""
    if mode.startswith("square:"):
        n = int(mode.split(":", 1)[1])
        return n, n
    w, h = intrinsic_size(svg_text)
    short = min(w, h)
    scale = (min_size / short) if short and short < min_size else 1.0
    return round(w * scale), round(h * scale)


def force_root_size(svg_text, w, h):
    """Rewrite the root <svg> to render into a w x h box, preserving viewBox."""
    m = _SVG_TAG.search(svg_text)
    if not m:
        return svg_text
    tag = re.sub(r'\s(width|height)\s*=\s*"[^"]*"', "", m.group(0), flags=re.IGNORECASE)
    tag = tag[:-1] + f' width="{w}" height="{h}">'
    return svg_text[: m.start()] + tag + svg_text[m.end() :]


def render(page, svg_text, w, h, tmp_dir):
    """Screenshot the SVG at exactly w x h on a transparent canvas.

    The size-forced SVG is written to a temp `.svg` and loaded via `file://`
    so Chromium parses it with the XML/SVG parser — the same path resvg and
    VeKTor take. (Embedding inline in an HTML page instead routes through the
    HTML parser, whose foreign-content rules drop shapes that follow a
    `<metadata>` block containing `<meta>`/`<link>`.)
    """
    sized = force_root_size(svg_text, w, h)
    tmp = tmp_dir / "fixture.svg"
    tmp.write_text(sized)
    page.set_viewport_size({"width": w, "height": h})
    page.goto(tmp.resolve().as_uri(), wait_until="networkidle")
    return page.screenshot(
        omit_background=True, clip={"x": 0, "y": 0, "width": w, "height": h}
    )


# Launch flags. `--host-resolver-rules` fails every hostname lookup inside the
# browser, so DNS prefetch / preconnect hints cannot leak names even though
# page.route never sees them (route only covers fetches, not resolver traffic).
LAUNCH_ARGS = [
    "--force-color-profile=srgb",
    "--disable-lcd-text",
    "--host-resolver-rules=MAP * ~NOTFOUND",
]


def sandboxed_page(browser, fixture_uri):
    """A page that may load `fixture_uri` and nothing else (fixtures are untrusted).

    - JavaScript off: no <script>, no on* handlers, hence no WebSocket/fetch.
    - Service workers blocked; context offline.
    - Every request except the fixture itself is aborted. Chromium routes
      file:// subresources through the same interception, so this also stops
      an SVG from reading other local files (<image href="file:///...">,
      xml-stylesheet, @import). The fixture is always a temp copy, so relative
      refs never resolved to --svg-root siblings anyway; vendored corpora only
      carry such refs in non-loading <h:link rel="match|help"> metadata.
    Chromium's process sandbox is enabled at launch (chromium_sandbox=True).
    """
    ctx = browser.new_context(
        java_script_enabled=False,
        service_workers="block",
        offline=True,
        device_scale_factor=1,
    )
    ctx.route(
        "**/*",
        lambda r: r.continue_() if r.request.url == fixture_uri else r.abort(),
    )
    return ctx.new_page()


def inside_root(svg, png, root):
    """True when neither file is a symlink and both resolve under `root`.

    rglob/read_text/write_bytes follow symlinks, so a hostile corpus could
    otherwise make us read or overwrite files outside --svg-root.
    """
    return not svg.is_symlink() and not png.is_symlink() and all(
        f.resolve().is_relative_to(root) for f in (svg, png)
    )


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--svg-root", required=True, type=pathlib.Path)
    ap.add_argument(
        "--mode",
        default="intrinsic",
        help="square:N (fit viewBox into NxN) or intrinsic (svg width/height).",
    )
    ap.add_argument("--min-size", type=int, default=128)
    ap.add_argument("--chrome", default=DEFAULT_CHROME)
    ap.add_argument("--overwrite", action="store_true", help="Regenerate existing PNGs.")
    args = ap.parse_args(argv)

    svgs = sorted(args.svg_root.rglob("*.svg"))
    if not svgs:
        sys.exit(f"no .svg files under {args.svg_root}")

    written = skipped = 0
    with sync_playwright() as p, tempfile.TemporaryDirectory() as td:
        tmp_dir = pathlib.Path(td)
        browser = p.chromium.launch(
            executable_path=args.chrome,
            args=LAUNCH_ARGS,
            chromium_sandbox=True,  # Playwright defaults to --no-sandbox
        )
        page = sandboxed_page(browser, (tmp_dir / "fixture.svg").resolve().as_uri())
        root = args.svg_root.resolve()
        for svg in svgs:
            png = svg.with_suffix(".png")
            if not inside_root(svg, png, root):
                print(f"  skip (symlink or outside root): {svg}")
                continue
            if png.exists() and not args.overwrite:
                skipped += 1
                continue
            text = svg.read_text()
            w, h = target_size(text, args.mode, args.min_size)
            data = render(page, text, w, h, tmp_dir)
            png.unlink(missing_ok=True)  # never write through a hardlink
            png.write_bytes(data)
            written += 1
            print(f"  {svg.relative_to(args.svg_root)} -> {w}x{h}")
        browser.close()
    print(f"done: {written} written, {skipped} skipped ({len(svgs)} svg total)")


if __name__ == "__main__":
    main()
