package com.parsleyj.vektor.render.suite

import java.nio.file.Path
import java.util.Locale
import kotlin.io.path.exists
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Shared driver for the Chromium-oracle corpora (charm-icons, WPT `/svg`).
 *
 * Unlike the resvg suite — whose expected PNGs ship from resvg (tiny-skia) — these
 * corpora carry PNGs rasterized by Chromium (Skia) via `tools/oracle/render_oracle.py`.
 * The metric is the same luma×alpha SSIM as [runSuite]; the pairing convention
 * (`foo.svg`↔`foo.png`) and per-entry [Manifest] policy are identical, so the same
 * harness drives them.
 *
 * Two-level gating (issue #127):
 *
 * * **Structural (always enforced):** every fixture pairs with a PNG, VeKTor renders
 *   it at the oracle's dimensions without throwing, and it reaches SSIM scoring —
 *   asserted via [SuiteResult.walked] / [SuiteResult.asserted] equalling [expectedCount].
 * * **SSIM floors (enforced once pinned):** the manifest floors are pinned from a
 *   measured VeKTor-vs-Chromium build (issue #127) and enforced ([enforceFloors] =
 *   true). The advisory mode ([enforceFloors] = false) remains for re-pinning: it
 *   prints every fixture's measured score worst-margin-first instead of failing, so
 *   after adding fixtures one build yields a ready-to-pin floor table.
 *
 * @param root corpus root walked for `.svg` fixtures.
 * @param manifestPath `expected.toml` of per-fixture floors, keyed relative to [root].
 * @param expectedCount tripwire count of fixtures — guards against silent fixture loss.
 * @param label short corpus name used in assertion / advisory messages.
 * @param enforceFloors when true, below-floor fixtures fail the test; when false, they
 *   are printed as an advisory and only structural failures fail.
 */
internal fun runCorpusSuite(
    root: Path,
    manifestPath: Path,
    expectedCount: Int,
    label: String,
    enforceFloors: Boolean,
) {
    require(root.exists()) {
        "$label corpus missing at $root (working dir = ${Path.of("").toAbsolutePath()})"
    }
    val manifest = loadManifest(manifestPath)
    val result = runSuite(root, manifest)

    assertEquals(expectedCount, result.walked, "$label: expected $expectedCount fixtures walked")
    assertEquals(
        expectedCount,
        result.asserted,
        "$label: every fixture must pair with a PNG, match its dimensions, and score; " +
            "structural failures: ${result.failures}",
    )

    if (enforceFloors) {
        assertTrue(result.passed, "$label: fixtures below SSIM floor: ${result.failures}")
    } else {
        // Advisory: emit every fixture's measured VeKTor-vs-Chromium SSIM, worst margin
        // first, so a single CI run yields a ready-to-pin floor table (issue #127).
        val table =
            result.scores
                .sortedBy { it.score - it.floor }
                .joinToString("\n  ") {
                    val mark =
                        if (it.score < it.floor) {
                            "BELOW"
                        } else {
                            "ok   "
                        }
                    String.format(Locale.ROOT, "%s  %6.2f  (floor %5.1f)  %s", mark, it.score, it.floor, it.relPath)
                }
        println(
            "[$label ADVISORY] measured SSIM vs Chromium oracle (floors provisional — issue #127):\n  " + table,
        )
    }
}
