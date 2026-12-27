# 0036 — Gradients mix encoded sRGB values

- Status: Accepted (2026-12-27)
- Deciders: ParsleyJ
- Replaces: the linear-light ramp that `expected.toml` recorded as the majority
  of the reference pictures, and the separate gradient path for masks in
  [ADR-0014](0014-mask-element-projection-and-luminance-compositing.md)
  (addendum of 2026-07-03)

## Context

Every gradient on screen was mixed in linear light. The recorded reason was a
measurement: most grey reference PNGs of the resvg suite seemed to hold 187 in
the middle between black and white, which is what a mix in linear light gives.

The measurement was wrong. Those PNGs store 127. The test harness read them with
`ImageIO`, which takes the samples of a grey PNG for linear light and returns 187
for a stored 127. The colour PNGs of the suite, which it read correctly, were
taken for a minority that mixes sRGB values.

SVG 1.1 §11.7.1 says the same as the files: `color-interpolation` is `sRGB`
initially, and gradients follow it. Chrome gives 128 in the middle by default, and
188 with `linearRGB`.

## Decision

1. **The harness reads the stored samples** of a reference PNG, without a colour
   conversion (`loadPng` in `SuiteHarness.kt`, pinned by `ReferencePngTest`).
2. **A gradient mixes encoded sRGB values**, colour and opacity each on its own.
   The shaders of the platforms mix premultiplied colours, so the renderer adds
   stops between two stops that differ in both.
3. **`color-interpolation="linearRGB"` mixes in linear light.** The property is
   inherited and read as an attribute, in a style and from a rule. What counts is
   its value on the gradient that a paint names, or around that gradient; not on
   the painted element, and not on a gradient it takes its stops from by `href`.
   `writeSvg` writes it.
4. **`vektor-core` expands such a gradient** into 64 parts between two stops. The
   resolved tree therefore holds sRGB stops only, and a renderer needs no second
   blend.
5. **Masks have no gradient path of their own any more.** Their content is drawn
   like everything else.

## Consequences

- The middle of a gradient is darker than before, as in browsers: 128 instead of
  188 between black and white.
- Of 1,764 reference pictures, 392 come closer and 14 move away, 12 of them by
  less than 0.3 points of 100. The exceptions: `specularExponent=-10` of a spot
  light, a known gap that the old reading hid in part (80.0 → 61.9), and
  `on-gradient-object-bounding-box` (95.1 → 94.3).
- `color-interpolation="linearRGB"` on a `<mask>` asks for the luminance in linear
  light. That is still ignored.
- A gradient in linear light has more stops in the resolved tree than in the file.
