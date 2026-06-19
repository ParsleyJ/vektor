# resvg-test-suite pin

**Upstream:** https://github.com/RazrFalcon/resvg-test-suite
**Pinned commit:** `d8e064337faf01bc5a9579187a56dbdbe3eacc72`

The suite lives under `resvg-suite/` as a git submodule. Per-fixture SVG and
PNG files live in sibling pairs under `resvg-suite/tests/<category>/<name>.{svg,png}`.

## Why pin

Resvg's expected PNGs change as upstream rasterization improves and as new
fixtures land. Pinning prevents `expected.toml` from drifting out of sync with
the bitmaps it scores against.

## How to update

```sh
cd vektor-render/test-resources/resvg-suite
git fetch origin
git checkout <new-sha>
cd -
git add vektor-render/test-resources/resvg-suite
# Update the SHA in this file:
$EDITOR vektor-render/test-resources/RESVG_SUITE_PIN.md
git commit -m "Bump resvg-test-suite pin"
```

After bumping, re-run the suite locally — entries previously passing may
need their SSIM floors adjusted, and new fixtures will appear as implicit
`skip`s in `expected.toml`.

## How to initialize (fresh clone)

The submodule is not auto-fetched. After cloning the VeKTor repo:

```sh
git submodule update --init --recursive
```

CI runs this before `./gradlew :vektor-render:jvmTest`. Local developers must
run it once.

---

## Two-tier floor policy (issue #56)

`expected.toml` uses a **two-tier floor policy** for SSIM floors:

### Tier 1 — JVM-stable oracles

Applies to: shapes, painting, structure, masking, paint-servers.
These render deterministically through Skiko on JVM.

```
floor = floor(liveScore) − MARGIN
```

| Bucket | MARGIN | Typical floor |
|---|---|---|
| liveScore ≥ 99 | 1.0 | 98 |
| liveScore in [95, 99) | 2.0 | 93–96 |
| liveScore in [90, 95) | 2.0 | 92–93 |

These are **tight oracles**: "this fixture is pixel-correct to within 1–2 SSIM points and must stay so."

### Tier 2 — cross-surface / font-dependent sentinels

Applies to: `text/*` (glyph geometry diverges across font environments).

- Floor ≈ 90 (generous sentinel, not a pixel-correctness proof).
- Text-heavy entries use the **rich form** with `text_heavy = true` and
  `per_target` overrides so each future surface can carry its own leeway.
  The `jvm` value equals the live JVM floor (≈ 90); non-jvm values are
  policy leeway for pending on-device surfaces (android/ios/web).

### How to re-graduate fixtures (probe-then-pin workflow)

After any Skiko/JDK update, re-measure live SSIM scores:

```sh
RUN_SCORE_PROBE=1 ./gradlew :vektor-render:jvmTest --tests '*ShapeFixtureScoreProbe*'
# Output: vektor-render/build/shape-fixture-scores.txt (sorted worst-first)
```

Then update `expected.toml` floors following the MARGIN rules above.
Use the **lower** of local and CI scores as the baseline before subtracting
MARGIN (CI Skiko may differ from local). If any fixture now fails with the
new floor, lower the floor by the MARGIN and document why.

### Fixture annotated with METRIC CAVEAT

Text fixtures with black glyphs on a transparent background always score 100
on JVM via Rec601 luma × alpha (luma of black is 0). The `text/font-family`,
`text/font-size`, `text/font-style`, `text/font-weight` blocks at floor 95
assert only "we paint nothing that isn't black there"; the per-glyph proof
lives in `TextRenderTest`'s ink-presence sampling.
