# Smoke fixtures

A tiny, locally-controlled fixture set that exercises the resvg-style suite
harness independent of the real resvg-test-suite submodule. Used by
`SmokeSuiteTest`.

## What's here

| SVG | PNG | Expected behavior |
|---|---|---|
| `solid-red-32x32.svg` | `solid-red-32x32.png` (32×32 opaque red) | **pass at SSIM ≥ 90** — graduated when `<rect>` landed (issue 06); exact flat-color match |
| `solid-transparent-32x32.svg` | `solid-transparent-32x32.png` (32×32 transparent) | **pass at SSIM ≥ 90** — matches a transparent rasterize |
| `gradient-16x16.svg` | `gradient-16x16.png` (16×16 red→blue horizontal gradient) | **fail** — needs `<linearGradient>` (issue 11) |
| `circle-green-64x64.svg` | `circle-green-64x64.png` (64×64 AA green circle, r=20 at centre) | **pass at SSIM ≥ 85** — first fixture to exercise the real renderer |
| `circle-green-2x-scale.svg` | `circle-green-2x-scale.png` (128×128 AA green circle, r=40 at centre) | **pass at SSIM ≥ 85** — same `<svg>` content as `circle-green-64x64` but expected at 128×128, so the harness renders the 64×64 viewBox at 2× — non-1:1 fit pixel proof (issue 17) |
| `ellipse-blue-64x64.svg` | `ellipse-blue-64x64.png` (64×64 AA blue ellipse, 24×12 at centre) | **pass at SSIM ≥ 85** — `<ellipse>` pixel proof (issue 06) |
| `polygon-orange-64x64.svg` | `polygon-orange-64x64.png` (64×64 AA orange triangle) | **pass at SSIM ≥ 85** — `<polygon>` pixel proof (issue 06) |
| `rounded-rect-purple-64x64.svg` | `rounded-rect-purple-64x64.png` (64×64 AA purple rect, r=8 corners) | **pass at SSIM ≥ 85** — rounded `<rect>` pixel proof (issue 06) |

The mix is deliberate: passing and failing entries together exercise every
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

# 8x supersample then LANCZOS-downsample for AA on the shape references.
scale = 8
size = 64 * scale

def shape(name, paint):
    img = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    paint(ImageDraw.Draw(img))
    img.resize((64, 64), Image.LANCZOS).save(name)

shape('circle-green-64x64.png', lambda d: d.ellipse(
    (12 * scale, 12 * scale, 52 * scale, 52 * scale), fill=(0, 255, 0, 255)))
shape('ellipse-blue-64x64.png', lambda d: d.ellipse(
    (8 * scale, 20 * scale, 56 * scale, 44 * scale), fill=(0, 0, 255, 255)))
shape('polygon-orange-64x64.png', lambda d: d.polygon(
    [(8 * scale, 56 * scale), (32 * scale, 8 * scale), (56 * scale, 56 * scale)],
    fill=(255, 128, 0, 255)))
shape('rounded-rect-purple-64x64.png', lambda d: d.rounded_rectangle(
    (8 * scale, 12 * scale, 56 * scale, 52 * scale), radius=8 * scale,
    fill=(128, 0, 128, 255)))

# circle-green-2x-scale: the SAME svg content as circle-green-64x64
# (a 64-unit viewBox, circle cx=cy=32 r=20) but expected at 128x128, so
# the harness renders the viewBox at 2x. The circle's 12..52 viewBox span
# maps to 24..104 px; r=20 -> r=40 px. Non-1:1 fit pixel proof (issue 17).
size2x = 128 * scale
img2x = Image.new('RGBA', (size2x, size2x), (0, 0, 0, 0))
ImageDraw.Draw(img2x).ellipse(
    (24 * scale, 24 * scale, 104 * scale, 104 * scale), fill=(0, 255, 0, 255))
img2x.resize((128, 128), Image.LANCZOS).save('circle-green-2x-scale.png')
PY
```

The gradient entry remains `"fail"` until `<linearGradient>` (issue 11)
lands in the parser/renderer.
