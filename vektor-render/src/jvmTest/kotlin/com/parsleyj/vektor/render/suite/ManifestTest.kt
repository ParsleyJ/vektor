package com.parsleyj.vektor.render.suite

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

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
        val manifest = parseManifest(
            """
            [entries]
            "shapes/rect.svg" = 90
            """.trimIndent(),
        )
        val policy = manifest.policyFor("shapes/rect.svg")
        assertIs<EntryPolicy.Pass>(policy)
        assertEquals(90f, policy.score)
        assertEquals(false, policy.textHeavy)
        assertEquals(emptyMap(), policy.perTarget)
    }

    @Test
    fun `bare float becomes a Pass with that score`() {
        val manifest = parseManifest(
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
        val manifest = parseManifest(
            """
            [entries]
            "shapes/rect.svg" = "skip"
            """.trimIndent(),
        )
        assertEquals(EntryPolicy.Skip, manifest.policyFor("shapes/rect.svg"))
    }

    @Test
    fun `string fail becomes Fail with default threshold`() {
        val manifest = parseManifest(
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
        val manifest = parseManifest(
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
        val manifest = parseManifest(
            """
            [entries]
            "text/sample.svg" = { score = 90, text_heavy = true, per_target = { android = 88, web = 80, jvm = 90 } }
            """.trimIndent(),
        )
        val policy = manifest.policyFor("text/sample.svg")
        assertIs<EntryPolicy.Pass>(policy)
        assertEquals(90f, policy.score)
        assertEquals(true, policy.textHeavy)
        assertEquals(88f, policy.perTarget["android"])
        assertEquals(80f, policy.perTarget["web"])
        assertEquals(90f, policy.perTarget["jvm"])
    }

    @Test
    fun `per-target override is used by thresholdFor`() {
        val manifest = parseManifest(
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

    @Test
    fun `mixed scalar and rich entries coexist`() {
        val manifest = parseManifest(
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
