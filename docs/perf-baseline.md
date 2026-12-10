# VeKTor performance baseline

Soft performance targets, with a
reference measurement. These are **not CI-gated** — they exist so contributors can
flag regressions in review. Refresh the reference column with:

```bash
RUN_PERF=1 ./gradlew :vektor-render:jvmTest --tests "*PerfProbe*"
```

(The probe — `vektor-render/.../perf/PerfProbe.kt` — is a no-op unless `RUN_PERF=1`.)

## Method

A synthetic **100-node** document (mixed `<circle>`/`<rect>` with fills, stroke,
opacity, `rx`) is rendered at **256×256**. Each operation is warmed up (20
iterations) then timed over 100 iterations (`rasterize`: 50). `VektorRasterizer.draw` is
timed inside a single persistent `CanvasDrawScope` so the figure is per-frame draw
cost, not scope setup. (Figures were measured when this entry point was `SvgRenderer.draw`.) Working set is the gc-delta heap growth from holding 500
parsed documents alive, divided by 500. Summary stats: `median` and `p95`.

## Results

| Metric | target | x86_64 JVM reference (median / p95) | Pixel 7 | M1 MacBook | iPhone 13 |
|---|---|---|---|---|---|
| `renderTree` (100 nodes) | ≤ 8 ms | **1.51 / 3.42 ms** ✅ | _TODO_ | _TODO_ | _TODO_ |
| `toCanvas` (100 nodes) | ≤ 4 ms | **0.01 / 0.01 ms** ✅ | _TODO_ | _TODO_ | _TODO_ |
| `VektorRasterizer.draw` (per frame) | ≤ 4 ms | **4.41 / 7.06 ms** ⚠️ | _TODO_ | _TODO_ | _TODO_ |
| `rasterize` 256×256 | ≤ 50 ms | **6.47 / 10.18 ms** ✅ | _TODO_ | _TODO_ | _TODO_ |
| Working set / doc | ≤ 256 KB | **44.8 KB** ✅ | _TODO_ | _TODO_ | _TODO_ |

> **Reference machine:** Intel Core i7-8569U @ 2.80 GHz (2018 mobile, x86_64),
> JVM/Skiko headless. This is the only hardware available to the automated run —
> **none of the baseline devices** (Pixel 7, M1 MacBook, iPhone 13). The
> device columns are left for a human to fill on real hardware; on-device
> Compose perf is not reachable from CI.

## Notes

- **`VektorRasterizer.draw` is marginally over the 4 ms target on the reference part**
  (median 4.41 ms). The baselines are newer ARM SoCs (M1 / Pixel 7 / A15)
  that are materially faster than this 2018 x86_64 mobile chip, so this is expected
  to be comfortably within target on the actual baseline devices — to be confirmed
  when the device columns are measured. Everything else clears its target with
  generous margin.
- These are soft targets: a regression that pushes a number over its bar is a
  review discussion, not a hard build failure.

## Cross-platform fidelity

Cross-platform rendering is held to a per-surface SSIM ≥ 90 bar (±5 for
text-heavy content), not byte-identical output. See the resvg acceptance report
under `vektor-render/build/reports/vektor/` after running
`:vektor-render:jvmTest`.

Baseline devices for the targets above: Pixel 7, M1 MacBook, iPhone 13.
