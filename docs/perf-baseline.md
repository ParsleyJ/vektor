# VeKTor performance baseline

These are soft targets, not CI gates. They use a synthetic 100-node document
and a 256×256 rendering surface.

| Metric | Target |
|---|---|
| `renderTree` (100 nodes) | ≤ 8 ms |
| `toCanvas` (100 nodes) | ≤ 4 ms |
| `VektorRasterizer.draw` (per frame) | ≤ 4 ms |
| `rasterize` 256×256 | ≤ 50 ms |
| Working set / doc | ≤ 256 KB |

## Measure

Compare JVM workloads across two VeKTor worktrees:

```bash
verification/perf.sh <abs-baseline-root> <abs-candidate-root> [runs]
```

The script builds the same consumer against both roots, runs independent JVM
processes in ABBA order, and prints a per-workload comparison and verdict. Runs
default to the count in `verification/policy/perf.json`; fewer runs are
non-gating diagnostics. Use the same root twice for a noise pilot. The script
replaces its run directory for the same revision pair.

For non-gating projection edit and Compose layout microbenchmarks:

```bash
verification/edit-bench.sh <abs-root> [rounds]
```

It prints `case median_ns p10_ns p90_ns` rows. To compare roots, alternate at
least five runs per root and compare the median of each row's run medians;
differences smaller than the spread within one root are not findings.
Both scripts require absolute worktree paths and `ANDROID_HOME` or a
`local.properties` file in each root.

For the target metrics themselves, run the opt-in probe:

```bash
RUN_PERF=1 ./gradlew :feature-rasterize:jvmTest --tests "*PerfProbe*"
```

The probe prints `PERF` lines; it does nothing unless `RUN_PERF=1`.
