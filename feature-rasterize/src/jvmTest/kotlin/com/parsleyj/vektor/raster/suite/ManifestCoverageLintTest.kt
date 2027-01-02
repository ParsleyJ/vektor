package com.parsleyj.vektor.raster.suite

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.relativeTo
import kotlin.streams.asSequence
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Coverage lint for the suite manifests: every fixture the
 * harness walks must carry an explicit entry in its manifest.
 *
 * [runSuite] treats a missing manifest entry as [EntryPolicy.Skip], so
 * before this lint a newly added fixture (or one arriving with a resvg
 * submodule pin bump) was silently ignored — the suite stayed green while
 * asserting nothing. This test surfaces that default: an unlisted fixture
 * now fails the build until it is triaged into a numeric floor, a `"fail"`
 * sentinel, or an explicit `"skip"` with a reason comment.
 *
 * Only *paired* fixtures (an `.svg` with an adjacent `.png`) are linted,
 * mirroring the harness's pairing convention — unpaired files are
 * out-of-suite by design. The stale-entry direction is linted too: an
 * entry whose fixture no longer exists is dead weight after a pin bump.
 *
 * Failure triage and the floor-pinning ritual: `docs/testing.md`.
 */
class ManifestCoverageLintTest {
    @Test
    fun `every paired resvg-suite fixture has an explicit expected-toml entry`() {
        assertManifestCoversSuite(suiteRoot = RESVG_SUITE_ROOT, manifestPath = RESVG_MANIFEST_PATH)
    }

    @Test
    fun `every paired charm corpus fixture has an explicit manifest entry`() {
        assertManifestCoversSuite(suiteRoot = CHARM_ROOT, manifestPath = CHARM_MANIFEST_PATH)
    }

    @Test
    fun `every paired wpt corpus fixture has an explicit manifest entry`() {
        assertManifestCoversSuite(suiteRoot = WPT_ROOT, manifestPath = WPT_MANIFEST_PATH)
    }

    private companion object {
        // Working directory under `:feature-rasterize:jvmTest` is the module root.
        val RESVG_SUITE_ROOT: Path = Path.of("test-resources/resvg-suite/tests")
        val RESVG_MANIFEST_PATH: Path = Path.of("test-resources/expected.toml")
        val CHARM_ROOT: Path = Path.of("test-resources/corpus/charm")
        val CHARM_MANIFEST_PATH: Path = Path.of("test-resources/corpus/charm-expected.toml")
        val WPT_ROOT: Path = Path.of("test-resources/corpus/wpt")
        val WPT_MANIFEST_PATH: Path = Path.of("test-resources/corpus/wpt-expected.toml")
    }
}

/**
 * Assert both lint directions for one suite: no walked+paired fixture is
 * missing from the manifest at [manifestPath], and no manifest entry names
 * a fixture that no longer exists under [suiteRoot].
 */
private fun assertManifestCoversSuite(
    suiteRoot: Path,
    manifestPath: Path,
) {
    require(value = suiteRoot.exists()) {
        "suite root $suiteRoot missing; did you run `git submodule update --init --recursive`?"
    }
    val fixtures = pairedFixtures(suiteRoot = suiteRoot)
    require(value = fixtures.isNotEmpty()) { "no paired fixtures under $suiteRoot" }
    val entries = loadManifest(path = manifestPath).entries.keys

    val unlisted = (fixtures - entries).sorted()
    assertTrue(
        actual = unlisted.isEmpty(),
        message =
            "${unlisted.size} fixture(s) under $suiteRoot have no entry in $manifestPath and " +
                "would be SILENTLY skipped. Triage each into a numeric floor, a \"fail\" " +
                "sentinel, or an explicit \"skip\" with a reason comment (see docs/testing.md):\n  " +
                unlisted.joinToString(separator = "\n  "),
    )

    val stale = (entries - fixtures).sorted()
    assertTrue(
        actual = stale.isEmpty(),
        message =
            "${stale.size} entr(y/ies) in $manifestPath name fixtures that no longer exist " +
                "under $suiteRoot (stale after a pin bump?); remove them:\n  " +
                stale.joinToString(separator = "\n  "),
    )
}

/**
 * The fixtures [runSuite] would score under [suiteRoot]: every `.svg` with
 * an adjacent same-name `.png`, as paths relative to the root (the manifest
 * key format).
 */
private fun pairedFixtures(suiteRoot: Path): Set<String> =
    Files.walk(suiteRoot).use { stream ->
        stream
            .asSequence()
            .filter { it.isRegularFile() && it.extension.equals(other = "svg", ignoreCase = true) }
            .filter { it.resolveSibling("${it.nameWithoutExtension}.png").exists() }
            .map { it.relativeTo(base = suiteRoot).toString() }
            .toSet()
    }
