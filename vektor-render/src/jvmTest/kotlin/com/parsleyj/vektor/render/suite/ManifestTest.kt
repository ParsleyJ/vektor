package com.parsleyj.vektor.render.suite

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ManifestTest {
    @Test
    fun `empty manifest yields no entries`() {
        val manifest = parseManifest("")
        assertEquals(emptyMap(), manifest.entries)
    }

    @Test
    fun `header-only manifest yields no entries`() {
        val manifest = parseManifest("[entries]\n")
        assertEquals(emptyMap(), manifest.entries)
    }

    @Test
    fun `missing entry resolves to Skip`() {
        val manifest = parseManifest("[entries]\n")
        assertEquals(EntryPolicy.Skip, manifest.policyFor("anything.svg"))
    }

    @Test
    fun `bare integer becomes a Pass with that score`() {
        val manifest =
            parseManifest(
                """
                [entries]
                "shapes/rect.svg" = 90
                """.trimIndent(),
            )
        val policy = manifest.policyFor("shapes/rect.svg")
        assertIs<EntryPolicy.Pass>(policy)
        assertEquals(90f, policy.score)
        assertEquals(expected = false, actual = policy.textHeavy)
        assertEquals(emptyMap(), policy.perTarget)
    }

    @Test
    fun `bare float becomes a Pass with that score`() {
        val manifest =
            parseManifest(
                """
                [entries]
                "shapes/rect.svg" = 87.5
                """.trimIndent(),
            )
        val policy = manifest.policyFor("shapes/rect.svg")
        assertIs<EntryPolicy.Pass>(policy)
        assertEquals(87.5f, policy.score)
    }

    @Test
    fun `string skip becomes Skip`() {
        val manifest =
            parseManifest(
                """
                [entries]
                "shapes/rect.svg" = "skip"
                """.trimIndent(),
            )
        assertEquals(EntryPolicy.Skip, manifest.policyFor("shapes/rect.svg"))
    }

    @Test
    fun `string fail becomes Fail with default threshold`() {
        val manifest =
            parseManifest(
                """
                [entries]
                "shapes/rect.svg" = "fail"
                """.trimIndent(),
            )
        val policy = manifest.policyFor("shapes/rect.svg")
        assertIs<EntryPolicy.Fail>(policy)
        assertEquals(EntryPolicy.DEFAULT_FAIL_THRESHOLD, policy.threshold)
    }

    @Test
    fun `inline table with score becomes Pass`() {
        val manifest =
            parseManifest(
                """
                [entries]
                "shapes/rect.svg" = { score = 85 }
                """.trimIndent(),
            )
        val policy = manifest.policyFor("shapes/rect.svg")
        assertIs<EntryPolicy.Pass>(policy)
        assertEquals(85f, policy.score)
    }

    @Test
    fun `inline table with per-target overrides`() {
        val manifest =
            parseManifest(
                """
                [entries]
                "text/sample.svg" = { score = 90, text_heavy = true, per_target = { android = 88, web = 80, jvm = 90 } }
                """.trimIndent(),
            )
        val policy = manifest.policyFor("text/sample.svg")
        assertIs<EntryPolicy.Pass>(policy)
        assertEquals(90f, policy.score)
        assertEquals(expected = true, actual = policy.textHeavy)
        assertEquals(88f, policy.perTarget["android"])
        assertEquals(80f, policy.perTarget["web"])
        assertEquals(90f, policy.perTarget["jvm"])
    }

    @Test
    fun `per-target override is used by thresholdFor`() {
        val manifest =
            parseManifest(
                """
                [entries]
                "x.svg" = { score = 90, per_target = { ios = 85 } }
                """.trimIndent(),
            )
        val policy = manifest.policyFor("x.svg")
        assertIs<EntryPolicy.WithThreshold>(policy)
        assertEquals(85f, policy.thresholdFor(target = "ios"))
        assertEquals(90f, policy.thresholdFor(target = "jvm"))
    }

    @Test
    fun `text_heavy without per_target overrides is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            parseManifest(
                """
                [entries]
                "text/x.svg" = { score = 90, text_heavy = true }
                """.trimIndent(),
            )
        }
    }

    @Test
    fun `unknown string tag is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            parseManifest(
                """
                [entries]
                "x.svg" = "todo"
                """.trimIndent(),
            )
        }
    }

    @Test
    fun `rich entry missing score is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            parseManifest(
                """
                [entries]
                "x.svg" = { text_heavy = true, per_target = { jvm = 90 } }
                """.trimIndent(),
            )
        }
    }

    // ---- sentinel behavior: Fail entries must fire when score exceeds floor ---

    /**
     * A [EntryPolicy.Fail] entry whose live SSIM score equals or exceeds the
     * threshold must appear as a failure in [SuiteResult.failures] — the
     * sentinel exists precisely to force graduation when the implementation
     * catches up.
     *
     * This test uses the smoke root with `solid-transparent-32x32.svg` (a
     * blank canvas that scores 100 against its expected PNG) tagged as
     * [EntryPolicy.Fail]. The suite must report `passed = false` and name
     * the fixture in its failure list.
     */
    @Test
    fun `Fail sentinel fires when fixture score exceeds the floor`() {
        val smokeRoot: Path = Path.of("test-resources/smoke")
        val manifest =
            Manifest(
                mapOf(
                    // solid-transparent-32x32.svg is a blank SVG; its expected PNG
                    // is also blank, so the SSIM is 100 — well above the default
                    // Fail threshold of 90. The sentinel must trip.
                    "solid-transparent-32x32.svg" to EntryPolicy.Fail(),
                ),
            )

        val result = runSuite(smokeRoot, manifest)

        assertFalse(result.passed, "expected sentinel to fire for solid-transparent-32x32.svg but result.passed was true")
        assertTrue(
            result.failures.any { "solid-transparent-32x32.svg" in it },
            "expected solid-transparent-32x32.svg to appear in failures, got: ${result.failures}",
        )
    }

    @Test
    fun `mixed scalar and rich entries coexist`() {
        val manifest =
            parseManifest(
                """
                [entries]
                "simple.svg" = 90
                "skipped.svg" = "skip"
                "failed.svg" = "fail"
                "rich.svg" = { score = 85, per_target = { ios = 80 } }
                """.trimIndent(),
            )
        assertEquals(4, manifest.entries.size)
        assertIs<EntryPolicy.Pass>(manifest.policyFor("simple.svg"))
        assertEquals(EntryPolicy.Skip, manifest.policyFor("skipped.svg"))
        assertIs<EntryPolicy.Fail>(manifest.policyFor("failed.svg"))
        assertIs<EntryPolicy.Pass>(manifest.policyFor("rich.svg"))
    }
}
