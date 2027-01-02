package knotary.buildlogic

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `tools/knotary-diff.sh`: what a project's rules, enforcers and gate hold that its Knotary version doesn't. */
class KnotaryDiffTest : GateRepository() {
    private val root = File(System.getProperty("knotary.repository"))

    @Test
    fun `a project's own package, project rules and build output are no drift`() {
        git("init", "--quiet", "knotary")
        write(path = "knotary/gate.sh", text = "echo gate\n")
        write(path = "knotary/.claude/rules/04-verification.md", text = "GV-01")
        write(path = "knotary/build-logic/src/main/kotlin/knotary/buildlogic/Graph.kt", text = GRAPH)
        for (side in listOf("knotary", "project")) {
            write(path = "$side/config/detekt/detekt.yml", text = "style:")
            write(path = "$side/architecture-tests/build.gradle.kts", text = "plugins { }")
        }
        git("-C", "knotary", "add", "--all")
        git("-C", "knotary", "commit", "--quiet", "-m", "Knotary")
        git("-C", "knotary", "tag", "v1.0")
        git("init", "--quiet", "project")
        write(path = "project/gradle.properties", text = "knotary.version=1.0\nknotary.package=org.acme\n")
        write(path = "project/gate.sh", text = "echo gate\n")
        write(path = "project/.claude/rules/04-verification.md", text = "GV-01")
        write(
            path = "project/build-logic/src/main/kotlin/org/acme/buildlogic/Graph.kt",
            text =
                "package org.acme.buildlogic\n\n" +
                    "// reads knotary.version, see build-logic/src/main/kotlin/org/acme/buildlogic/Graph.kt\n" +
                    "val id = \"org.acme.graph\"\n",
        )
        write(path = "project/.claude/rules/project-security.md", text = "SEC-01")
        write(path = "project/build-logic/convention/src/Security.kt", text = "class Security")
        write(
            path = "project/architecture-tests/src/test/kotlin/org/acme/architecture/project/SecurityTest.kt",
            text = "class SecurityTest",
        )
        write(path = "project/.gitignore", text = "build/\n")
        write(path = "project/build-logic/build/out.txt", text = "built")
        assertEquals(expected = 0 to "", actual = diff())
        write(path = "project/.claude/rules/04-verification.md", text = "GV-01 changed")
        val (rule, ruleOutput) = diff()
        assertEquals(expected = 1, actual = rule, message = ruleOutput)
        assertTrue(actual = "project/.claude/rules/04-verification.md" in ruleOutput, message = ruleOutput)
        write(path = "project/.claude/rules/04-verification.md", text = "GV-01")
        write(path = "project/gate.sh", text = "echo changed\n")
        val (code, output) = diff()
        assertEquals(expected = 1, actual = code, message = output)
        assertTrue(actual = "-echo gate\n+echo changed" in output, message = output)
    }

    @Test
    fun `a changed generated pack rule is drift`() {
        git("init", "--quiet", "knotary")
        git("init", "--quiet", "project")
        for (side in listOf("knotary", "project")) {
            write(path = "$side/gate.sh", text = "echo gate\n")
            write(path = "$side/.claude/rules/pack-immutable-collections.md", text = "IC-01\n")
        }
        git("-C", "knotary", "add", "--all")
        git("-C", "knotary", "commit", "--quiet", "-m", "Knotary")
        git("-C", "knotary", "tag", "v1.0")
        write(path = "project/gradle.properties", text = "knotary.version=1.0\n")
        assertEquals(expected = 0 to "", actual = diff())
        write(path = "project/.claude/rules/pack-immutable-collections.md", text = "IC-01 changed\n")
        val (code, output) = diff()
        assertEquals(expected = 1, actual = code, message = output)
        assertTrue(actual = "project/.claude/rules/pack-immutable-collections.md" in output, message = output)
    }

    @Test
    fun `without a Knotary clone, a version or its tag it compares nothing, not even with a branch of that name`() {
        git("init", "--quiet", "knotary")
        git("init", "--quiet", "project")
        val script = listOf("bash", root.resolve(relative = "tools/knotary-diff.sh").path)
        val project = repository.resolve(relative = "project")
        assertEquals(
            expected = 2 to "knotary-diff.sh: set KNOTARY_REPO to a clone of Knotary\n",
            actual = run(command = script, directory = project),
        )
        assertEquals(
            expected = 2 to "knotary-diff.sh: no gradle.properties here, which names knotary.version\n",
            actual = diff(),
        )
        write(path = "project/gradle.properties", text = "knotary.version=1.0\n")
        assertNoTag()
        write(path = "knotary/gate.sh", text = "echo gate\n")
        git("-C", "knotary", "add", "--all")
        git("-C", "knotary", "commit", "--quiet", "-m", "Work in progress")
        git("-C", "knotary", "branch", "v1.0")
        assertNoTag()
    }

    @Test
    fun `a project's notice credits are not drift`() {
        git("init", "--quiet", "knotary")
        git("init", "--quiet", "project")
        for (side in listOf("knotary", "project")) {
            write(path = "$side/gate.sh", text = "echo gate\n")
        }
        git("-C", "knotary", "add", "--all")
        git("-C", "knotary", "commit", "--quiet", "-m", "Knotary")
        git("-C", "knotary", "tag", "v1.0")
        write(path = "project/gradle.properties", text = "knotary.version=1.0\n")
        write(path = "project/config/knotary/notice-credits.txt", text = "Mermaid: MIT\n")

        assertEquals(expected = 0 to "", actual = diff())
    }

