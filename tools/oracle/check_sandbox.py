#!/usr/bin/env python3
"""Self-check: hostile SVGs rendered by render_oracle must have no effect.

Each hostile fixture draws a green square plus one attack that would paint it
red (script, onload, remote image/stylesheet, meta refresh, file:// image or
iframe outside the root). Script cases must render as the plain green square;
load cases must render as the same SVG aimed at dead targets (a blocked load
may still draw e.g. an iframe frame). The check also fails if the local
listener accepts any TCP connection, or if render_oracle reads/writes through
a symlink or writes through a hardlinked PNG. It does not detect a launch
without Chromium's process sandbox (chromium_sandbox).

    python3 check_sandbox.py --chrome <path-to-chromium>
"""
import argparse
import http.server
import pathlib
import sys
import tempfile
import threading

from playwright.sync_api import sync_playwright

import render_oracle as ro

CHROME = ro.DEFAULT_CHROME
RED_PNG = bytes.fromhex(  # 1x1 opaque red
    "89504e470d0a1a0a0000000d4948445200000001000000010802000000907753de"
    "0000000c4944415408d763f8cfc000000301010018dd8db00000000049454e44ae426082"
)
RED_CSS = b"rect { fill: red !important }"

HEAD = '<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="64" height="64"'
GREEN = '<rect id="r" width="64" height="64" fill="green"/>'
COVER = 'x="0" y="0" width="64" height="64" preserveAspectRatio="none"'


def hostile(base, secret):
    return {
        "inline-script": f"{HEAD}>{GREEN}<script>document.getElementById('r').setAttribute('fill','red')</script></svg>",
        "onload": f"{HEAD} onload=\"document.getElementById('r').setAttribute('fill','red')\">{GREEN}</svg>",
        "remote-image": f'{HEAD}>{GREEN}<image href="{base}/red.png" {COVER}/></svg>',
        "remote-xml-stylesheet": f'<?xml-stylesheet type="text/css" href="{base}/red.css"?>{HEAD}>{GREEN}</svg>',
        "remote-css-import": f'{HEAD}><style>@import url("{base}/red.css");</style>{GREEN}</svg>',
        "file-image-outside-root": f'{HEAD}>{GREEN}<image xlink:href="{secret}" {COVER}/></svg>',
        "meta-refresh": f'{HEAD}>{GREEN}<foreignObject width="64" height="64"><h:meta xmlns:h="http://www.w3.org/1999/xhtml" http-equiv="refresh" content="0;url={base}/go"/></foreignObject></svg>',
        "file-iframe-outside-root": f'{HEAD}>{GREEN}<foreignObject width="64" height="64"><h:iframe xmlns:h="http://www.w3.org/1999/xhtml" src="{secret}" width="64" height="64" style="border:0"/></foreignObject></svg>',
    }


class Listener(http.server.BaseHTTPRequestHandler):
    hits = []

    def do_GET(self):
        Listener.hits.append(self.path)
        body = RED_CSS if self.path.endswith(".css") else RED_PNG
        self.send_response(200)
        self.send_header("Content-Type", "text/css" if self.path.endswith(".css") else "image/png")
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *a):
        pass


class CountingServer(http.server.ThreadingHTTPServer):
    """Counts raw TCP accepts: a preconnect or aborted navigation may open a
    socket without ever sending an HTTP request."""

    accepts = 0

    def get_request(self):
        CountingServer.accepts += 1
        return super().get_request()


def check_symlinks(outside):
    """render_oracle.main must not read or write through symlinks."""
    victim = pathlib.Path(outside, "victim.png")
    victim.write_bytes(b"keep")
    target_svg = pathlib.Path(outside, "target.svg")
    target_svg.write_text(f"{HEAD}>{GREEN}</svg>")
    with tempfile.TemporaryDirectory() as root:
        r = pathlib.Path(root)
        (r / "link.svg").symlink_to(target_svg)  # svg symlink -> outside
        (r / "victim.svg").write_text(f"{HEAD}>{GREEN}</svg>")
        (r / "victim.png").symlink_to(victim)  # png symlink -> outside
        (r / "plain.svg").write_text(f"{HEAD}>{GREEN}</svg>")
        (r / "b.svg").write_text(f"{HEAD}>{GREEN}</svg>")
        (r / "a.svg").write_text(f"{HEAD}>{GREEN}</svg>")
        (r / "a.png").symlink_to(r / "b.svg")  # in-root png symlink
        hard = pathlib.Path(outside, "hard.png")
        hard.write_bytes(b"keep")
        (r / "h.svg").write_text(f"{HEAD}>{GREEN}</svg>")
        (r / "h.png").hardlink_to(hard)  # png hardlinked to outside file
        ro.main(["--svg-root", root, "--overwrite", "--chrome", CHROME])
        bad = []
        if victim.read_bytes() != b"keep":
            bad.append("png symlink written through")
        if (r / "link.png").exists() or pathlib.Path(outside, "target.png").exists():
            bad.append("svg symlink rendered")
        if (r / "b.svg").read_text() != f"{HEAD}>{GREEN}</svg>":
            bad.append("in-root png symlink written through")
        if hard.read_bytes() != b"keep":
            bad.append("hardlinked png written through")
        if not (r / "h.png").exists():
            bad.append("hardlinked-png fixture not rendered")
        if not (r / "plain.png").exists():
            bad.append("plain fixture not rendered")
        return bad


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--chrome", default=ro.DEFAULT_CHROME)
    args = ap.parse_args()

    global CHROME
    CHROME = args.chrome
    srv = CountingServer(("127.0.0.1", 0), Listener)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    base = f"http://127.0.0.1:{srv.server_address[1]}"

    with tempfile.TemporaryDirectory() as outside, tempfile.TemporaryDirectory() as td, sync_playwright() as p:
        secret = pathlib.Path(outside, "secret.png")
        secret.write_bytes(RED_PNG)
        tmp_dir = pathlib.Path(td)
        browser = p.chromium.launch(
            executable_path=args.chrome, args=ro.LAUNCH_ARGS, chromium_sandbox=True
        )
        page = ro.sandboxed_page(browser, (tmp_dir / "fixture.svg").resolve().as_uri())
        # Expected = same SVG aimed at dead targets, so a blocked load (which may
        # still draw e.g. an iframe error page) compares equal to a missing one.
        plain = f"{HEAD}>{GREEN}</svg>"
        dead = {
            **hostile("http://127.0.0.1:9", pathlib.Path(outside, "missing.png").as_uri()),
            "inline-script": plain,
            "onload": plain,
        }
        failed = []
        for name, svg in hostile(base, secret.resolve().as_uri()).items():
            expected = ro.render(page, dead[name], 64, 64, tmp_dir)
            ok = ro.render(page, svg, 64, 64, tmp_dir) == expected
            print(f"  {'ok  ' if ok else 'FAIL'} {name}")
            if not ok:
                failed.append(name)
        browser.close()
    with tempfile.TemporaryDirectory() as outside:
        sym = check_symlinks(outside)
        print(f"  {'FAIL' if sym else 'ok  '} symlinks {sym or ''}")
        failed += sym
    srv.shutdown()
    if Listener.hits or CountingServer.accepts:
        failed.append(f"listener saw {CountingServer.accepts} connections, requests {Listener.hits}")
    if failed:
        sys.exit(f"sandbox check FAILED: {failed}")
    print("sandbox check passed")


if __name__ == "__main__":
    main()
