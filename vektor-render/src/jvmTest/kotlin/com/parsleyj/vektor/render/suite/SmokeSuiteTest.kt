package com.parsleyj.vektor.render.suite

import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Drives [runSuite] against the hand-authored smoke fixtures under
 * `test-resources/smoke/` with an inline manifest.
 *
 * Current expectations:
 * * `solid-transparent-32x32` matches → Pass at SSIM ≥ 90.
 * * `circle-green-64x64` (`<svg>` + `<circle>`) → Pass at SSIM ≥ 85
 *   (the reference is a PIL-supersampled circle, slightly different
 *   from Skia's AA).
 * * `solid-red-32x32` graduated with `<rect>` (issue 06) → Pass at
 *   SSIM ≥ 90 (scores 100: an exact flat-color match).
 * * `ellipse-blue-64x64`, `polygon-orange-64x64` and
 *   `rounded-rect-purple-64x64` (added in issue 06) → Pass at
 *   SSIM ≥ 85 against PIL-supersampled references. These carry the
 *   per-shape pixel proof for issue 06: the resvg shape fixtures
 *   cannot graduate yet because the whole resvg suite renders its
 *   expected PNGs at 2.5× the viewBox, which needs the `toCanvas`
 *   scaling from issue 17.
 * * `gradient-16x16` still needs `<linearGradient>` → asserted Fail
 *   (regression sentinel until issue 11 graduates it).
 */
class SmokeSuiteTest {

    @Test
    fun `harness exercises smoke fixtures end-to-end`() {
        val result = runSuite(SMOKE_ROOT, SMOKE_MANIFEST)

        assertEquals(7, result.walked, "expected 7 smoke fixtures, found ${result.walked}")
        assertEquals(7, result.asserted, "expected 7 assertions, ran ${result.asserted}")
        assertTrue(result.passed, "smoke suite failed: ${result.failures}")
    }

    companion object {
        private val SMOKE_ROOT: Path = Path.of("test-resources/smoke")

        private val SMOKE_MANIFEST = Manifest(
            mapOf(
                "solid-transparent-32x32.svg" to EntryPolicy.Pass(score = 90f),
                "circle-green-64x64.svg" to EntryPolicy.Pass(score = 85f),
                "solid-red-32x32.svg" to EntryPolicy.Pass(score = 90f),
                "ellipse-blue-64x64.svg" to EntryPolicy.Pass(score = 85f),
                "polygon-orange-64x64.svg" to EntryPolicy.Pass(score = 85f),
                "rounded-rect-purple-64x64.svg" to EntryPolicy.Pass(score = 85f),
                "gradient-16x16.svg" to EntryPolicy.Fail(),
            ),
        )

        init {
            require(SMOKE_ROOT.exists()) {
                "smoke fixtures missing at $SMOKE_ROOT (working dir = ${Path.of("").toAbsolutePath()})"
            }
        }
    }
}
