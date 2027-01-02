package com.parsleyj.vektor

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/**
 * Structural guard for the build DSL: reads each of the four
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
        val source = findSourceFile(fileName = "Build.kt").let(block = ::assertNotNull)
        assertBannedOperatorsAbsent(source = source, fileName = "Build.kt")
    }

    @Test
    fun `BuildDsl source has no banned operators`() {
        val source = findSourceFile(fileName = "BuildDsl.kt").let(block = ::assertNotNull)
        assertBannedOperatorsAbsent(source = source, fileName = "BuildDsl.kt")
    }

    @Test
    fun `PathBuild source has no banned operators`() {
        val source = findSourceFile(fileName = "PathBuild.kt").let(block = ::assertNotNull)
        assertBannedOperatorsAbsent(source = source, fileName = "PathBuild.kt")
    }

    @Test
    fun `SvgEdits source has no banned operators`() {
        val source = findSourceFile(fileName = "SvgEdits.kt").let(block = ::assertNotNull)
        assertBannedOperatorsAbsent(source = source, fileName = "SvgEdits.kt")
    }
}

private fun assertBannedOperatorsAbsent(
    source: String,
    fileName: String,
) {
    assertFalse(actual = source.contains(other = "!!"), message = "$fileName must not use the !! operator")
    assertFalse(actual = source.contains(other = " as? "), message = "$fileName must not narrow with as?")
}

/**
 * Finds a production source file by name, searching under
 * `src/commonMain/kotlin/` relative to the feature-build module directory.
 * Walks up from the JVM test working directory until the module is found,
 * tolerating Gradle running tests from either the module dir or the repo root.
 * Returns null if the file is not found (so `assertNotNull` in the caller
 * produces an actionable failure rather than an opaque IO error).
 */
private fun findSourceFile(fileName: String): String? {
    val relPaths =
        listOf(
            "feature-build/in-dsl/src/commonMain/kotlin/com/parsleyj/vektor/build/$fileName",
            "feature-build/in-dsl/src/commonMain/kotlin/com/parsleyj/vektor/$fileName",
            "core-document/src/commonMain/kotlin/com/parsleyj/vektor/document/$fileName",
            "src/commonMain/kotlin/com/parsleyj/vektor/build/$fileName",
            "src/commonMain/kotlin/com/parsleyj/vektor/document/$fileName",
            "src/commonMain/kotlin/com/parsleyj/vektor/$fileName",
        )
    var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
    while (dir != null) {
        for (relPath in relPaths) {
            val candidate = File(dir, relPath)
            if (candidate.isFile) {
                return candidate.readText()
            }
        }
        dir = dir.parentFile
    }
    return null
}
