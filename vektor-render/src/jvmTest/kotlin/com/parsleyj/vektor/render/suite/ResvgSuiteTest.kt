package com.parsleyj.vektor.render.suite

import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Drives [runSuite] against the vendored resvg-test-suite + the project's
 * `expected.toml`.
 *
 * When the manifest's `[entries]` table is empty, every fixture is
 * implicitly skipped — the test is the smoke check that proves the harness
 * walks the submodule, loads the manifest, and the build wiring is sound.
 * As entries graduate to numeric floors / `"fail"` sentinels, this test
 * starts exercising real comparisons.
 *
 * Issue #56 adds two additional tests:
 *
 * * **oracle-bite (characterization — GREEN from the start):** an inline
 *   [Manifest] with a floor deliberately set above any plausible live score
 *   for `shapes/rect/rounded-rect.svg` must cause [SuiteResult.passed] to
 *   be false, naming that fixture in [SuiteResult.failures]. This pins the
 *   bite behaviour of [checkPolicy] / [runSuite] so it cannot be silently
 *   loosened.
 *
 * * **dead-path guard (RED until issue #56 GREEN step):** the live
 *   [Manifest] loaded from `expected.toml` must contain at least one
 *   [EntryPolicy.Pass] entry with `textHeavy == true` and a non-empty
 *   `perTarget` map. This fails until a text fixture is converted to a
 *   `text_heavy` rich entry with `per_target` overrides in `expected.toml`.
 */
class ResvgSuiteTest {
    @Test
    fun `harness walks resvg-suite and asserts nothing when manifest is empty`() {
        val suiteRoot = RESVG_SUITE_ROOT
        val manifest = loadManifest(MANIFEST_PATH)

        val result = runSuite(suiteRoot, manifest)

        assertTrue(result.walked > 0, "expected to find resvg-suite fixtures; walked=${result.walked}")
        assertTrue(result.passed, "manifest is empty but harness reported failures: ${result.failures}")
    }

    @Test
    fun `missing suite root fails loud with submodule init hint`() {
        val ex =
            assertFailsWith<IllegalArgumentException> {
                runSuite(Path.of("test-resources/resvg-suite-does-not-exist"), Manifest.EMPTY)
            }
        val message = ex.message.let(::assertNotNull)
        assertTrue(
            message.contains("git submodule update --init"),
            "expected submodule-init hint, got: $message",
        )
    }

    /**
     * Characterization guard: pins that [runSuite] actually fails when a manifest floor
     * cannot be met, so the oracle / [checkPolicy] bite cannot be silently removed.
     *
     * Uses an inline [Manifest] with a floor of [IMPOSSIBLE_FLOOR] (> 100, unreachable
     * by any SSIM score) for `shapes/rect/rounded-rect.svg` (live score 99.62–99.87).
     * Asserts [SuiteResult.passed] is false and the fixture is named in
     * [SuiteResult.failures].
     *
     * GREEN from the start — this is not the RED deliverable for issue #56.
     */
    @Test
    fun `oracle bites when floor exceeds live score for a rect fixture`() {
        // Floor of 100.5 is impossible — SSIM is in [0, 100].
        val impossiblyTightManifest =
            Manifest(
                mapOf(
                    "shapes/rect/rounded-rect.svg" to EntryPolicy.Pass(score = IMPOSSIBLE_FLOOR),
                ),
            )

        val result = runSuite(RESVG_SUITE_ROOT, impossiblyTightManifest)

        assertFalse(
            result.passed,
            "a floor above the live score must make the suite fail (oracle bites)",
        )
        assertTrue(
            result.failures.any { "shapes/rect/rounded-rect.svg" in it },
            "expected failure to name shapes/rect/rounded-rect.svg; failures: ${result.failures}",
        )
    }

    /**
     * Dead-path guard: ensures the [EntryPolicy.Pass] `perTarget`/`textHeavy` branch
     * has at least one live user in [MANIFEST_PATH], keeping that code path exercised
     * end-to-end and preventing silent regression of Tier-2 (text-heavy) floor tiering.
     *
     * Fails until `expected.toml` contains at least one rich entry with
     * `text_heavy = true` and a non-empty `per_target` map (issue #56 AC1 — route-b
     * closure). The [ManifestTest] unit tests cover parse correctness; this test
     * covers liveness in the real manifest.
     *
     * RED until the GREEN step converts a text fixture (e.g. `text/text/simple-case.svg`)
     * to a rich Tier-2 entry in `expected.toml`.
     */
    @Test
    fun `manifest exercises the per_target text_heavy path with at least one real entry`() {
        val manifest = loadManifest(MANIFEST_PATH)

        val richTextHeavyEntries =
            manifest.entries.values
                .filterIsInstance<EntryPolicy.Pass>()
                .filter { it.textHeavy && it.perTarget.isNotEmpty() }

        assertTrue(
            richTextHeavyEntries.isNotEmpty(),
            "expected at least one text_heavy entry with per_target overrides in expected.toml; " +
                "the rich-entry path must not be dead (issue #56 AC1 — route-b closure)",
        )
    }

    companion object {
        // Working directory under `:vektor-render:jvmTest` is the module
        // root, so these relative paths point inside the module's
        // test-resources/.
        private val RESVG_SUITE_ROOT: Path = Path.of("test-resources/resvg-suite/tests")
        private val MANIFEST_PATH: Path = Path.of("test-resources/expected.toml")

        // A floor higher than any possible SSIM score (max is 100).
        // Used by the oracle-bite characterization test to prove the
        // harness actually fails when a floor cannot be met.
        private const val IMPOSSIBLE_FLOOR = 100.5f

        init {
            require(RESVG_SUITE_ROOT.exists()) {
                "resvg-suite submodule not initialized at $RESVG_SUITE_ROOT; " +
                    "run `git submodule update --init --recursive`"
            }
        }
    }
}
