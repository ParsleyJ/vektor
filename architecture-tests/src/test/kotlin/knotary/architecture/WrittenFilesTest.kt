package knotary.architecture

import knotary.buildlogic.rules.WrittenFile
import knotary.buildlogic.rules.staleWrittenFiles
import knotary.buildlogic.rules.writtenFiles
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `GV-03`: one list of every committed generated file, and one test that compares each with what its writer renders.
 */
class WrittenFilesTest {
    private val root: File = locateRepoRoot()

    @Test
    fun `GV-03 every committed generated file is what its writer renders now`() {
        val written = writtenFiles(root = root, loader = loader)
        val stale = staleWrittenFiles(root = root, written = written)
        assertEquals(
            expected = emptyList(),
            actual = stale.map { entry -> "${entry.path} (run ${entry.rerun})" },
            message = "GV-03: these committed generated files differ from what their writers render now",
        )
    }

    @Test
    fun `TS-03 GV-03 a listed file edited by hand or left missing fails the staleness test`(
        @TempDir dir: File,
    ) {
        val listed = WrittenFile(path = "docs/list.md", text = "generated\n", rerun = "./gradlew writeRules")
        val file = File(dir, listed.path).apply { parentFile.mkdirs() }
        file.writeText(text = listed.text)
        assertEquals(
            expected = emptyList(),
            actual = staleWrittenFiles(root = dir, written = listOf(element = listed)),
        )

        file.appendText(text = "edited by hand\n")
        assertEquals(
            expected = listOf(element = listed.path),
            actual = staleWrittenFiles(root = dir, written = listOf(element = listed)).map { it.path },
        )

        file.delete()
        assertEquals(
            expected = listOf(element = listed.path),
            actual = staleWrittenFiles(root = dir, written = listOf(element = listed)).map { it.path },
        )
    }
}

private val loader: ClassLoader = WrittenFilesTest::class.java.classLoader
