package com.parsleyj.vektor

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/**
 * Structural guard for the vektor-build module: reads each of the four
 * production source files and asserts the house rules hold — no unsafe `!!`
 * and no `as?` narrowing.
 *
 * Lives in `jvmTest` rather than `commonTest` because `commonTest` has no
 * portable file reader and adding a platform I/O dependency solely for this
 * guard would be wasteful; `java.io.File` is JVM stdlib, no new dependency.
 */
class BuildSourceGuardTest {
    @Test
    fun `Build source has no banned operators`() {
        val source = findSourceFile("Build.kt").let(::assertNotNull)
        assertBannedOperatorsAbsent(source, "Build.kt")
    }

    @Test
    fun `BuildDsl source has no banned operators`() {
        val source = findSourceFile("BuildDsl.kt").let(::assertNotNull)
        assertBannedOperatorsAbsent(source, "BuildDsl.kt")
    }

    @Test
    fun `PathBuild source has no banned operators`() {
        val source = findSourceFile("PathBuild.kt").let(::assertNotNull)
        assertBannedOperatorsAbsent(source, "PathBuild.kt")
    }

    @Test
    fun `SvgEdits source has no banned operators`() {
        val source = findSourceFile("SvgEdits.kt").let(::assertNotNull)
        assertBannedOperatorsAbsent(source, "SvgEdits.kt")
    }
}

private fun assertBannedOperatorsAbsent(
    source: String,
    fileName: String,
) {
    assertFalse(source.contains("!!"), "$fileName must not use the !! operator")
    assertFalse(source.contains(" as? "), "$fileName must not narrow with as?")
}

/**
 * Finds a production source file by name, searching under
 * `src/commonMain/kotlin/` relative to the vektor-build module directory.
 * Walks up from the JVM test working directory until the module is found,
 * tolerating Gradle running tests from either the module dir or the repo root.
 * Returns null if the file is not found (so `assertNotNull` in the caller
 * produces an actionable failure rather than an opaque IO error).
 */
private fun findSourceFile(fileName: String): String? {
    val relPaths =
        listOf(
            "src/commonMain/kotlin/com/parsleyj/vektor/$fileName",
            "src/commonMain/kotlin/com/parsleyj/vektor/build/$fileName",
        )
    var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
    while (dir != null) {
        for (relPath in relPaths) {
            val direct = File(dir, relPath)
            if (direct.isFile) {
                return direct.readText()
            }
            val nested = File(dir, "vektor-build/$relPath")
            if (nested.isFile) {
                return nested.readText()
            }
        }
        dir = dir.parentFile
    }
    return null
}
