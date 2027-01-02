package com.parsleyj.vektor.raster.suite

import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Drives [runSuite] against the hand-authored custom fixtures under
 * `test-resources/custom-fixtures/` with an inline manifest.
 *
 * These fixtures exercise SVG Tiny 1.2 features using resvg v0.47 CLI PNGs
 * as the ground-truth oracle. Each SVG+PNG pair was generated with:
 *   `resvg --width 500 --height 500 <fixture>.svg <fixture>.png`
 *
 * Current expectations:
 * * `view/view-inert` — a document with two flat-colour rects that also
 *   contains a `<view id="v" viewBox="0 0 50 50"/>`. The `<view>` element
 *   is inert in the default render: it must not suppress or alter the shapes.
 *   → Pass at SSIM floor.
 *
 * Features NOT exercised here (unit-test-only):
 * * `vector-effect="non-scaling-stroke"` — resvg v0.47 does NOT honour this:
 *   under `transform="scale(10)"` it renders the stroke at the SCALED width
 *   (~100 px) rather than the authored device width (~10 px). Using resvg as
 *   an oracle would validate the wrong behaviour. Acceptance is via
 *   `VectorEffectParseTest` T6, which asserts that the projected
 *   `ResolvedStroke.width` equals authored ÷ accumulated-scale.
 * * `<solidColor>` — no CLI renderer (resvg included) implements SVG Tiny 1.2
 *   paint servers; unit-test-only.
 * * `viewport-fill` / `viewport-fill-opacity` — no CLI renderer supports
 *   these SVG Tiny 1.2 presentation attributes; tested in
 *   `ViewportFillRenderTest`.
 */
class CustomFixtureSuiteTest {
    @Test
    fun `custom fixtures render within SSIM floor of resvg oracle`() {
        val result = runSuite(suiteRoot = CUSTOM_ROOT, manifest = CUSTOM_MANIFEST)

        assertEquals(
            expected = 1,
            actual = result.walked,
            message = "expected 1 custom fixture, found ${result.walked}",
        )
        assertEquals(expected = 1, actual = result.asserted, message = "expected 1 assertion, ran ${result.asserted}")
        assertTrue(actual = result.passed, message = "custom fixture suite failed: ${result.failures}")
    }

    companion object {
        private val CUSTOM_ROOT: Path =
            Path.of("test-resources/custom-fixtures").also { root ->
                require(value = root.exists()) {
                    "custom fixtures missing at $root (working dir = ${Path.of("").toAbsolutePath()})"
                }
            }

        private val CUSTOM_MANIFEST =
            Manifest(
                entries =
                    mapOf(
                        pair = "view/view-inert.svg" to EntryPolicy.Pass(score = 90f),
                    ),
            )
    }
}
