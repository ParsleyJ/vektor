package com.parsleyj.vektor.core.paint

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/**
 * Structural guard for the paint-resolution sources (the server/fallback logic lives
 * in the single owner `paint/internal/domain/PaintProjection.kt`): reads the owner and the two
 * per-server-type lowering files as text and asserts the house rules hold at
 * the seam the refactor touches: no unsafe `!!`, no `as?` narrowing, and no
 * `as` cast to the sealed gradient template or `Svg` node types (the refactor
 * must dispatch via exhaustive `when`, not casts).
 *
 * Lives in `jvmTest` rather than `commonTest` because `commonTest` has no
 * portable file reader and the plan forbids adding a platform dependency
 * purely for this guard; `java.io.File` is JVM stdlib, no new dependency.
 */
class PaintResolutionSourceGuardTest {
    @Test
    fun `GradientResolution source has no banned operators`() {
        val source = readSourceFile(relativePath = GRADIENT_RESOLUTION_RELATIVE_PATH).let(block = ::assertNotNull)
        assertBannedOperatorsAbsent(source = source, fileName = "GradientResolution.kt")
    }

    @Test
    fun `PatternResolution source has no banned operators`() {
        val source = readSourceFile(relativePath = PATTERN_RESOLUTION_RELATIVE_PATH).let(block = ::assertNotNull)
        assertBannedOperatorsAbsent(source = source, fileName = "PatternResolution.kt")
    }

    @Test
    fun `PaintProjection source has no banned operators`() {
        val source = readSourceFile(relativePath = PAINT_PROJECTION_RELATIVE_PATH).let(block = ::assertNotNull)
        assertBannedOperatorsAbsent(source = source, fileName = "PaintProjection.kt")
    }
}

private const val GRADIENT_RESOLUTION_RELATIVE_PATH =
    "src/commonMain/kotlin/com/parsleyj/vektor/core/paint/internal/domain/GradientResolution.kt"

private const val PATTERN_RESOLUTION_RELATIVE_PATH =
    "src/commonMain/kotlin/com/parsleyj/vektor/core/paint/internal/domain/PatternResolution.kt"

private const val PAINT_PROJECTION_RELATIVE_PATH =
    "src/commonMain/kotlin/com/parsleyj/vektor/core/paint/internal/domain/PaintProjection.kt"

private fun assertBannedOperatorsAbsent(
    source: String,
    fileName: String,
) {
    assertFalse(actual = source.contains(other = "!!"), message = "$fileName must not use the !! operator")
    assertFalse(actual = source.contains(other = " as? "), message = "$fileName must not narrow with as?")
    assertFalse(
        actual = source.contains(other = "as GradientTemplate"),
        message = "$fileName must not cast to GradientTemplate",
    )
    assertFalse(
        actual = source.contains(other = "as Svg"),
        message = "$fileName must not cast to a sealed Svg node type",
    )
}

/**
 * Read the file at [relativePath] as text by walking up from the JVM test
 * working directory until the module-relative path resolves, returning null if
 * it is not found (so the test fails with an actionable assertion rather than
 * an opaque IO error). Walking up tolerates Gradle running tests from either
 * the module dir or the repo root.
 */
private fun readSourceFile(relativePath: String): String? {
    var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
    while (dir != null) {
        val candidate = File(dir, relativePath)
        if (candidate.isFile) {
            return candidate.readText()
        }
        val nested = File(dir, "vektor-core/$relativePath")
        if (nested.isFile) {
            return nested.readText()
        }
        dir = dir.parentFile
    }
    return null
}
