package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import knotary.buildlogic.DEVICE_TEST_FOLDER
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

internal object HostTestPlatformChecks {
    private const val JUNIT4_TEST: String = "org.junit.Test"
    private const val JUNIT4_RUNNER: String = "org.junit.runner"

    /** FV-05: JUnit 4 is EPL-1.0, and host tests run on the JUnit Platform; device tests may still use it. */
    public fun deviceTestFoldersIn(report: String): List<String> =
        report
            .lines()
            .filter { it.startsWith(prefix = DEVICE_TEST_FOLDER) }
            .map { it.removePrefix(prefix = DEVICE_TEST_FOLDER) }

    public fun checkNoJUnit4(
        files: List<KoFileDeclaration>,
        deviceTestFolders: List<String>,
    ): List<Offence> =
        files
            .filterNot { file ->
                val path = ScopeHelpers.pathInRoot(file = file)
                deviceTestFolders.any { folder -> path.startsWith(prefix = "$folder/") }
            }.flatMap { file ->
                file.imports
                    .filter { imported ->
                        imported.name == JUNIT4_TEST ||
                            imported.name == JUNIT4_RUNNER ||
                            imported.name.startsWith(prefix = "$JUNIT4_RUNNER.")
                    }.map { imported ->
                        Offence(
                            path = ScopeHelpers.pathInRoot(file = file),
                            what = "JUnit 4 import '${imported.name}'; host tests run on the JUnit Platform",
                        )
                    }
            }
}

class HostTestPlatformTest {
    @Test
    fun `FV-05 host tests use the JUnit Platform, not JUnit 4`() {
        val report = locateRepoRoot().resolve(relative = "build/reports/knotary/supermodule-graph.txt").readText()
        assertNone(
            rule = "FV-05: JUnit 4 (org.junit.Test, org.junit.runner) is refused outside device tests",
            offences =
                HostTestPlatformChecks.checkNoJUnit4(
                    files = ScopeHelpers.allProjectFiles() + ScopeHelpers.buildLogicFiles(),
                    deviceTestFolders = HostTestPlatformChecks.deviceTestFoldersIn(report = report),
                ),
            where = ".claude/rules/04-verification.md",
        )
    }

    @Test
    fun `TS-03 FV-05 flags JUnit 4 in a host test and allows it in a device test`(
        @TempDir dir: File,
    ) {
        dir.resolve(relative = ModuleDeclarations.PATH).apply { parentFile.mkdirs() }.appendText(text = "")
        val host = "core-a/src/commonTest/kotlin/planted/HostTest.kt"
        val device = "infra-graphics/src/androidDeviceTest/kotlin/planted/DeviceTest.kt"
        write(root = dir, path = host, text = "import org.junit.Test\n\nclass HostTest\n")
        write(
            root = dir,
            path = device,
            text = "import org.junit.Test\nimport org.junit.runner.RunWith\n\nclass DeviceTest\n",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files

        val found =
            HostTestPlatformChecks.checkNoJUnit4(
                files = files,
                deviceTestFolders = listOf(element = "infra-graphics/src/androidDeviceTest/kotlin"),
            )

        assertEquals(
            expected =
                listOf(
                    element =
                        "$host: JUnit 4 import 'org.junit.Test'; " +
                            "host tests run on the JUnit Platform",
                ),
            actual = found.map { "${it.path}: ${it.what}" },
        )
    }

    private fun write(
        root: File,
        path: String,
        text: String,
    ) {
        root.resolve(relative = path).apply { parentFile.mkdirs() }.writeText(text = text)
    }
}
