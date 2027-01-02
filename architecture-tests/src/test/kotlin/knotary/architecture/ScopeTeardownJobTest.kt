package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class ScopeTeardownJobTest {
    @Test
    fun `CT-09 rejects cancelling an unrelated job`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Owner.kt",
            content =
                """
                package planted
                class Leaky {
                    private val scope = CoroutineScope(io)
                    private val job = SupervisorJob()
                    fun close() { job.cancel() }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = ScopeTeardownChecks.check(files = files).size)
    }
}
