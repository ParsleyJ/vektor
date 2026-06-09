# Smoke fixtures

A tiny, locally-controlled fixture set that exercises the resvg-style suite
harness independent of the real resvg-test-suite submodule. Used by
`SmokeSuiteTest`.

## What's here

| SVG | PNG | Expected behavior at issue 03 |
|---|---|---|
| `solid-red-32x32.svg` | `solid-red-32x32.png` (32×32 opaque red) | **fail** — stub `rasterize` returns transparent |
| `solid-transparent-32x32.svg` | `solid-transparent-32x32.png` (32×32 transparent) | **pass at SSIM ≥ 90** — matches stub output |
| `gradient-16x16.svg` | `gradient-16x16.png` (16×16 red→blue horizontal gradient) | **fail** — stub returns transparent |

The mix is deliberate: one passing and two failing entries exercise every
branch of the harness's per-entry policy (skip / fail-asserted / numeric floor).

## How to regenerate the PNGs

These PNGs are not produced by VeKTor's rasterizer — they are ground-truth
expected outputs. They were generated once with PIL:

```sh
cd vektor-render/test-resources/smoke
python3 - <<'PY'
from PIL import Image

Image.new('RGBA', (32, 32), (255, 0, 0, 255)).save('solid-red-32x32.png')
Image.new('RGBA', (32, 32), (0, 0, 0, 0)).save('solid-transparent-32x32.png')

img = Image.new('RGBA', (16, 16))
for x in range(16):
    r = int(255 * (15 - x) / 15)
    b = int(255 * x / 15)
    for y in range(16):
        img.putpixel((x, y), (r, 0, b, 255))
img.save('gradient-16x16.png')
PY
```

Once issue 05 lands real rendering, `SmokeSuiteTest` will graduate the red
and gradient entries from `"fail"` to numeric SSIM floors.
