# Consumer probes

Standalone Gradle build (not part of the root settings) that uses VeKTor only
through its public JVM API and the `com.parsleyj:vektor-*` coordinates. The
library comes from one worktree, included as a composite build. No Maven
artifacts are published.

- `jvm-kotlin/`: parse, build DSL and edits, `writeSvg`, `VektorPipeline`,
  hit testing, headless rasterization with an `AssetResolver` serving an
  `<image>`, slot splicing and a custom `SlotPainter`. Prints a text summary
  (counts, issues, pixel CRCs). `ProbeTest` compares it with
  `src/test/resources/expected-summary.txt`, recorded from the baseline on
  macOS arm64.
- `jvm-java/`: a smaller subset from Java: companions through their static
  fields, `Build` with every argument spelled out, a suspend call through
  `runBlocking`, Kotlin lambdas.
- `perf/`: JVM performance workloads and their statistical comparison, run
  through `verification/perf.sh`, and the non-gating edit and Compose layout
  microbenchmark of `verification/edit-bench.sh` (both below).

## Running

`-PvektorRoot` must be an absolute path to a VeKTor worktree. The build prints
that path, its `HEAD` and whether its tree is clean. The library build
configures Android targets, so set `ANDROID_HOME` (or give the worktree a
`local.properties`).

```sh
cd verification/consumers
export ANDROID_HOME=$HOME/Library/Android/sdk
../../gradlew -PvektorRoot=/abs/worktree :jvm-kotlin:run :jvm-java:run
../../gradlew -PvektorRoot=/abs/worktree :jvm-kotlin:test
```

## ABI link check

```sh
verification/consumers/link-check.sh /abs/baseline /abs/candidate
```

Compiles both probes against the baseline, then runs those class files on the
baseline runtime classpath and on the candidate one (resolving it builds the
candidate `jvmJar`s), and diffs stdout. It exits non-zero on a linkage error,
a runtime failure or any output difference. Each run includes exactly one
worktree.

## Behavioural replay

`replay/` runs fixed scenarios against the public API of one worktree and
writes every observation as an ordered row. Fixtures live in
`verification/fixtures/<case>/`, the format in `verification/schema/replay-v1.json`,
float tolerances in `verification/policy/comparators.json` (all 0 for now).

```sh
export ANDROID_HOME=$HOME/Library/Android/sdk
verification/replay.sh record  /abs/baseline     # -> verification/oracle/<sha>/jvm/<group>/<case>/
verification/replay.sh compare /abs/candidate    # -> verification/runs/<sha>/<timestamp>-XXXXXX/capture/<group>/<case>/
verification/replay.sh compare /abs/candidate /abs/oracle/dir <full-baseline-sha>
```

`compare` trusts an oracle only if every manifest records a clean tree at the
expected baseline, a full 40-digit lowercase commit id. The default is
`DEFAULT_BASELINE` in `replay.sh` (`f628084b69ab1f54fa59735e5ea2acc50483e6c8`)
with the oracle under `verification/oracle/<that sha>/jvm`; a custom oracle
recorded at another revision needs that revision as the fourth argument.

Each case directory holds `manifest.json` (revision, role, root, clean tree,
JDK/Kotlin/Gradle, OS/arch, fixture and driver hashes, timestamp) and
`outcomes.jsonl`. Rows hold no clock readings and no `NodeId` values; nodes
are labelled by SVG id.

- `record` refuses a dirty tree and an existing oracle (BLOCKED). It captures twice, each
  in a fresh JVM, and seals the first capture only if the second matches it.
- `compare` captures the candidate (dirty trees allowed, recorded as such) and
  compares it with the oracle: payloads exactly, float fields within the
  per-field tolerance, row order and count exactly.
- Exit codes: 0 PASS, 1 FAIL, 2 BLOCKED. BLOCKED means the evidence is not
  comparable or could not be produced: a case missing on either side, no oracle, a schema mismatch, a different fixture or driver
  hash, a different host, an oracle whose role is not `baseline`, an oracle
  not recorded from a clean tree at the expected baseline, an unreadable or
  malformed file or policy, a failed setup step (`git`, hashing, run
  directory), a failed replay build, a capture that did not complete, or an
  oracle that could not be moved into place, and also a usage error, a
  missing SDK configuration or a refusal. FAIL wins over BLOCKED in the
  overall verdict. Every run ends with exactly one `verdict:` line; exit 1
  only follows a FAIL the comparator confirmed. The script forwards the JVM's
  output only when it holds exactly one complete verdict line, last and
  matching the exit status; otherwise it ends as
  `verdict: BLOCKED (<step>: ambiguous verdict)`. Any other step that fails
  ends as `verdict: BLOCKED (<step>)`. Printed diagnostics escape CR and LF,
  so a path or reason cannot forge a line.
  `record` prints PASS only after the oracle is in place.
- A probe wait that hits its deadline writes a `timeout` row. The behaviour
  was not observed, so a case holding a timeout row on either side FAILs even
  when both sides timed out alike, and `record` refuses to seal it.
