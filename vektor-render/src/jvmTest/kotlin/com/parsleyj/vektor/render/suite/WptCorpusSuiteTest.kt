package com.parsleyj.vektor.render.suite

import java.nio.file.Path
import kotlin.test.Test

/**
 * Drives a curated slice of the web-platform-tests `/svg` corpus (BSD-3) against
 * Chromium-oracle PNGs.
 *
 * A *diagnostic* corpus: one-feature-per-file reftests (shapes, painting,
 * paint-servers) whose `<metadata>` reftest chrome is visually inert, so each
 * fixture localizes a failure to a single feature — complementing the resvg suite
 * with the actively-maintained W3C conformance corpus.
 *
 * Floors are pinned from a measured VeKTor-vs-Chromium build (issue #127; see
 * `wpt-expected.toml`). Two feature gaps that render visibly wrong — non-invertible
 * `gradientTransform` fallback and SVG2 `rx`/`ry: auto` resolution — are tagged
 * `"fail"`: a sentinel that stays green while the gap exists and fires once VeKTor
 * implements the feature. `<marker>` renders correctly and is pinned normally.
 */
class WptCorpusSuiteTest {
    @Test
    fun `wpt svg corpus renders against the Chromium oracle`() {
        runCorpusSuite(
            root = ROOT,
            manifestPath = MANIFEST,
            expectedCount = 21,
            label = "corpus:wpt",
            enforceFloors = ENFORCE_FLOORS,
        )
    }

    companion object {
        private val ROOT: Path = Path.of("test-resources/corpus/wpt")
        private val MANIFEST: Path = Path.of("test-resources/corpus/wpt-expected.toml")

        /**
         * Floors in `wpt-expected.toml` are pinned from a measured VeKTor-vs-Chromium
         * build (issue #127), so below-floor fixtures now fail the build alongside
         * structural regressions.
         */
        private const val ENFORCE_FLOORS = true
    }
}
