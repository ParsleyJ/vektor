package com.parsleyj.vektor.render.suite

import java.nio.file.Path
import kotlin.test.Test

/**
 * Drives the charm-icons corpus (MIT, github.com/jaynewey/charm-icons) against
 * Chromium-oracle PNGs.
 *
 * A real-world *breadth* corpus: 30 simple line icons (stroke geometry, round
 * joins/caps) that prove VeKTor renders ordinary icons like a browser. Each icon
 * is recolored `currentColor` → `#3366cc` in the vendored SVG so the luma×alpha
 * metric is non-vacuous (black content is invisible to it). Because a single icon
 * exercises many features at once, a failure signals *something* is off, not *what*
 * — see the WPT corpus ([WptCorpusSuiteTest]) for one-feature-per-file diagnosis.
 *
 * Floors are advisory until VeKTor-probed; see [runCorpusSuite].
 */
class CharmCorpusSuiteTest {
    @Test
    fun `charm-icons corpus renders against the Chromium oracle`() {
        runCorpusSuite(
            root = ROOT,
            manifestPath = MANIFEST,
            expectedCount = 30,
            label = "corpus:charm",
            enforceFloors = ENFORCE_FLOORS,
        )
    }

    companion object {
        private val ROOT: Path = Path.of("test-resources/corpus/charm")
        private val MANIFEST: Path = Path.of("test-resources/corpus/charm-expected.toml")

        /**
         * Flip to true once `RUN_SCORE_PROBE` pins real VeKTor-vs-Chromium floors
         * in `charm-expected.toml` (issue #127). Until then, floors are advisory and
         * only structural regressions fail the build.
         */
        private const val ENFORCE_FLOORS = false
    }
}
