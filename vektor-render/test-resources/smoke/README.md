# Smoke fixtures

A tiny, locally-controlled fixture set that exercises the resvg-style suite
harness independent of the real resvg-test-suite submodule. Used by
`SmokeSuiteTest`.

## What's here

| SVG | PNG | Expected behavior at issue 03 |
|---|---|---|
| `solid-red-32x32.svg` | `solid-red-32x32.png` (32×32 opaque red) | **fail** — parser still drops `<rect>` (lands in issue 06) |
| `solid-transparent-32x32.svg` | `solid-transparent-32x32.png` (32×32 transparent) | **pass at SSIM ≥ 90** — matches a transparent rasterize |
| `gradient-16x16.svg` | `gradient-16x16.png` (16×16 red→blue horizontal gradient) | **fail** — needs `<linearGradient>` (issue 11) |
| `circle-green-64x64.svg` | `circle-green-64x64.png` (64×64 AA green circle, r=20 at centre) | **pass at SSIM ≥ 85** — first fixture to exercise the real renderer |

The mix is deliberate: one passing and two failing entries exercise every
branch of the harness's per-entry policy (skip / fail-asserted / numeric floor).

## How to regenerate the PNGs

These PNGs are not produced by VeKTor's rasterizer — they are ground-truth
expected outputs. They were generated once with PIL:

```sh
cd vektor-render/test-resources/smoke
python3 - <<'PY'
from PIL import Image, ImageDraw

Image.new('RGBA', (32, 32), (255, 0, 0, 255)).save('solid-red-32x32.png')
Image.new('RGBA', (32, 32), (0, 0, 0, 0)).save('solid-transparent-32x32.png')

img = Image.new('RGBA', (16, 16))
for x in range(16):
    r = int(255 * (15 - x) / 15)
    b = int(255 * x / 15)
    for y in range(16):
        img.putpixel((x, y), (r, 0, b, 255))
img.save('gradient-16x16.png')

# 8x supersample then LANCZOS-downsample for AA on the circle reference.
scale = 8
size = 64 * scale
img = Image.new('RGBA', (size, size), (0, 0, 0, 0))
draw = ImageDraw.Draw(img)
cx = 32 * scale; cy = 32 * scale; r = 20 * scale
draw.ellipse((cx - r, cy - r, cx + r, cy + r), fill=(0, 255, 0, 255))
img.resize((64, 64), Image.LANCZOS).save('circle-green-64x64.png')
PY
```

The red and gradient entries remain `"fail"` until `<rect>` (issue 06) and
`<linearGradient>` (issue 11) land in the parser/renderer.
