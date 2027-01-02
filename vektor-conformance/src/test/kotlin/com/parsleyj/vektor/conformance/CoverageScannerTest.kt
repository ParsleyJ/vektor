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

    @Test
    fun `extracts multiple ids from a KDoc covers tag in a test source set`() {
        val root = tempRoot()
        write(
            root = root,
            relPath = "vektor-core/src/commonTest/kotlin/Foo.kt",
            content = "/**\n * $coversTag SVG11.9.2.09, SVG11.9.2.10\n */\nclass Foo",
        )

        val markers = scanMarkers(repoRoot = root)

        assertTrue(actual = markers.containsKey(key = RequirementId(value = "SVG11.9.2.09")))
        assertTrue(actual = markers.containsKey(key = RequirementId(value = "SVG11.9.2.10")))
    }

    @Test
    fun `recognizes an inline covers comment`() {
        val root = tempRoot()
        write(
            root = root,
            relPath = "vektor-parser/src/jvmTest/kotlin/Bar.kt",
            content = "fun t() { $coversComment SVG11.9.7.01 }",
        )

        val markers = scanMarkers(repoRoot = root)

        assertTrue(actual = markers.containsKey(key = RequirementId(value = "SVG11.9.7.01")))
    }

    @Test
    fun `ignores production sources and pruned build dirs`() {
        val root = tempRoot()
        write(
            root = root,
            relPath = "vektor-core/src/commonMain/kotlin/Prod.kt",
            content = "/** $coversTag SVG11.1.1.01 */",
        )
        write(root = root, relPath = "vektor-core/build/generated/Gen.kt", content = "/** $coversTag SVG11.2.2.02 */")

        val markers = scanMarkers(repoRoot = root)

        assertFalse(
            actual = markers.containsKey(key = RequirementId(value = "SVG11.1.1.01")),
            message = "src/main/commonMain must be ignored",
        )
        assertFalse(
            actual = markers.containsKey(key = RequirementId(value = "SVG11.2.2.02")),
            message = "build/ must be pruned",
        )
    }

    @Test
    fun `records the file and line of each marker`() {
        val root = tempRoot()
        write(
            root = root,
            relPath = "vektor-core/src/commonTest/kotlin/Loc.kt",
            content = "\n\n/** $coversTag SVG11.9.2.09 */",
        )

        val refs = scanMarkers(repoRoot = root).getValue(key = RequirementId(value = "SVG11.9.2.09"))

        assertEquals(expected = 1, actual = refs.size)
        val ref = refs.first()
        assertEquals(expected = "vektor-core/src/commonTest/kotlin/Loc.kt", actual = ref.file)
        assertEquals(expected = 3, actual = ref.line)
    }

    @Test
    fun `evaluateCoverage flags dangling markers`() {
        val ghost =
            mapOf(
                pair =
                    RequirementId(value = "SVG11.9.9.99") to setOf(element = TestRef(file = "X.kt", line = 1)),
            )
        val result = evaluateCoverage(requirements = emptyList(), markers = ghost)

        assertFalse(actual = result.ok)
        assertTrue(actual = result.danglingMarkers.containsKey(key = RequirementId(value = "SVG11.9.9.99")))
    }

    @Test
    fun `evaluateCoverage flags an excluded requirement without notes`() {
        val excluded =
            Requirement(
                id = RequirementId(value = "SVG11.9.9.98"),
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

        val result = evaluateCoverage(requirements = listOf(element = excluded), markers = emptyMap())

        assertFalse(actual = result.ok)
        assertTrue(actual = result.unjustifiedExclusions.any { it.id == excluded.id })
    }

    @Test
    fun `evaluateCoverage passes when implemented requirement is covered`() {
        val req =
            Requirement(
                id = RequirementId(value = "SVG11.9.2.09"),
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
        val markers = mapOf(pair = req.id to setOf(element = TestRef(file = "Foo.kt", line = 5)))

        val result = evaluateCoverage(requirements = listOf(element = req), markers = markers)

        assertTrue(actual = result.ok, message = "a covered implemented requirement must pass")
    }

    private fun tempRoot(): File = Files.createTempDirectory("conf-scan").toFile()

    private fun write(
        root: File,
        relPath: String,
        content: String,
    ) {
        val f = File(root, relPath)
        f.parentFile.mkdirs()
        f.writeText(text = content)
    }
}
