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
 * With the real (issue 05) `rasterize`:
 * * `solid-transparent-32x32` still matches → Pass at SSIM ≥ 90.
 * * `circle-green-64x64` is in-scope for the current parser/renderer
 *   (pure `<svg>` + `<circle>`) → Pass at SSIM ≥ 85 (the reference is
 *   a PIL-supersampled circle, slightly different from Skia's AA).
 * * `solid-red-32x32` and `gradient-16x16` still need `<rect>` /
 *   `<linearGradient>` support → asserted Fail (regression sentinels
 *   until issues 06/11 graduate them).
 */
class SmokeSuiteTest {

    @Test
    fun `harness exercises smoke fixtures end-to-end`() {
        val result = runSuite(SMOKE_ROOT, SMOKE_MANIFEST)

        assertEquals(4, result.walked, "expected 4 smoke fixtures, found ${result.walked}")
        assertEquals(4, result.asserted, "expected 4 assertions, ran ${result.asserted}")
        assertTrue(result.passed, "smoke suite failed: ${result.failures}")
    }

    companion object {
        private val SMOKE_ROOT: Path = Path.of("test-resources/smoke")

        private val SMOKE_MANIFEST = Manifest(
            mapOf(
                "solid-transparent-32x32.svg" to EntryPolicy.Pass(score = 90f),
                "circle-green-64x64.svg" to EntryPolicy.Pass(score = 85f),
                "solid-red-32x32.svg" to EntryPolicy.Fail(),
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
