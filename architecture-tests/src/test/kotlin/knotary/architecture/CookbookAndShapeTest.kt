package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal object ShapeChecks {
    private const val MAX_SUBPACKAGE_DEPTH: Int = 2
    private val bannedPackageSegments =
        setOf("util", "utils", "helper", "helpers", "common", "misc", "base", "impl", "other")
    private val bannedFileNames =
        setOf("Utils", "Helpers", "Common", "Misc", "Extensions", "Models", "Types")

    public fun checkPackageFormulaAndDepth(files: List<KoFileDeclaration>): List<Offence> =
        files.flatMap { file ->
            val info = ScopeHelpers.classifyFile(file = file) ?: return@flatMap emptyList()
            if (info.tier == Tier.VERIFICATION || info.tier == Tier.UNKNOWN || info.tier == Tier.SAMPLE) {
                return@flatMap emptyList()
            }
            val rel = ScopeHelpers.relPath(file = file)
            val pkg = file.packagee?.name.orEmpty()
            val offences = mutableListOf<Offence>()
            if (pkg != info.canonicalPackage && !pkg.startsWith(prefix = "${info.canonicalPackage}.")) {
                offences +=
                    Offence(path = rel, what = "package '$pkg' does not match canonical '${info.canonicalPackage}'")
            } else if (pkg.startsWith(prefix = "${info.canonicalPackage}.")) {
                val remainder = pkg.removePrefix(prefix = "${info.canonicalPackage}.")
                val subSegments = remainder.split(".")
                if (subSegments.size > MAX_SUBPACKAGE_DEPTH) {
                    val msg =
                        "FP-02 subpackage depth > $MAX_SUBPACKAGE_DEPTH under " +
                            "'${info.canonicalPackage}': '$remainder'"
                    offences += Offence(path = rel, what = msg)
                }
                for (seg in subSegments) {
                    if (seg.lowercase() in bannedPackageSegments) {
                        offences += Offence(path = rel, what = "FP-02 banned junk package segment '$seg'")
                    }
                }
            }
            val expectedDirSuffix = pkg.replace(oldChar = '.', newChar = '/') + "/${file.nameWithExtension}"
            if (!file.path.endsWith(suffix = expectedDirSuffix)) {
                offences += Offence(path = rel, what = "FP-01 file path does not mirror package '$pkg'")
            }
            offences
        }

    /** FP-05: every suffix that it names ends in `Test`. Helpers and test data have no `@Test` and need none. */
    public fun checkTestFileNames(files: List<KoFileDeclaration>): List<Offence> =
        files
            .filterNot { it.name.endsWith(suffix = "Test") }
            .filter { file ->
                file.functions(includeNested = true).any { test -> test.annotations.any { it.name == "Test" } }
            }.map {
                Offence(
                    path = ScopeHelpers.relPath(file = it),
                    what = "test file '${it.nameWithExtension}' doesn't end in Test",
                )
            }

    public fun checkFileNames(files: List<KoFileDeclaration>): List<Offence> =
        files.mapNotNull { file ->
            if (file.name in bannedFileNames) {
                Offence(
                    path = ScopeHelpers.relPath(file = file),
                    what = "banned grab-bag filename '${file.nameWithExtension}'",
                )
            } else {
                null
            }
        }
}

class CookbookAndShapeTest {
    private val prodFiles: List<KoFileDeclaration> = ScopeHelpers.productionFiles()

    @Test
    fun `sample packages may have any shape`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "samples/demo",
            path = "Sample.kt",
            content = "package a.deep.sample.package.name\nclass Sample",
        )
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = ShapeChecks.checkPackageFormulaAndDepth(files = files))
    }

    @Test
    fun `FP-01 and FP-02 packages match Gradle path, directory path, and bounded depth`() {
        assertNone(
            rule = "FP-01: Packages must match canonical formula, mirror directory path, and keep depth <= 2",
            offences = ShapeChecks.checkPackageFormulaAndDepth(files = prodFiles),
            where = ".claude/rules/05-file-package-shapes.md",
        )
    }

    @Test
    fun `FP-03 no grab-bag filenames`() {
        assertNone(
            rule = "FP-03: Grab-bag filenames (Utils, Helpers, Models, Types, etc.) are banned",
            offences = ShapeChecks.checkFileNames(files = prodFiles),
            where = ".claude/rules/05-file-package-shapes.md",
        )
    }

    @Test
    fun `FP-05 test files use canonical suffixes`() {
        assertTrue(actual = ScopeHelpers.testFiles().isNotEmpty(), message = "FV-04: Expected non-empty test scope")
        assertNone(
            rule = "FP-05: Test files must use canonical suffixes (*Test, *PropertyTest, *ContractTest, etc.)",
            offences = ShapeChecks.checkTestFileNames(files = ScopeHelpers.testFiles()),
            where = ".claude/rules/05-file-package-shapes.md",
        )
    }

    @Test
    fun `TS-03 FP-05 catches a test without its suffix and leaves helpers alone`(
        @TempDir dir: File,
    ) {
        val test =
            """
            package notes

            class %s {
                @Test
                fun works() = Unit
            }
            """.trimIndent()
        val helper =
            """
            package notes

            /** For every @Test. */
            internal val samples = listOf("@Test")
            """.trimIndent()
        writeFixture(root = dir, module = "core-notes", path = "Checks.kt", content = test.format("Checks"))
        writeFixture(root = dir, module = "core-notes", path = "NotesTest.kt", content = test.format("NotesTest"))
        writeFixture(root = dir, module = "core-notes", path = "Samples.kt", content = helper)

        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files

        assertEquals(
            expected = listOf(element = "test file 'Checks.kt' doesn't end in Test"),
            actual = ShapeChecks.checkTestFileNames(files = files).map { it.what },
        )
    }

    @Test
    fun `FP-01 the clock helpers keep their package in a project with its own root`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "test-clock",
            path = "knotary/testclock/TestClock.kt",
            content = "package knotary.testclock",
        )
        val declarations = dir.resolve(relative = ModuleDeclarations.PATH)
        val offences =
            listOf("", " package=knotary.testclock").map { line ->
                declarations.writeText(text = ": package=org.acme\n:test-clock tier=testing$line")
                val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
                ShapeChecks.checkPackageFormulaAndDepth(files = files).map { it.what }
            }

        assertEquals(
            expected =
                listOf(
                    listOf(element = "package 'knotary.testclock' does not match canonical 'org.acme'"),
                    emptyList(),
                ),
            actual = offences,
        )
    }

    @Test
    fun `FP-01 the cookbook samples keep their package in a project with its own root`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "cookbook/out-events",
            path = "knotary/app/TrackingPorts.kt",
            content = "package knotary.app",
        )
        val declarations = dir.resolve(relative = ModuleDeclarations.PATH)
        val offences =
            listOf("", " package=knotary.app").map { line ->
                declarations.writeText(text = ": package=org.acme\n:cookbook tier=app sample$line")
                val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
                ShapeChecks.checkPackageFormulaAndDepth(files = files).map { it.what }
            }

        assertEquals(
            expected =
                listOf(
                    listOf(element = "package 'knotary.app' does not match canonical 'org.acme.app'"),
                    emptyList(),
                ),
            actual = offences,
        )
    }
}
