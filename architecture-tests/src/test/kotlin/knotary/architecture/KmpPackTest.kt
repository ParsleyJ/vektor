package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import knotary.buildlogic.DEVICE_TEST_FOLDER
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Pack: kmp (KM-05). A project without that pack leaves out this file. */
internal object KmpPackChecks {
    private val TEST_ANNOTATIONS: List<String> = listOf("Test", "org.junit.Test", "kotlin.test.Test")

    /** `supermoduleGraphReport` lists these folders, because only Gradle knows what a device test compiles. */
    public fun deviceTestFoldersIn(report: String): List<String> =
        report
            .lines()
            .filter { it.startsWith(prefix = DEVICE_TEST_FOLDER) }
            .map { it.removePrefix(prefix = DEVICE_TEST_FOLDER) }

    /** A `@Test` in one of [folders], named with more than letters, digits and spaces. */
    public fun deviceTestNames(
        files: List<KoFileDeclaration>,
        folders: List<String>,
    ): List<Offence> =
        files
            .filter { file -> folders.any { ScopeHelpers.pathInRoot(file = file).startsWith(prefix = "$it/") } }
            .flatMap { file ->
                file
                    .functions(includeNested = true, includeLocal = false)
                    .filter { function -> function.hasAnnotationWithName(names = TEST_ANNOTATIONS) }
                    .map { function -> function.name.removeSurrounding(delimiter = "`") }
                    .filterNot { name -> name.all { char -> char.isLetterOrDigit() || char == ' ' } }
                    .map { name -> Offence(path = ScopeHelpers.pathInRoot(file = file), what = "KM-05 '$name'") }
            }
}

class KmpPackTest {
    @Test
    fun `KM-05 tests that run on Android are named with letters, digits and spaces`() {
        val report = locateRepoRoot().resolve(relative = "build/reports/knotary/supermodule-graph.txt").readText()
        assertNone(
            rule = "KM-05: Names of tests that can run on Android use only letters, digits and spaces",
            offences =
                KmpPackChecks.deviceTestNames(
                    files = ScopeHelpers.allProjectFiles(),
                    folders = KmpPackChecks.deviceTestFoldersIn(report = report),
                ),
            where = ".claude/rules/pack-kmp.md",
        )
    }

    /** Edgepxl adds `src/gpuTest/kotlin` to `androidDeviceTest`: a folder of any name can go to a device. */
    @Test
    fun `TS-03 KM-05 catches a device test name with other characters`(
        @TempDir dir: File,
    ) {
        val test =
            """
            package planted

            import kotlin.test.Test

            class NotesTest {
                @Test
                fun `saves a note with 2 tags`() = Unit

                @Test
                fun `loads (and caches) a note`() = Unit

                @Test
                fun `keeps note-ids`() = Unit

                fun `helper, not a test`() = Unit
            }
            """.trimIndent()
        dir.resolve(relative = ModuleDeclarations.PATH).apply { parentFile.mkdirs() }.appendText(text = "")
        listOf("gpuTest", "androidDeviceTest", "commonTest").forEach { folder ->
            dir
                .resolve(relative = "infra-graphics/src/$folder/kotlin/planted/NotesTest.kt")
                .apply { parentFile.mkdirs() }
                .writeText(text = test)
        }
        val report =
            """
            # Knotary Supermodule Graph Report
            ${DEVICE_TEST_FOLDER}infra-graphics/src/androidDeviceTest/kotlin
            ${DEVICE_TEST_FOLDER}infra-graphics/src/gpuTest/kotlin
            STATUS: OK
            """.trimIndent()

        val found =
            KmpPackChecks.deviceTestNames(
                files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files,
                folders = KmpPackChecks.deviceTestFoldersIn(report = report),
            )

        val expected =
            listOf("androidDeviceTest", "gpuTest").flatMap { folder ->
                listOf("keeps note-ids", "loads (and caches) a note").map { name ->
                    "infra-graphics/src/$folder/kotlin/planted/NotesTest.kt: KM-05 '$name'"
                }
            }
        assertEquals(expected = expected, actual = found.map { "${it.path}: ${it.what}" }.sorted())
    }
}
