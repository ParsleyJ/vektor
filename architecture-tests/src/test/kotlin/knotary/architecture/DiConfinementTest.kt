package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals

/** Planted holes of LP-06: DI outside the assembly, an adapter's `di` package and a feature's Destinations. */
class DiConfinementTest {
    @Test
    fun `sample internals may assemble freely`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "samples/demo/domain",
            path = "Sample.kt",
            content = "package demo\nimport org.koin.core.Koin\nclass Sample",
        )
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        assertEquals(expected = emptyList(), actual = found(dir = dir))
    }

    @Test
    fun `TS-03 LP-06 a screen nested in a Destination cannot inject its ViewModel`(
        @TempDir dir: File,
    ) {
        presentation(
            dir = dir,
            body =
                """
                import androidx.compose.runtime.Composable
                import org.koin.compose.viewmodel.koinViewModel

                @Composable
                fun NotesDestination() {
                    @Composable
                    fun NotesScreen() {
                        val notes = koinViewModel<NotesViewModel>()
                    }
                    NotesScreen()
                }
                """,
        )
        assertEquals(expected = listOf(element = "koinViewModel outside a Destination"), actual = found(dir = dir))
    }

    @Test
    fun `TS-03 LP-06 permits Destination body injection but rejects parameter default injection`(
        @TempDir dir: File,
    ) {
        presentation(
            dir = dir,
            body =
                """
                import androidx.compose.runtime.Composable
                import org.koin.compose.viewmodel.koinViewModel

                @Composable
                fun GoodDestination() {
                    val notes = koinViewModel<NotesViewModel>()
                }

                @Composable
                fun BadDestination(notes: NotesViewModel = koinViewModel()) {
                    NotesScreen(notes)
                }
                """,
        )
        assertEquals(expected = listOf(element = "koinViewModel outside a Destination"), actual = found(dir = dir))
    }

    @Test
    fun `LP-06 refuses koinViewModel under another name`(
        @TempDir dir: File,
    ) {
        presentation(
            dir = dir,
            body =
                """
                import org.koin.compose.viewmodel.koinViewModel as viewModel

                @Composable
                fun NotesDestination() {
                    val notes = viewModel<NotesViewModel>()
                }
                """,
        )
        assertEquals(
            expected =
                listOf(element = "DI import 'org.koin.compose.viewmodel.koinViewModel as viewModel' outside assembly"),
            actual = found(dir = dir),
        )
    }

    @Test
    fun `LP-06 reads DI names written in full as it reads imports`(
        @TempDir dir: File,
    ) {
        presentation(
            dir = dir,
            body =
                """
                @Composable
                fun NotesDestination() {
                    val notes = org.koin.compose.viewmodel.koinViewModel<NotesViewModel>()
                }

                @Composable
                fun NotesScreen() {
                    val notes = org.koin.compose.viewmodel.koinViewModel<NotesViewModel>()
                    val other = org.koin.compose.koinInject<Other>()
                }
                """,
        )
        writeFixture(
            root = dir,
            module = "feature-notes/out-storage",
            path = "$STORAGE/SqlNotes.kt",
            content =
                """
                package knotary.feature.notes.outbound.storage

                class SqlNotes {
                    val koin = org.koin.core.context.GlobalContext.get()
                }
                """.trimIndent(),
        )
        assertEquals(
            expected =
                listOf(
                    "DI name 'org.koin.compose.koinInject' outside assembly",
                    "DI name 'org.koin.core.context.GlobalContext.get' outside assembly",
                    "koinViewModel outside a Destination",
                ),
            actual = found(dir = dir).sorted(),
        )
    }

    @Test
    fun `LP-06 a Destination is a composable`(
        @TempDir dir: File,
    ) {
        presentation(
            dir = dir,
            body =
                """
                import org.koin.compose.viewmodel.koinViewModel

                fun NotesDestination() {
                    val notes = koinViewModel<NotesViewModel>()
                }
                """,
        )
        assertEquals(expected = listOf(element = "koinViewModel outside a Destination"), actual = found(dir = dir))
    }

    @Test
    fun `LP-06 only a feature's presentation has Destinations`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "infra-login/in-presentation",
            path = "knotary/infra/login/inbound/presentation/LoginDestination.kt",
            content =
                """
                package knotary.infra.login.inbound.presentation

                import androidx.compose.runtime.Composable
                import org.koin.compose.viewmodel.koinViewModel

                @Composable
                fun LoginDestination() {
                    val login = koinViewModel<LoginViewModel>()
                }
                """.trimIndent(),
        )
        assertEquals(
            expected = listOf(element = "DI import 'org.koin.compose.viewmodel.koinViewModel' outside assembly"),
            actual = found(dir = dir),
        )
    }

    @Test
    fun `LP-06 refuses other DI frameworks in an adapter, its di package too`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-notes/out-storage",
            path = "$STORAGE/SqlNotes.kt",
            content =
                """
                package knotary.feature.notes.outbound.storage

                import javax.inject.Inject

                class SqlNotes @Inject constructor()
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-notes/out-storage",
            path = "$STORAGE/di/StorageModule.kt",
            content =
                """
                package knotary.feature.notes.outbound.storage.di

                import dagger.Module
                """.trimIndent(),
        )
        assertEquals(
            expected =
                listOf(
                    "DI import 'dagger.Module' outside assembly",
                    "DI import 'javax.inject.Inject' outside assembly",
                ),
            actual = found(dir = dir).sorted(),
        )
    }

    @Test
    fun `LP-06 takes a value named dagger for no framework, and a Dagger type written in full for one`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-notes/out-storage",
            path = "$STORAGE/Sword.kt",
            content =
                """
                package knotary.feature.notes.outbound.storage

                class Sword(val length: Int)

                fun reach(dagger: Sword): Int = dagger.length

                @dagger.Module
                class Wiring
                """.trimIndent(),
        )
        assertEquals(expected = listOf(element = "DI name 'dagger.Module' outside assembly"), actual = found(dir = dir))
    }

    @Test
    fun `LP-06 counts the old DI of a file in one ledger entry, imports and di shape alike`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-notes/out-storage",
            path = "$STORAGE/SqlNotes.kt",
            content =
                """
                package knotary.feature.notes.outbound.storage

                import org.koin.core.component.KoinComponent
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-notes/out-storage",
            path = "$STORAGE/di/glue/Glue.kt",
            content =
                """
                package knotary.feature.notes.outbound.storage.di.glue

                import org.koin.dsl.module
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val path = files.associate { it.name to ScopeHelpers.relPath(file = it) }
        val known =
            Known(
                entries =
                    mapOf(
                        path.getValue(key = "SqlNotes") to Known.Entry(count = 1, why = "old Koin import"),
                        path.getValue(key = "Glue") to Known.Entry(count = 2, why = "old Koin glue"),
                    ),
            )
        known.assertNone(rule = "LP-06: test", offences = LayerPlacementChecks.checkDi(files = files), where = "test")
    }

    /** Plants `NotesDestination.kt` in `feature-notes/in-presentation` with [body] after its package line. */
    @Test
    fun `LP-06 lets a Destination call koinViewModel and nothing else use Koin in a presentation module`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-notes/in-presentation",
            path = "knotary/feature/notes/inbound/presentation/NotesDestination.kt",
            content =
                """
                package knotary.feature.notes.inbound.presentation

                import androidx.compose.runtime.Composable
                import org.koin.compose.viewmodel.koinViewModel
                import org.koin.core.module.Module

                @Composable
                fun NotesDestination() {
                    // koinViewModel in a comment is no call
                    val notes = koinViewModel<NotesViewModel>()
                }

                fun NotesScreen() {
                    val notes = koinViewModel<NotesViewModel>()
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                listOf(
                    "DI import 'org.koin.core.module.Module' outside assembly",
                    "koinViewModel outside a Destination",
                ),
            actual = LayerPlacementChecks.checkDiConfinement(files = files).map { it.what },
        )
    }

    @Test
    fun `LP-06 lets an adapter's own di package use Koin, and only Koin`(
        @TempDir dir: File,
    ) {
        val storage = "knotary/feature/notes/outbound/storage"
        writeFixture(
            root = dir,
            module = "feature-notes/out-storage",
            path = "$storage/di/StorageModule.kt",
            content =
                """
                package knotary.feature.notes.outbound.storage.di

                import org.koin.core.qualifier.named
                import org.koin.dsl.module
                import me.tatarka.inject.annotations.Inject
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-notes/out-storage",
            path = "$storage/di/more/More.kt",
            content =
                """
                package knotary.feature.notes.outbound.storage.di.more

                import org.koin.dsl.module
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-notes/domain",
            path = "knotary/feature/notes/domain/di/DomainModule.kt",
            content =
                """
                package knotary.feature.notes.domain.di

                import org.koin.dsl.module
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                listOf(
                    "DI import 'me.tatarka.inject.annotations.Inject' outside assembly",
                    "DI import 'org.koin.dsl.module' outside assembly",
                    "DI import 'org.koin.dsl.module' outside assembly",
                ),
            actual = LayerPlacementChecks.checkDiConfinement(files = files).map { it.what }.sorted(),
        )
    }

    @Test
    fun `TS-03 LP-06 passes a Destination with an expression body`(
        @TempDir dir: File,
    ) {
        presentation(
            dir = dir,
            body =
                """
                import androidx.compose.runtime.Composable
                import org.koin.compose.viewmodel.koinViewModel

                @Composable
                fun SettingsDestination() = SettingsScreen(viewModel = koinViewModel<SettingsViewModel>())
                """,
        )

        assertEquals(expected = emptyList(), actual = found(dir = dir))
    }

    @Test
    fun `TS-03 LP-06 passes a Destination with koinViewModel and a trailing lambda`(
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
                    val viewModel = koinViewModel<DetailViewModel> { parametersOf(id) }
                    DetailScreen(viewModel = viewModel)
                }
                """,
        )

        assertEquals(expected = emptyList(), actual = found(dir = dir))
    }

    @Test
    fun `TS-03 LP-06 catches koinViewModel with a trailing lambda in a screen`(
        @TempDir dir: File,
    ) {
        presentation(
            dir = dir,
            body =
                """
                import androidx.compose.runtime.Composable
                import org.koin.compose.viewmodel.koinViewModel

                @Composable
                fun DetailScreen(id: String) {
                    val viewModel = koinViewModel<DetailViewModel> { }
                    DetailContent(viewModel = viewModel, id = id)
                }
                """,
        )

        assertEquals(
            expected = listOf(element = "koinViewModel outside a Destination"),
            actual = found(dir = dir),
        )
    }

    @Test
    fun `TS-03 LP-06 catches koinViewModel in a screen of a feature's root module`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-notes",
            path = "knotary/feature/notes/NoteListScreen.kt",
            content =
                """
                package knotary.feature.notes

                import androidx.compose.runtime.Composable
                import org.koin.compose.viewmodel.koinViewModel

                @Composable
                fun NoteListScreen() {
                    val viewModel = koinViewModel<NoteListViewModel>()
                    NoteListContent(viewModel = viewModel)
                }
                """.trimIndent(),
        )

        assertEquals(
            expected = listOf(element = "koinViewModel outside a Destination"),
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

    private companion object {
        const val STORAGE = "knotary/feature/notes/outbound/storage"
    }
}
