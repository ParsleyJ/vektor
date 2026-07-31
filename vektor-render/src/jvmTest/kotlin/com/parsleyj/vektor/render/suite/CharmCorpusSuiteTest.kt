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
 * A single floor is pinned from a measured VeKTor-vs-Chromium build (issue #127;
 * range 97.18 .. 100.00): the corpus is homogeneous, so a regression moves the icons
 * together. See `charm-expected.toml` and [runCorpusSuite].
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
         * The floor in `charm-expected.toml` is pinned from a measured VeKTor-vs-Chromium
         * build (issue #127), so below-floor fixtures now fail the build alongside
         * structural regressions.
         */
        private const val ENFORCE_FLOORS = true
    }
}