    @Test
    fun `a project's generated-files list is not drift`() {
        git("init", "--quiet", "knotary")
        git("init", "--quiet", "project")
        for (side in listOf("knotary", "project")) {
            write(path = "$side/gate.sh", text = "echo gate\n")
        }
        git("-C", "knotary", "add", "--all")
        git("-C", "knotary", "commit", "--quiet", "-m", "Knotary")
        git("-C", "knotary", "tag", "v1.0")
        write(path = "project/gradle.properties", text = "knotary.version=1.0\n")
        write(path = "project/config/knotary/generated-files.txt", text = "docs/made.md tools/gen.py\n")

        assertEquals(expected = 0 to "", actual = diff())
    }

    @Test
    fun `a project's review checklist is not drift`() {
        git("init", "--quiet", "knotary")
        git("init", "--quiet", "project")
        for (side in listOf("knotary", "project")) {
            write(path = "$side/gate.sh", text = "echo gate\n")
        }
        git("-C", "knotary", "add", "--all")
        git("-C", "knotary", "commit", "--quiet", "-m", "Knotary")
        git("-C", "knotary", "tag", "v1.0")
        write(path = "project/gradle.properties", text = "knotary.version=1.0\n")
        write(
            path = "project/config/knotary/review-checklist.txt",
            text = "  - Secret handling (AC-01): are secrets loaded at runtime?\n",
        )

        assertEquals(expected = 0 to "", actual = diff())
    }

    @Test
    fun `a changed clock helper is drift, and a project's package doesn't rename it`() {
        git("init", "--quiet", "knotary")
        git("init", "--quiet", "project")
        for (side in listOf("knotary", "project")) {
            write(path = "$side/gate.sh", text = "echo gate\n")
            write(path = "$side/$CLOCK", text = CLOCK_CODE)
        }
        git("-C", "knotary", "add", "--all")
        git("-C", "knotary", "commit", "--quiet", "-m", "Knotary")
        git("-C", "knotary", "tag", "v1.0")
        write(path = "project/gradle.properties", text = "knotary.version=1.0\nknotary.package=org.acme\n")
        assertEquals(expected = 0 to "", actual = diff())
        write(path = "project/$CLOCK", text = "$CLOCK_CODE// changed\n")
        val (code, output) = diff()
        assertEquals(expected = 1, actual = code, message = output)
        assertTrue(actual = "project/$CLOCK" in output, message = output)
    }

    @Test
    fun `a changed cookbook sample or generated cookbook is drift`() {
        git("init", "--quiet", "knotary")
        git("init", "--quiet", "project")
        for (side in listOf("knotary", "project")) {
            write(path = "$side/gate.sh", text = "echo gate\n")
            write(path = "$side/cookbook/example/Recipe.kt", text = "// recipe\n")
            write(path = "$side/docs/cookbook.md", text = "<!-- GENERATED — DO NOT EDIT -->\n# Cookbook\n")
        }
        git("-C", "knotary", "add", "--all")
        git("-C", "knotary", "commit", "--quiet", "-m", "Knotary")
        git("-C", "knotary", "tag", "v1.0")
        write(path = "project/gradle.properties", text = "knotary.version=1.0\n")
        assertEquals(expected = 0 to "", actual = diff())
        write(path = "project/cookbook/example/Recipe.kt", text = "// changed recipe\n")
        val (sampleCode, sampleOutput) = diff()
        assertEquals(expected = 1, actual = sampleCode, message = sampleOutput)
        assertTrue(actual = "cookbook/example/Recipe.kt" in sampleOutput, message = sampleOutput)
        write(path = "project/cookbook/example/Recipe.kt", text = "// recipe\n")
        write(path = "project/docs/cookbook.md", text = "<!-- GENERATED — DO NOT EDIT -->\n# Changed\n")
        val (docCode, docOutput) = diff()
        assertEquals(expected = 1, actual = docCode, message = docOutput)
        assertTrue(actual = "docs/cookbook.md" in docOutput, message = docOutput)
    }

    private fun assertNoTag() {
        val (code, output) = diff()
        assertEquals(expected = 2, actual = code, message = output)
        assertTrue(actual = "has no tag v1.0" in output, message = output)
    }

    private fun diff(): Pair<Int, String> =
        run(
            command = listOf("bash", root.resolve(relative = "tools/knotary-diff.sh").path),
            "KNOTARY_REPO" to repository.resolve(relative = "knotary").path,
            directory = repository.resolve(relative = "project"),
        )

    private companion object {
        const val CLOCK = "test-clock/src/commonMain/kotlin/knotary/testclock/TestClock.kt"
        const val CLOCK_CODE = "package knotary.testclock\n\nfun speedTest() = Unit\n"
        const val GRAPH =
            "package knotary.buildlogic\n\n" +
                "// reads knotary.version, see build-logic/src/main/kotlin/knotary/buildlogic/Graph.kt\n" +
                "val id = \"knotary.graph\"\n"
    }
}
