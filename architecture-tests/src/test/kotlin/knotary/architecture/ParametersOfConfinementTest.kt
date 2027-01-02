package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Planted holes of LP-06: `parametersOf` in a feature Destination and everywhere it is not allowed. */
class ParametersOfConfinementTest {
    @Test
    fun `TS-03 LP-06 lets a Destination call parametersOf inside the koinViewModel lambda`(
        @TempDir dir: File,
    ) {
        presentation(
            dir = dir,
            body =
                """
                import androidx.compose.runtime.Composable
                import org.koin.compose.viewmodel.koinViewModel
                import org.koin.core.parameter.parametersOf

                @Composable
                fun DetailDestination(id: String) {
                    val viewModel = koinViewModel<DetailViewModel> { parametersOf(id) }
                    DetailScreen(viewModel = viewModel)
                }
                """,
        )

        assertEquals(expected = emptyList(), actual = found(dir = dir))
    }

    @Test
    fun `TS-03 LP-06 lets a Destination pass parametersOf as a named lambda`(
        @TempDir dir: File,
    ) {
        presentation(
            dir = dir,
            body =
                """
                import androidx.compose.runtime.Composable
                import org.koin.compose.viewmodel.koinViewModel
                import org.koin.core.parameter.parametersOf

                @Composable
                fun DetailDestination(id: String) {
                    val viewModel = koinViewModel<DetailViewModel>(parameters = { parametersOf(id) })
                    DetailScreen(viewModel = viewModel)
                }
                """,
        )

        assertEquals(expected = emptyList(), actual = found(dir = dir))
    }

    @Test
    fun `TS-03 LP-06 lets a Destination call the full name of parametersOf inside the lambda`(
        @TempDir dir: File,
    ) {
        presentation(
            dir = dir,
            body =
                """
                import androidx.compose.runtime.Composable
                import org.koin.compose.viewmodel.koinViewModel

                @Composable
                fun DetailDestination(id: String) {
                    val viewModel = koinViewModel<DetailViewModel> {
                        org.koin.core.parameter.parametersOf(id)
                    }
                    DetailScreen(viewModel = viewModel)
                }
                """,
        )

        assertEquals(expected = emptyList(), actual = found(dir = dir))
    }

    @Test
    fun `TS-03 LP-06 catches parametersOf outside the koinViewModel lambda`(
        @TempDir dir: File,
    ) {
        presentation(
            dir = dir,
            body =
                """
                import androidx.compose.runtime.Composable
                import org.koin.compose.viewmodel.koinViewModel
                import org.koin.core.parameter.parametersOf

                @Composable
                fun DetailDestination(id: String) {
                    val parameters = parametersOf(id)
                    val viewModel = koinViewModel<DetailViewModel>(parameters = { parameters })
                    DetailScreen(viewModel = viewModel)
                }
                """,
        )

        assertEquals(
            expected = listOf(element = "parametersOf outside a koinViewModel lambda"),
            actual = found(dir = dir),
        )
    }

    @Test
    fun `TS-03 LP-06 refuses parametersOf outside a Destination`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-notes/in-presentation",
            path = "knotary/feature/notes/inbound/presentation/NotesScreen.kt",
            content =
                """
                package knotary.feature.notes.inbound.presentation

                import androidx.compose.runtime.Composable
                import org.koin.core.parameter.parametersOf

                @Composable
                fun NotesScreen(id: String) {
                    val parameters = parametersOf(id)
                    NotesContent(parameters = parameters)
                }
                """.trimIndent(),
        )

        assertEquals(
            expected = listOf(element = "DI import 'org.koin.core.parameter.parametersOf' outside assembly"),
            actual = found(dir = dir),
        )
    }

    @Test
    fun `LP-06 refuses other Koin parameter APIs in a Destination`(
        @TempDir dir: File,
    ) {
        presentation(
            dir = dir,
            body =
                """
                import androidx.compose.runtime.Composable
                import org.koin.compose.viewmodel.koinViewModel
                import org.koin.core.parameter.ParametersHolder

                @Composable
                fun DetailDestination(id: String, parameters: ParametersHolder) {
                    val viewModel = koinViewModel<DetailViewModel> { parameters }
                    DetailScreen(viewModel = viewModel)
                }
                """,
        )

        assertEquals(
            expected = listOf(element = "DI import 'org.koin.core.parameter.ParametersHolder' outside assembly"),
            actual = found(dir = dir),
        )
    }

    private fun presentation(
        dir: File,
        body: String,
    ) {
        writeFixture(
            root = dir,
            module = "feature-notes/in-presentation",
            path = "knotary/feature/notes/inbound/presentation/NotesDestination.kt",
            content = "package knotary.feature.notes.inbound.presentation\n\n${body.trimIndent()}",
        )
    }

    private fun found(dir: File): List<String> =
        LayerPlacementChecks
            .checkDi(files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files)
            .map { it.what }
}
