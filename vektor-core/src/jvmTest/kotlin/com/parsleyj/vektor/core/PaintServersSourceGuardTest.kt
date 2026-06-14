package com.parsleyj.vektor.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/**
 * Structural guard for issue #24's decomposition of `resolvePaintServer`,
 * mirroring issue #23's source grep. Reads `PaintServers.kt` as text and
 * asserts the house rules hold at the seam the refactor touches: no unsafe
 * `!!`, no `as?` narrowing, and no `as` cast to the sealed gradient template
 * or `Svg` node types (the refactor must dispatch via exhaustive `when`, not
 * casts).
 *
 * Lives in `jvmTest` rather than `commonTest` because `commonTest` has no
 * portable file reader and the plan forbids adding a platform dependency
 * purely for this guard; `java.io.File` is JVM stdlib, no new dependency.
 */
class PaintServersSourceGuardTest {
    @Test
    fun `resolvePaintServer source has no banned operators`() {
        val source = readPaintServersSource().let(::assertNotNull)
        assertFalse(source.contains("!!"), "PaintServers.kt must not use the !! operator")
        assertFalse(source.contains(" as? "), "PaintServers.kt must not narrow with as?")
        assertFalse(source.contains("as GradientTemplate"), "PaintServers.kt must not cast to GradientTemplate")
        assertFalse(source.contains("as Svg"), "PaintServers.kt must not cast to a sealed Svg node type")
    }
}

/** Relative path to the production source under test, from the module root. */
private const val PAINT_SERVERS_RELATIVE_PATH =
    "src/commonMain/kotlin/com/parsleyj/vektor/core/PaintServers.kt"

/**
 * Read `PaintServers.kt` as text by walking up from the JVM test working
 * directory until the module-relative path resolves, returning null if it is
 * not found (so the test fails with an actionable assertion rather than an
 * opaque IO error). Walking up tolerates Gradle running tests from either the
 * module dir or the repo root.
 */
private fun readPaintServersSource(): String? {
    var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
    while (dir != null) {
        val candidate = File(dir, PAINT_SERVERS_RELATIVE_PATH)
        if (candidate.isFile) return candidate.readText()
        val nested = File(dir, "vektor-core/$PAINT_SERVERS_RELATIVE_PATH")
        if (nested.isFile) return nested.readText()
        dir = dir.parentFile
    }
    return null
}
