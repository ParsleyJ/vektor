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
 * `marker-*.svg` exercise `<marker>`, which VeKTor defers (PAI-9); they are expected
 * to score low against the oracle and should graduate to `"skip"`/`"fail"` when floors
 * are pinned. Floors are advisory until VeKTor-probed; see [runCorpusSuite].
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
         * Flip to true once `RUN_SCORE_PROBE` pins real VeKTor-vs-Chromium floors
         * in `wpt-expected.toml` (issue #127). Until then, floors are advisory and
         * only structural regressions fail the build.
         */
        private const val ENFORCE_FLOORS = false
    }
}
