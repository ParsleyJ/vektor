package com.parsleyj.vektor.conformance

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CoverageScannerTest {
    // Assembled at runtime so this source file contains no contiguous marker
    // token — otherwise the real ConformanceTraceabilityTest gate would scan
    // this file and pick these fixtures up as live coverage.
    private val coversTag = "@" + "covers"
    private val coversComment = "// " + "covers:"

    private fun tempRoot(): File = Files.createTempDirectory("conf-scan").toFile()

    private fun write(
        root: File,
        relPath: String,
        content: String,
    ) {
        val f = File(root, relPath)
        f.parentFile.mkdirs()
        f.writeText(content)
    }

    @Test
    fun `extracts multiple ids from a KDoc covers tag in a test source set`() {
        val root = tempRoot()
        write(
            root,
            "vektor-core/src/commonTest/kotlin/Foo.kt",
            "/**\n * $coversTag SVG11.9.2.09, SVG11.9.2.10\n */\nclass Foo",
        )

        val markers = scanMarkers(root)

        assertTrue(markers.containsKey(RequirementId("SVG11.9.2.09")))
        assertTrue(markers.containsKey(RequirementId("SVG11.9.2.10")))
    }

    @Test
    fun `recognizes an inline covers comment`() {
        val root = tempRoot()
        write(root, "vektor-parser/src/jvmTest/kotlin/Bar.kt", "fun t() { $coversComment SVG11.9.7.01 }")

        val markers = scanMarkers(root)

        assertTrue(markers.containsKey(RequirementId("SVG11.9.7.01")))
    }

    @Test
    fun `ignores production sources and pruned build dirs`() {
        val root = tempRoot()
        write(root, "vektor-core/src/commonMain/kotlin/Prod.kt", "/** $coversTag SVG11.1.1.01 */")
        write(root, "vektor-core/build/generated/Gen.kt", "/** $coversTag SVG11.2.2.02 */")

        val markers = scanMarkers(root)

        assertFalse(markers.containsKey(RequirementId("SVG11.1.1.01")), "src/main/commonMain must be ignored")
        assertFalse(markers.containsKey(RequirementId("SVG11.2.2.02")), "build/ must be pruned")
    }

    @Test
    fun `records the file and line of each marker`() {
        val root = tempRoot()
        write(root, "vektor-core/src/commonTest/kotlin/Loc.kt", "\n\n/** $coversTag SVG11.9.2.09 */")

        val refs = scanMarkers(root).getValue(RequirementId("SVG11.9.2.09"))

        assertEquals(1, refs.size)
        val ref = refs.first()
        assertEquals("vektor-core/src/commonTest/kotlin/Loc.kt", ref.file)
        assertEquals(3, ref.line)
    }

    @Test
    fun `evaluateCoverage flags dangling markers`() {
        val ghost = mapOf(RequirementId("SVG11.9.9.99") to setOf(TestRef("X.kt", 1)))
        val result = evaluateCoverage(emptyList(), ghost)

        assertFalse(result.ok)
        assertTrue(result.danglingMarkers.containsKey(RequirementId("SVG11.9.9.99")))
    }

    @Test
    fun `evaluateCoverage flags an excluded requirement without notes`() {
        val excluded =
            Requirement(
                id = RequirementId("SVG11.9.9.98"),
                chapter = 9,
                section = "9.9",
                anchor = null,
                level = Level.MAY,
                text = "informative",
                textSha = null,
                status = Status.OutOfScope,
                notes = "",
                adr = null,
            )

        val result = evaluateCoverage(listOf(excluded), emptyMap())

        assertFalse(result.ok)
        assertTrue(result.unjustifiedExclusions.any { it.id == excluded.id })
    }

    @Test
    fun `evaluateCoverage passes when implemented requirement is covered`() {
        val req =
            Requirement(
                id = RequirementId("SVG11.9.2.09"),
                chapter = 9,
                section = "9.2",
                anchor = null,
                level = Level.MUST,
                text = "covered",
                textSha = null,
                status = Status.Implemented,
                notes = "",
                adr = null,
            )
        val markers = mapOf(req.id to setOf(TestRef("Foo.kt", 5)))

        val result = evaluateCoverage(listOf(req), markers)

        assertTrue(result.ok, "a covered implemented requirement must pass")
    }
}
