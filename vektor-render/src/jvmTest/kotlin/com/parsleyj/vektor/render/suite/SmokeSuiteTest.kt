package com.parsleyj.vektor.render.suite

import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Drives [runSuite] against the hand-authored smoke fixtures (3 SVG+PNG
 * pairs under `test-resources/smoke/`) with an inline manifest.
 *
 * The stub `Vektor.rasterize` returns a transparent bitmap regardless of
 * input. So at issue 03 time:
 * * `solid-transparent-32x32` matches → asserted Pass at SSIM ≥ 90.
 * * `solid-red-32x32` does not match → asserted Fail (regression sentinel).
 * * `gradient-16x16` does not match → asserted Fail (regression sentinel).
 *
 * When issue 05 lands real rendering, the Fail entries must be graduated
 * to Pass with the new threshold — this test will fail until they are,
 * acting as a forcing function.
 */
class SmokeSuiteTest {

    @Test
    fun `harness exercises smoke fixtures end-to-end`() {
        val result = runSuite(SMOKE_ROOT, SMOKE_MANIFEST)

        assertEquals(3, result.walked, "expected 3 smoke fixtures, found ${result.walked}")
        assertEquals(3, result.asserted, "expected 3 assertions, ran ${result.asserted}")
        assertTrue(result.passed, "smoke suite failed: ${result.failures}")
    }

    companion object {
        private val SMOKE_ROOT: Path = Path.of("test-resources/smoke")

        private val SMOKE_MANIFEST = Manifest(
            mapOf(
                "solid-transparent-32x32.svg" to EntryPolicy.Pass(score = 90f),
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
