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
cd feature-rasterize/test-resources/resvg-suite
git fetch origin
git checkout <new-sha>
cd -
git add feature-rasterize/test-resources/resvg-suite
# Update the SHA in this file:
$EDITOR feature-rasterize/test-resources/RESVG_SUITE_PIN.md
git commit -m "Bump resvg-test-suite pin"
```

After bumping, re-run the suite locally — entries previously passing may
need their SSIM floors adjusted. Add an explicit entry for each new paired
fixture: `ManifestCoverageLintTest` rejects missing or stale entries.

## How to initialize (fresh clone)

The submodule is not auto-fetched. After cloning the VeKTor repo:

```sh
git submodule update --init --recursive
```

CI runs this before `./gradlew :feature-rasterize:jvmTest`. Local developers must
run it once.

---

## Floor policy

See the [two-tier floor policy](../../docs/testing.md#two-tier-floor-policy).

### How to re-graduate fixtures (probe-then-pin workflow)

After any Skiko/JDK update, re-measure live SSIM scores:

```sh
RUN_SCORE_PROBE=1 ./gradlew :feature-rasterize:jvmTest --tests '*ShapeFixtureScoreProbe*'
# Output: feature-rasterize/build/shape-fixture-scores.txt (sorted worst-first)
```

Then update `expected.toml` floors following the linked margin rules.
Use the **lower** of local and CI scores as the baseline before subtracting
MARGIN (CI Skiko may differ from local). If any fixture now fails with the
new floor, lower the floor by the MARGIN and document why.

### Fixture annotated with METRIC CAVEAT

Text fixtures with black glyphs on a transparent background always score 100
on JVM via Rec601 luma × alpha (luma of black is 0). The `text/font-family`,
`text/font-size`, `text/font-style`, `text/font-weight` blocks at floor 95
assert only "we paint nothing that isn't black there"; the per-glyph proof
lives in `TextRenderTest`'s ink-presence sampling.