- Each capture JVM runs under a hard wall-clock deadline
  (`CAPTURE_DEADLINE_SECONDS` in `replay.sh`, 300 s). A load that ignores
  cancellation keeps the probes' scope open; at the deadline the script kills
  the JVM and ends with `verdict: BLOCKED (capture timed out)`.
- An exception escaping a case becomes a `crash` row, so it FAILs instead of
  disappearing.
- `ComparatorTest` holds the negative controls (reordered rows, dropped row,
  corrupted hash, float drift, missing fixture, changed fixture hash, wrong
  oracle role, schema mismatch, malformed row, missing oracle).
- Oracles and runs are git-ignored.

`verification/negative-controls.sh /abs/root [oracle-dir] [expected-baseline-sha]` proves the
comparator catches real regressions in the recorded evidence, not just in its
unit tests: it copies the oracle to a temp dir, first compares it unmutated
(must PASS), then widens the `groups` element box of the stroked `outlines` group
slot by 1.0 and drops the board's
`slot:textbox1` element box, each on a fresh copy, and requires exit code 1
with the mutated case named. The original oracle is never touched (its digest
is checked before and after); it prints one `OK`/`BAD` line per control and
exits 0 only if all three behave.

Cases:

- `parse/policy-order`: wrong root and a mixed document, strict and lenient,
  `UnknownPolicy`, `CssPolicy`, `systemLanguages`; issue text, source and
  order; the parse-then-render issue sequence seen by one `rasterizeSvg`
  callback.
- `document/edit-roundtrip`: DSL vs parsed equivalence, `set`, `append`,
  `bringToFront`, `move`, `replace`, `remove`, snapshot immutability,
  serialize, reparse, intrinsic bounds.
- `scene/cache-axes`: the projection cache as seen through resolver and font
  resolver calls: same document and resolver, a new resolver, `viewId`, a
  changed definition, a new font resolver; pixels for each.
- `asset/first-frame`: unloaded reserved geometry, resolver call order,
  missing and undecodable bytes, nested and self-referencing SVG, a held
  resolver (not complete until released), cancellation of the suspend call,
  a replacement load.
- `slots/replacement-box`: `spliceSlots` element boxes, frames, paint order,
  clip chains, missing anchors and the spliced tree on a small template and on
  the reference board, plus group slots on the board (`decor`, the stroked
  `outlines`, `overlay`); geometric rows name their unit (template units or
  canvas px).
- `text/default-and-explicit`: headless default measurer vs explicit
  instance vs explicit `null`, with and without text.
- `corpus/resvg-suite`: every `.svg` of the resvg suite: parse issues in
  order, element count, written text, writer issues, and whether the written
  text reads back to the same text.

Not covered:

- `slots/paint-input`: Compose UI (`SlotHost`, input routing), not reachable
  headless.
- Text beyond the JVM default measurer: Android (no default measurer
  there), Compose text layout and font fallback.
- Cache internals (capacity, eviction, key identity) and custom image keys:
  not observable through public API; only resolver call counts are.
- Fields meant for later schema versions, absent from v1 because they have
  no meaning on the JVM yet: source set, slot trace, artifact digests,
  random seed, target device/backend/GPU, display, installed fonts,
  performance timings, an `actions.json` input script.

Determinism: two fresh-JVM captures of the baseline produced identical rows,
pixel hashes included, on macOS arm64 (JDK 21.0.11). Pixel hashes are exact
(SHA-256 of ARGB), so any host or Skia change shows up as FAIL; the host check
turns a different OS/arch into BLOCKED instead.

## JVM performance comparison

```sh
export ANDROID_HOME=$HOME/Library/Android/sdk
verification/perf.sh /abs/baseline /abs/candidate [runs]
```

`perf/` holds the workloads, all through public API: parse and build DSL on
the 100-node synthetic document of the in-tree `PerfProbe`, `VektorPipeline`
projection (`renderTree`), `VektorRasterizer.draw` into a
persistent bitmap, headless rasterization of the synthetic document, nested
SVG images (with a PNG tile) through an `AssetResolver`, text labels and a
text-free control of the same layout, the JVM rows of the group geometry
cost matrix: `spliceSlots` on a prepared canvas tree with no replacement, one
path, one group and four disjoint groups, on a wide (fan-out 8, depth 2) and
a deep (fan-out 2, depth 7) tree generated from a fixed seed, and two paint
server rows, `project/paint-servers` and `raster/paint-servers`.

Both paint server rows use one document of 24 shapes, each filled by one
gradient or pattern and stroked by another: linear and radial gradients in both
`gradientUnits`, with transforms, all three spread methods and stops inherited
through `href`, and two patterns with a `patternTransform` and gradient-filled
content. The projection row edits the root's `color`, which the shared stops
read, before every op. Each op then resolves every paint again, where
`project/render-tree-100` projects one unchanged document and is served by the
projection cache. The raster row rasterizes one unchanged document, like the
other raster rows, so the projection cache answers for the resolved paints;
every op builds and draws all the brushes, pattern tiles included.

