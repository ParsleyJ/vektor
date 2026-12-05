#!/usr/bin/env python3
"""Self-check: hostile SVGs rendered by render_oracle must have no effect.

Each hostile fixture draws a green square plus one attack that would paint it
red (script, onload, remote image/stylesheet, file:// image outside the root).
The check fails if any render differs from the plain green square, or if the
local HTTP listener sees any request.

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


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--chrome", default=ro.DEFAULT_CHROME)
    args = ap.parse_args()

    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Listener)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    base = f"http://127.0.0.1:{srv.server_address[1]}"

    with tempfile.TemporaryDirectory() as outside, tempfile.TemporaryDirectory() as td, sync_playwright() as p:
        secret = pathlib.Path(outside, "secret.png")
        secret.write_bytes(RED_PNG)
        tmp_dir = pathlib.Path(td)
        browser = p.chromium.launch(executable_path=args.chrome, args=ro.LAUNCH_ARGS)
        page = ro.sandboxed_page(browser, (tmp_dir / "fixture.svg").resolve().as_uri())
        expected = ro.render(page, f"{HEAD}>{GREEN}</svg>", 64, 64, tmp_dir)
        failed = []
        for name, svg in hostile(base, secret.resolve().as_uri()).items():
            ok = ro.render(page, svg, 64, 64, tmp_dir) == expected
            print(f"  {'ok  ' if ok else 'FAIL'} {name}")
            if not ok:
                failed.append(name)
        browser.close()
    srv.shutdown()
    if Listener.hits:
        failed.append(f"listener saw requests: {Listener.hits}")
    if failed:
        sys.exit(f"sandbox check FAILED: {failed}")
    print("sandbox check passed")


if __name__ == "__main__":
    main()
