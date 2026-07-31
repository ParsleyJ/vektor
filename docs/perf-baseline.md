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
iterations) then timed over 100 iterations (`rasterize`: 50). `SvgRenderer.draw` is
timed inside a single persistent `CanvasDrawScope` so the figure is per-frame draw
cost, not scope setup. Working set is the gc-delta heap growth from holding 500
parsed documents alive, divided by 500. Summary stats: `median` and `p95`.

## Results

| Metric | target | x86_64 JVM reference (median / p95) | Pixel 7 | M1 MacBook | iPhone 13 |
|---|---|---|---|---|---|
| `renderTree` (100 nodes) | ≤ 8 ms | **1.51 / 3.42 ms** ✅ | _TODO_ | _TODO_ | _TODO_ |
| `toCanvas` (100 nodes) | ≤ 4 ms | **0.01 / 0.01 ms** ✅ | _TODO_ | _TODO_ | _TODO_ |
| `SvgRenderer.draw` (per frame) | ≤ 4 ms | **4.41 / 7.06 ms** ⚠️ | _TODO_ | _TODO_ | _TODO_ |
| `rasterize` 256×256 | ≤ 50 ms | **6.47 / 10.18 ms** ✅ | _TODO_ | _TODO_ | _TODO_ |
| Working set / doc | ≤ 256 KB | **44.8 KB** ✅ | _TODO_ | _TODO_ | _TODO_ |

> **Reference machine:** Intel Core i7-8569U @ 2.80 GHz (2018 mobile, x86_64),
> JVM/Skiko headless. This is the only hardware available to the automated run —
> **none of the baseline devices** (Pixel 7, M1 MacBook, iPhone 13). The
> device columns are left for a human to fill on real hardware; on-device
> Compose perf is not reachable from CI.

## Notes

- **`SvgRenderer.draw` is marginally over the 4 ms target on the reference part**
  (median 4.41 ms). The baselines are newer ARM SoCs (M1 / Pixel 7 / A15)
  that are materially faster than this 2018 x86_64 mobile chip, so this is expected
  to be comfortably within target on the actual baseline devices — to be confirmed
  when the device columns are measured. Everything else clears its target with
  generous margin.
- These are soft targets: a regression that pushes a number over its bar is a
  review discussion, not a hard build failure.

## AnimatedVektor per-frame derivation

The per-frame cost `AnimatedVektor` adds on top of the draw figures above: the
binding fold (`applyBindings` — one `set` spine rebuild) and the re-projection
of the derived document (`renderTree` against the warm singleton
`ProjectionCache`: unchanged subtrees hit, the animated spine misses). One
direct `SvgCircle.R` binding with a strictly monotonic value (a genuine cache
miss every frame, as in a real animation) over synthetic 100- and 1500-node
mixed-shape documents; 20 warmup / 100 timed iterations. Refresh with:

```bash
RUN_PERF=1 ./gradlew :vektor-compose:jvmTest --tests "*AnimatedVektorPerfProbe*"
```

(The probe — `vektor-compose/.../perf/AnimatedVektorPerfProbe.kt` — is a no-op
unless `RUN_PERF=1`.)

| Metric | target | Apple M5 Pro arm64 JVM (median / p95) |
|---|---|---|
| binding fold, 100 nodes | — | **0.006 / 0.029 ms** |
| fold + re-project, 100 nodes | ≤ 8 ms | **0.175 / 0.283 ms** ✅ |
| binding fold, 1500 nodes | — | **0.002 / 0.009 ms** |
| fold + re-project, 1500 nodes | — | **0.670 / 0.812 ms** |

> Measured on an Apple M5 Pro (arm64 JVM) — the x86_64 reference machine of the
> table above was not available for these rows, so the two tables are not
> directly comparable. The `≤ 8 ms` bar reuses `renderTree`'s target: the
> animated frame does strictly more work at the same node count.

- **The fold is size-independent** (spine-only rebuild; both sizes measure in
  single-digit microseconds — the difference between the two fold rows is JIT
  noise, not scaling).
- **The frame cost scales with document size, not change size** (0.175 →
  0.670 ms for the same one-attribute change): `ProjectionKey` hashes each
  subtree by value, so even a 100 % hit rate walks the whole tree. That hash
  walk is the per-frame floor on large documents; if it ever becomes a
  bottleneck the fix is core-side (identity fast path or memoized subtree
  hashes), not in the binding API.