`perf.sh` compiles `perf` against each root separately (two Gradle runs; the
classes and runtime classpath of each side are copied into the run
directory), then runs `runs` process pairs with `java -cp`, alternating the
order ABBA. Each process measures every workload: 100 warm-up samples, 100
timed samples of a fixed op count, `System.nanoTime` per sample, JVM-wide
heap allocation over the timed samples divided by the op count, a sink fed
by every op result and printed, and an untimed checksum of the full result
(pixel CRC, node counts, the resolved paints for `project/paint-servers`;
for splices every node's label, kind and absolute CTM in traversal order plus
each slot's frame, box and paint index). It prints one JSON line per workload.
Output lands in `verification/runs/perf/<baseline-sha>-vs-<candidate-sha>/`
(`+dirty` marks a tree with changes, `-self` the same root twice):
`baseline-NN.jsonl`, `candidate-NN.jsonl`, `order.txt`, `manifest.txt`,
`summary.txt`, `verdict.json`. A full run takes about 5 minutes of timed
runs plus the two builds. Run it on a quiet machine on AC power; other load
widens the spread and turns verdicts UNSTABLE.

The protocol is frozen in `verification/policy/perf.json`, with the reasons
for each number and the pilot noise per workload. Per workload and metric
(time per op and bytes per op), on the per-process medians:

- **PASS**: no significant increase and both sides' spread under the bound.
- **FAIL**: the checksums differ between any two processes, or the candidate
  is larger with an exact one-sided Mann-Whitney U p below `alpha` (0.001)
  and the paired median ratio is above 1 in both halves of the run
  (repeatable). There is no percentage tolerance: a consistent slowdown or
  allocation increase of any size fails.
- **UNSTABLE**: significant but not repeatable across halves, or a side's
  relative IQR across processes above `maxRelativeIqr` (0.15). The run cannot
  rule out a slowdown and decides nothing; it blocks like a FAIL until a
  rerun on a quieter machine passes. A workload whose allocation figure is
  missing in any process is UNSTABLE too (unless it FAILs), and the row names
  those processes.

The gate compares per-process medians and bytes per op only; tail latency
within a process (the p95 recorded per line) is not gated.

Before any statistic, `manifest.txt` must declare the pair count N
(`runs=N`, written before the first pair runs), and the run directory must
hold exactly `baseline-NN.jsonl` and `candidate-NN.jsonl` for every index
0..N-1 and no other process file. Each must be a readable regular file,
non-empty, holding every workload exactly once with a positive finite
`medianNsPerOp`, a `checksum` in the writer's form (lowercase hexadecimal
`Long`, no leading zeros) and a `bytesPerOp` that is a finite number >= 0,
null or absent; otherwise the verdict is BLOCKED. A run cut short of its declared count is BLOCKED, not a smaller run. A run with fewer
pairs than `runs` in the policy prints its rows, then
`verdict: DIAGNOSTIC (non-gating, N pairs < required M)`, and exits 2.

Exit codes: 0 PASS, 1 FAIL, 2 UNSTABLE, BLOCKED or DIAGNOSTIC, 64 usage. The noise pilot is the same
root passed twice; it must PASS for every workload before the policy changes.
The pilot at the baseline (12 pairs, otherwise idle machine) passed all 18
workloads. There, `raster/synthetic-100` had the widest spread, a relative
IQR of 0.108; two earlier pilots stayed at or below 0.085.

Allocation counts every thread, so work moved off the calling thread still
shows. It counts Java heap only, not Skia native memory.

Dropped: a standalone `VektorPipeline.toCanvas` workload. It composes the fit
onto one root node (about 16 ns), and JIT escape analysis decides per process
whether that allocates, so its spread across processes reached 0.55. Its
cost stays inside the draw and raster workloads. The reason is recorded in
`perf.json`.

Not covered: Android device runs (USB phone; none attached when this was
written), iOS devices, browsers, Compose recomposition and frame timing
(the Compose counter tests keep the counts, and `edit-bench.sh` times
headless frames without gating them), cold start and first-font timing,
retained heap.

## Edit and Compose layout microbenchmark

```sh
export ANDROID_HOME=$HOME/Library/Android/sdk
verification/edit-bench.sh /abs/worktree [rounds]
```

Diagnostic only: no thresholds, no verdict. It compiles `perf` against one root
and prints `case  median_ns  p10_ns  p90_ns` rows from a single process. The
projection rows edit, pan, parse and write a small document. The `compose-*` rows
drive `Vektor { Slot(...) }` headlessly, with eight slots under a template clip
and one input target, to show whether a change to slot publication or hit
routing slows layout. The script's header says what each row does per op and
how to compare two roots, which takes several alternating runs of each.

## Not covered yet

Swift (iOS framework) and browser (JS/Wasm) consumers are to be added as
compile-only probes. The `iosApp` host on a simulator and the `webApp` host in
Chrome were started by hand. The UI tests have also run on an iPad mini over USB;
see [iOS UI check](../ios-ui-check.md) for how to run them and the results.

## Notes

`PreparedSvg.drawCanvasTree` takes a `TextMeasurer`, but `vektor-render` puts
`ui-text` on `implementation`, so a Kotlin caller of that API has to declare
`org.jetbrains.compose.ui:ui-text` itself (as `jvm-kotlin` does).
