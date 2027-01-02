# Render-suite failures: `expected.toml` policy and triage

This page is the interpreter for render-suite failures. It documents the
manifest policy behind `feature-rasterize/test-resources/expected.toml` (and the
corpus manifests), gives the decision tree for acting on a failed fixture,
and records the floor re-pin ritual. For the map of *which suite guards
which change*, see [`testing-map.md`](testing-map.md).

## The manifests

Every pixel suite is driven by the same harness (`suite/SuiteHarness.kt`,
`runSuite`) and the same per-fixture policy file format (parsed by
`suite/Manifest.kt`):

| Suite | Fixtures | Manifest | Oracle |
|---|---|---|---|
| `ResvgSuiteTest` | `test-resources/resvg-suite/tests/` (submodule) | `test-resources/expected.toml` | resvg (tiny-skia) PNGs — ADR-0013 |
| `CharmCorpusSuiteTest` | `test-resources/corpus/charm/` | `corpus/charm-expected.toml` | Chromium PNGs — ADR-0022 |
| `WptCorpusSuiteTest` | `test-resources/corpus/wpt/` | `corpus/wpt-expected.toml` | Chromium PNGs — ADR-0022 |
| `WikimediaCorpusSuiteTest` | `test-resources/corpus/wikimedia/` | `corpus/wikimedia-expected.toml` | macOS Chromium PNGs — see `ORACLE_PIN.md` |
| `CustomFixtureSuiteTest` | `test-resources/custom-fixtures/` | inline in the test | resvg CLI PNGs — ADR-0013 |
| `SmokeSuiteTest` | `test-resources/smoke/` | inline in the test | hand-authored PNGs |

One metric everywhere: **luma×alpha SSIM** in `[0, 100]`, compared per
fixture against a pinned floor. A fixture is an `.svg` paired with an
adjacent same-name `.png`; unpaired files are out-of-suite.

## Policy vocabulary

Each `[entries]` key is a fixture path relative to the suite root; the value
is one of four forms:

```toml
"path/to/fixture.svg" = 98         # numeric SSIM floor — must score >= 98
"path/to/skipped.svg" = "skip"     # not asserted; always carries a reason comment
"path/to/gap.svg"     = "fail"     # regression sentinel for a known gap
"path/to/text.svg"    = { score = 90, text_heavy = true,
                          per_target = { android = 88, desktop = 90, ios = 85, web = 80, jvm = 90 } }
```

- **Numeric floor** — a ratchet: `floor(measured) − margin`. Scores may
  drift within the margin; a real regression fails loudly.
- **`"skip"`** — nothing is asserted. Legitimate for features VeKTor does
  not implement, fixtures whose oracle is wrong for us, or untriaged
  backlog — but the reason must be in a comment next to the entry.
- **`"fail"`** — asserted to score *below* 90 today. The build stays green
  while the gap persists and **fails when the fixture starts passing**,
  telling you to graduate it to a numeric floor. If your feature work trips
  a "graduate to a numeric floor" failure, that is good news: measure and pin.
- **Rich form** — a floor plus `per_target` overrides
  (jvm/android/desktop/ios/web). Required when `text_heavy = true`: font
  glyph geometry varies enough across surfaces that a uniform floor is
  unrealistic.

**No implicit skips in linted suites.** The harness still treats a missing entry as a skip,
but `ManifestCoverageLintTest` fails the build for resvg, charm, and WPT when a walked,
paired fixture has no manifest entry — and when an entry names a fixture
that no longer exists (stale after a pin bump). Triage new fixtures explicitly
in every suite, including Wikimedia, which is not covered by this lint.

## A fixture failed — the decision tree

1. **Read the failure line.** It has three shapes:
   - `SSIM <score> < required <floor>` — a floor was violated → step 2.
   - `SSIM <score> >= 90 but entry is tagged 'fail'; graduate to a numeric
     floor` — your change fixed a known gap → step 5.
   - a lint failure from `ManifestCoverageLintTest` — a fixture has no
     entry (or an entry went stale) → step 6.

2. **Is it a regression?** Diff mentally against your change: does it touch
   the feature the fixture exercises (path geometry, paint servers, text,
   filters…)? Render the fixture and eyeball it if unsure (the score probe
   in step 3 prints per-fixture scores; headless render tests show how to
   rasterize one document). If your change plausibly altered those pixels
   for the worse → **fix the code**, do not touch the floor.

3. **Is it a drifted floor?** If the rendering is visually right and the
   score sits just under the floor (fractions of a point, often after a
   toolchain/Skia bump), re-measure and re-pin:

   ```sh
   RUN_SCORE_PROBE=1 ./gradlew :feature-rasterize:jvmTest --tests '*ShapeFixtureScoreProbe*'
   # output: vektor-render/build/shape-fixture-scores.txt (sorted worst-first)
   ```

   Use the **lower** of local and CI scores as the live baseline, then apply
   the two-tier margins below. For the Chromium corpora, flip the suite's
   `enforceFloors` to false for one run instead — it prints a ready-to-pin
   floor table worst-margin-first (`CorpusSuite.kt`).

4. **Is it a known gap that regressed further, or a new gap?** If the
   feature is genuinely unimplemented or the oracle is wrong for VeKTor,
   the entry becomes `"fail"` (scores < 90: keeps the sentinel armed) or
   `"skip"` (with the reason in a comment — e.g. the luminance-mask sRGB
   gap skips its fixtures with reasons). Prefer `"fail"` when a future
   implementation should be forced to graduate the entry.

5. **A `"fail"` sentinel started passing.** Measure the live score (step 3),
   convert the entry to a numeric floor with the margin rules below, and
   mention the graduation in the commit that made it pass.

6. **Lint failure.** New fixture: add an entry — a measured floor if the
   feature works, `"fail"` if it is a known gap scoring < 90, `"skip"` with
   a reason otherwise. Stale entry: delete it (pin bumps remove fixtures).

## Two-tier floor policy

- **Tier 1 — JVM-stable oracles** (shapes, painting, structure,
  paint-servers, masking; deterministic Skia output on JVM):
  `floor = floor(liveScore) − MARGIN`, with `MARGIN = 1.0` when
  `liveScore ≥ 99` and `MARGIN = 2.0` when `liveScore < 99`.
  Example: live 99.62 → floor 98; live 96.67 → floor 94;
  scores in `[90, 95)` give floors 88–92.
- **Tier 2 — cross-surface / font-dependent sentinels** (`text/*`):
  generous floor ≈ 90, rich form with `text_heavy = true` and `per_target`
  overrides so each surface carries its own leeway (jvm value = live score;
  non-jvm values are policy leeway for pending on-device surfaces).

## Oracles and pins

- **resvg suite** (submodule, pinned SHA): pin bump procedure and floor
  re-check in `feature-rasterize/test-resources/RESVG_SUITE_PIN.md`.
- **Chromium oracle** (charm/wpt corpus PNGs, committed):
  `tools/oracle/render_oracle.py`; regeneration procedure in
  `tools/oracle/ORACLE_PIN.md`. Decision record: ADR-0022.
- **Custom fixtures** (resvg CLI as oracle for features its suite doesn't
  cover) and **unit-test-only acceptance** (features resvg lacks entirely):
  ADR-0013. The suite-by-suite map lives in `testing-map.md`.
