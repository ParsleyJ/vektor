package com.parsleyj.vektor.render.suite

import java.nio.file.Path
import kotlin.test.Test

/**
 * Drives the Wikimedia Commons corpus (CC0 / public domain files from
 * Category:Valid SVG; provenance in `NOTICE`) against Chromium-oracle PNGs.
 *
 * A real-world *breadth* corpus of maps, diagrams and illustrations, text-free
 * because fonts are not pinned. Its references were rendered with macOS
 * chromium-1194, not the pinned Linux build (see `ORACLE_PIN.md`). Per-fixture
 * floors are pinned from a measured VeKTor-vs-Chromium build (issue #127); see
 * `wikimedia-expected.toml` and [runCorpusSuite].
 */
class WikimediaCorpusSuiteTest {
    @Test
    fun `wikimedia corpus renders against the Chromium oracle`() {
        runCorpusSuite(
            root = ROOT,
            manifestPath = MANIFEST,
            expectedCount = EXPECTED_COUNT,
            label = "corpus:wikimedia",
            enforceFloors = ENFORCE_FLOORS,
        )
    }

    companion object {
        private val ROOT: Path = Path.of("test-resources/corpus/wikimedia")
        private val MANIFEST: Path = Path.of("test-resources/corpus/wikimedia-expected.toml")
        private const val EXPECTED_COUNT = 21

        /** Floors in `wikimedia-expected.toml` are pinned from a measured build (issue #127). */
        private const val ENFORCE_FLOORS = true
    }
}
