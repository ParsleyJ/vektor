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
 * * `solid-red-32x32` graduated with `<rect>` → Pass at
 *   SSIM ≥ 90 (scores 100: an exact flat-color match).
 * * `ellipse-blue-64x64`, `polygon-orange-64x64` and
 *   `rounded-rect-purple-64x64` → Pass at
 *   SSIM ≥ 85 against PIL-supersampled references.
 * * `circle-green-2x-scale` → Pass at SSIM ≥ 85.
 *   This is a non-1:1 fixture: the SVG has a 64×64 viewBox but the
 *   expected PNG is 128×128. The viewBox fit must scale
 *   the circle up to fill the 2× canvas, proving local-fit works for
 *   non-identity canvases.
 * * `dashed-line-64x64` → Pass at SSIM ≥ 90.
 *   Exercises `stroke-dasharray` rendering.
 * * `currentcolor-inherit-64x64` → Pass at SSIM ≥ 90.
 *   Exercises `currentColor` inheritance through the style cascade into
 *   the stroke paint.
 * * `gradient-16x16` → Pass at SSIM ≥ 98: colours mixed as sRGB values.
 */
class SmokeSuiteTest {
    @Test
    fun `harness exercises smoke fixtures end-to-end`() {
        val result = runSuite(suiteRoot = SMOKE_ROOT, manifest = SMOKE_MANIFEST)

        assertEquals(
            expected = 10,
            actual = result.walked,
            message = "expected 10 smoke fixtures, found ${result.walked}",
        )
        assertEquals(
            expected = 10,
            actual = result.asserted,
            message = "expected 10 assertions, ran ${result.asserted}",
        )
        assertTrue(actual = result.passed, message = "smoke suite failed: ${result.failures}")
    }

    companion object {
        private val SMOKE_ROOT: Path =
            Path.of("test-resources/smoke").also { root ->
                require(value = root.exists()) {
                    "smoke fixtures missing at $root (working dir = ${Path.of("").toAbsolutePath()})"
                }
            }

        private val SMOKE_MANIFEST =
            Manifest(
                entries =
                    mapOf(
                        "solid-transparent-32x32.svg" to EntryPolicy.Pass(score = 90f),
                        "circle-green-64x64.svg" to EntryPolicy.Pass(score = 85f),
                        "solid-red-32x32.svg" to EntryPolicy.Pass(score = 90f),
                        "ellipse-blue-64x64.svg" to EntryPolicy.Pass(score = 85f),
                        "polygon-orange-64x64.svg" to EntryPolicy.Pass(score = 85f),
                        "rounded-rect-purple-64x64.svg" to EntryPolicy.Pass(score = 85f),
                        "circle-green-2x-scale.svg" to EntryPolicy.Pass(score = 85f),
                        "dashed-line-64x64.svg" to EntryPolicy.Pass(score = 90f),
                        "currentcolor-inherit-64x64.svg" to EntryPolicy.Pass(score = 90f),
                        "gradient-16x16.svg" to EntryPolicy.Pass(score = 98f),
                    ),
            )
    }
}
