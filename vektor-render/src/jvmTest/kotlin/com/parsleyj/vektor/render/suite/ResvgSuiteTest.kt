package com.parsleyj.vektor.render.suite

import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertFailsWith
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

    companion object {
        // Working directory under `:vektor-render:jvmTest` is the module
        // root, so these relative paths point inside the module's
        // test-resources/.
        private val RESVG_SUITE_ROOT: Path = Path.of("test-resources/resvg-suite/tests")
        private val MANIFEST_PATH: Path = Path.of("test-resources/expected.toml")

        init {
            require(RESVG_SUITE_ROOT.exists()) {
                "resvg-suite submodule not initialized at $RESVG_SUITE_ROOT; " +
                    "run `git submodule update --init --recursive`"
            }
        }
    }
}
