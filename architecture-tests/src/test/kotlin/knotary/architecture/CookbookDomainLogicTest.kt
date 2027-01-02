package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class CookbookDomainLogicTest {
    @Test
    fun `TS-03 LP-08 catches the planted cookbook ViewModel`(
        @TempDir dir: File,
    ) {
        val source =
            File(locateRepoRoot(), "architecture-tests/src/test/resources/planted/cookbook/CommandBuildingViewModel.kt")
                .readText()
        val declaration =
            source
                .substringAfter(delimiter = "public sealed interface CounterCommand")
                .substringBefore(delimiter = "\n\n/**")
        val domain = "public sealed interface CounterCommand$declaration"
        writeFixture(
            root = dir,
            module = "feature-cookbook/domain",
            path = "CounterCommand.kt",
            content =
                "package knotary.feature.cookbook.presentation.counter\n$domain\n" +
                    "class Apply { operator fun invoke(command: CounterCommand) {} }\n",
        )
        writeFixture(
            root = dir,
            module = "feature-cookbook/in-presentation",
            path = "CommandBuildingViewModel.kt",
            content = source.replace(oldValue = domain, newValue = ""),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val offences = DomainLogicChecks.check(files = files)
        assertTrue(
            actual = offences.any { it.path.endsWith(suffix = "CommandBuildingViewModel.kt") && "LP-08" in it.what },
            message = "LP-08: expected planted ViewModel to be flagged: $offences",
        )
    }
}
