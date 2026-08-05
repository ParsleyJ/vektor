# ADR-0021 — `feConvolveMatrix` non-zero `bias`: wontfix

- Status: Accepted (2026-07-04)
- Deciders: ParsleyJ
- Related: issue #204 (FLT-7), ADR-0017 (the wontfix-disposition precedent),
  issue #198 (the sibling residual closed by the same PR)

## Context

SVG 1.1 §15.18 defines the `feConvolveMatrix` `bias` attribute on
**unpremultiplied** channel values: after the kernel sum is divided by
`divisor`, `bias` is added to each channel of the straight-alpha result.
Skia's `ImageFilter.makeMatrixConvolution` — the primitive VeKTor's skiko
backend lowers to — applies its `bias` parameter on the **premultiplied**
surface instead. Wherever the input alpha is below 1, the premultiplied
channels are smaller than their straight counterparts, so the same additive
bias lands on different values and the output diverges channel-by-channel
as a function of alpha.

The facts that drive the disposition:

1. **The corner is rare.** `feConvolveMatrix` is already a niche primitive
   in real-world SVG (sharpen/emboss/edge-detect effects); a non-zero
   `bias` is the rare corner *of* that niche, essentially only used by
   emboss-style effects to lift negative kernel outputs into visible range.
2. **The fixture itself is UB-marked.** The resvg suite titles
   `bias=0.5.svg` "bias=0.5 **(UB)**" — reference implementations disagree
   on bias semantics, and browsers diverge here too. The oracle is
   documenting its own choice, not a settled spec behaviour.
3. **An exact fix costs more than the three fixtures are worth.** Skia has
   no unpremul/premul bracket for image filters, and a `ColorFilter`
   cannot express unpremultiplication (a per-pixel divide by alpha, not a
   static LUT — and premultiplied surfaces clamp channels to ≤ alpha,
   destroying exactly the values a bracket would need to preserve). A
   spec-exact path means reimplementing the convolution on unpremultiplied
   values — an SkSL runtime shader with uniform kernel arrays, or a CPU
   offscreen pass — for three UB-marked fixtures (measured 62.61, 62.65
   and 0.01 SSIM).

## Decision

### Decision 1 — wontfix

VeKTor will **not** reimplement biased convolution on unpremultiplied
values. Skia's premultiplied `bias` stands as the backend behaviour for
`bias ≠ 0`. `bias = 0` kernels (the overwhelmingly common case) are
unaffected and stay on the graduated native path. Issue #204 is closed
with the `wontfix` label for this residual and a pointer to this ADR.

### Decision 2 — fixture disposition in `expected.toml`

The bias family converts from implicit skips (comment-only DEFERRED
blocks) to **explicit `"skip"` entries** citing this ADR, each carrying
its measured live score (2026-07-04 probe, `ShapeFixtureScoreProbe`):

- `filters/feConvolveMatrix/bias=0.5.svg` — live 62.61
- `filters/feConvolveMatrix/bias=-0.5.svg` — live 62.65
- `filters/feConvolveMatrix/bias=9999.svg` — live 0.01 (the same
  premultiplied-bias gap amplified to saturation/clamp divergence)

`kernelMatrix-with-zero-sum-and-no-divisor.svg` is NOT part of the bias
family: it was re-probed after the linearRGB working-space change (F5,
issue #196) on the theory that the sRGB gap explained its 78.82 — the
fresh probe reads 78.82 again (unchanged), so its divergence is
precision-related in the edge-enhancement path, not colour-space. It
converts to an explicit `"skip"` with its measured score; a future
precision investigation may graduate it independently of this ADR.

## Consequences

- Any future request for spec-exact biased convolution re-opens this ADR,
  not issue #204. The candidate implementations (SkSL runtime shader on
  straight alpha; CPU offscreen convolution via the `FragmentRasterizer`
  precedent) are recorded here for that eventuality.
- The `ConvolveMatrix` KDocs in `FilterSpec.kt` (split out of `Renderable.kt`
  in #293) describe the bias-units
  gap as a permanent documented deviation referencing this ADR.
- The Android GREEN work for #204 (`renderViaConvolveMatrix`, still a RED
  stub) inherits this scope: it need not implement unpremultiplied bias
  either; matching the skiko reference is sufficient.
