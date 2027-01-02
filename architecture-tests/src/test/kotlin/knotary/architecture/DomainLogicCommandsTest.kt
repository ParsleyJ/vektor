package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Core (LP-08): inbound adapters call use cases instead of building domain commands. */
class DomainLogicCommandsTest {
    @Test
    fun `LP-08 sees commands constructed in string templates`(
        @TempDir dir: File,
    ) {
        plantCommandFixtures(dir = dir)
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/Template.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.AddNote
                fun display() = "${'$'}{AddNote(title = "a")}"
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainLogicChecks.checkCommands(files = files).size)
    }

    @Test
    fun `LP-08 follows domain and adapter type aliases for commands`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "knotary/shared/notes/domain/Alias.kt",
            content =
                """
                package knotary.shared.notes.domain
                sealed interface Command { class Add : Command }
                typealias Edit = Command
                class Apply { operator fun invoke(command: Edit) {} }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/AliasUi.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Command
                private typealias NewNote = Command.Add
                fun build() = NewNote()
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainLogicChecks.checkCommands(files = files).size)
    }

    @Test
    fun `LP-08 sees nested sealed subtypes and constructor references but not outbound calls`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "knotary/shared/notes/domain/NestedCommands.kt",
            content =
                """
                package knotary.shared.notes.domain
                sealed class Command(val label: String) {
                    sealed class Group(label: String) : Command(label) {
                        class Add : Group("x")
                    }
                    class Remove : Command("x")
                }
                class Apply { operator fun invoke(command: Command) {} }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/NestedCommandsUi.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Command
                fun build() {
                    Command.Group.Add()
                    val remove = Command::Remove
                }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-data",
            path = "knotary/shared/notes/outbound/data/NestedCommandsOut.kt",
            content =
                """
                package knotary.shared.notes.outbound.data
                import knotary.shared.notes.domain.Command
                fun build() = Command.Group.Add()
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkCommands(files = files)
        assertEquals(expected = 2, actual = found.size)
        assertEquals(expected = true, actual = found.all { it.path.endsWith(suffix = "NestedCommandsUi.kt") })
    }

    @Test
    fun `LP-08 sees a nested command across a line break`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "knotary/shared/notes/domain/Nested.kt",
            content =
                """
                package knotary.shared.notes.domain
                sealed interface Command { class Add : Command }
                class Apply { operator fun invoke(command: Command) {} }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/NestedUi.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Command
                fun build() = Command
                    .Add()
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainLogicChecks.checkCommands(files = files).size)
    }

    @Test
    fun `LP-08 combined scan rejects an empty inbound scope`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "knotary/shared/notes/domain/Domain.kt",
            content = "package knotary.shared.notes.domain\nclass Domain",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-data",
            path = "knotary/shared/notes/outbound/data/Storage.kt",
            content = "package knotary.shared.notes.outbound.data\nclass Storage",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertFailsWith<IllegalArgumentException> { DomainLogicChecks.check(files = files) }
    }

    @Test
    fun `LP-08 commands ignores private mapper in a facade file`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "knotary/shared/notes/domain/State.kt",
            content =
                """
                package knotary.shared.notes.domain
                sealed interface State
                class Running : State
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "shared-notes/in-facade",
            path = "knotary/shared/notes/inbound/facade/NotesFacade.kt",
            content =
                """
                package knotary.shared.notes.inbound.facade
                import knotary.shared.notes.domain.State
                interface NotesFacade { fun refresh() }
                class DefaultNotesFacade { private fun toDto(state: State) {} }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/StateUi.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Running
                fun build() = Running()
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = DomainLogicChecks.checkCommands(files = files))
    }

    @Test
    fun `LP-08 commands finds a sealed bound on a type parameter`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "knotary/shared/notes/domain/Bound.kt",
            content =
                """
                package knotary.shared.notes.domain
                sealed interface Command
                class Add : Command
                class Apply { operator fun <C : Command> invoke(command: C) {} }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/BoundUi.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Add
                fun build() = Add()
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainLogicChecks.checkCommands(files = files).size)
    }

    @Test
    fun `TS-03 LP-08 commands finds a sealed family taken in a list`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "knotary/shared/notes/domain/Batch.kt",
            content =
                """
                package knotary.shared.notes.domain
                sealed interface BatchCommand
                class Add : BatchCommand
                class Apply { operator fun invoke(edits: List<BatchCommand>) {} }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/BatchUi.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Add
                fun build() = Add()
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainLogicChecks.checkCommands(files = files).size)
    }

    @Test
    fun `LP-08 commands flags a subtype built or referenced and passes use cases and unrelated sealed types`(
        @TempDir dir: File,
    ) {
        plantCommandFixtures(dir = dir)
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/InCommands.kt",
            content = IN_COMMANDS,
        )
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "knotary/shared/notes/domain/DomainBuilds.kt",
            content = DOMAIN_BUILDS,
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkCommands(files = files)

        assertEquals(
            expected =
                listOf(
                    commandOffence(
                        file = COMMAND_FILE,
                        command = "knotary.shared.notes.domain.AddNote",
                        line = 13,
                    ),
                    commandOffence(
                        file = COMMAND_FILE,
                        command = "knotary.shared.notes.domain.DeleteNote",
                        line = 14,
                    ),
                    commandOffence(
                        file = COMMAND_FILE,
                        command = "knotary.shared.notes.domain.RenameNote",
                        line = 15,
                    ),
                    commandOffence(file = COMMAND_FILE, command = "knotary.core.id.SetRaw", line = 16),
                ),
            actual =
                found.map { offence ->
                    "${offence.path.substringAfter(delimiter = "${dir.name}/")}: ${offence.what}"
                },
        )
    }

    @Test
    fun `LP-08 commands scans every main source set`(
        @TempDir dir: File,
    ) {
        plantCommandFixtures(dir = dir)
        val file =
            File(
                dir,
                "feature-list/in-presentation/src/androidMain/kotlin/knotary/feature/list/inbound/" +
                    "presentation/AndroidCommands.kt",
            )
        file.parentFile.mkdirs()
        file.writeText(text = ANDROID_COMMANDS)
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkCommands(files = files)
        val path =
            "feature-list/in-presentation/src/androidMain/kotlin/knotary/feature/list/inbound/presentation/" +
                "AndroidCommands.kt"

        assertEquals(
            expected =
                listOf(
                    element =
                        commandOffence(
                            file = path,
                            command = "knotary.shared.notes.domain.AddNote",
                            line = 5,
                        ),
                ),
            actual =
                found.map { offence ->
                    "${offence.path.substringAfter(delimiter = "${dir.name}/")}: ${offence.what}"
                },
        )
    }
}

private const val COMMAND_FILE =
    "feature-list/in-presentation/src/commonMain/kotlin/knotary/feature/list/inbound/presentation/InCommands.kt"

private val COMMAND_DOMAIN =
    """
    package knotary.shared.notes.domain

    public sealed interface NoteCommand
    public data class AddNote(public val title: String) : NoteCommand
    public data class DeleteNote(public val id: String) : NoteCommand
    public data object ClearNotes : NoteCommand

    public sealed interface FacadeCommand
    public data class RenameNote(public val id: String) : FacadeCommand

    public sealed interface PreviewState
    public data class Loading(public val label: String) : PreviewState

    public class RunNoteCommand {
        public operator fun invoke(command: NoteCommand) {}
    }

    public class AddNoteByTitle {
        public operator fun invoke(title: String) {}
    }
    """.trimIndent()

private val COMMAND_CORE =
    """
    package knotary.core.id

    public sealed interface CoreCommand
    public data class SetRaw(public val raw: String) : CoreCommand
    """.trimIndent()

private val CORE_USE_CASE =
    """
    package knotary.shared.notes.domain

    import knotary.core.id.CoreCommand

    public class RunCoreCommand {
        public operator fun invoke(command: CoreCommand) {}
    }
    """.trimIndent()

private val NOTES_FACADE =
    """
    package knotary.shared.notes.inbound.facade

    import knotary.shared.notes.domain.FacadeCommand

    public interface NotesFacade {
        public fun submit(command: FacadeCommand)
    }
    """.trimIndent()

private val IN_COMMANDS =
    """
    package knotary.feature.list.inbound.presentation

    import knotary.core.id.SetRaw
    import knotary.shared.notes.domain.AddNote
    import knotary.shared.notes.domain.AddNoteByTitle
    import knotary.shared.notes.domain.ClearNotes
    import knotary.shared.notes.domain.DeleteNote
    import knotary.shared.notes.domain.Loading
    import knotary.shared.notes.domain.NoteCommand
    import knotary.shared.notes.domain.RenameNote

    public fun build(useCase: AddNoteByTitle): List<Any> {
        val built = AddNote(title = "a")
        val ref: () -> NoteCommand = ::DeleteNote
        val facade = RenameNote(id = "b")
        val core = SetRaw(raw = "c")
        val clear: NoteCommand = ClearNotes
        val clean = useCase(title = "clean")
        val preview = Loading(label = "preview")
        val unrelated = ::Loading
        return listOf(built, ref, facade, core, clear, clean, preview, unrelated)
    }
    """.trimIndent()

private val DOMAIN_BUILDS =
    """
    package knotary.shared.notes.domain

    public fun buildCommand(): NoteCommand = AddNote(title = "domain")
    """.trimIndent()

private val ANDROID_COMMANDS =
    """
    package knotary.feature.list.inbound.presentation

    import knotary.shared.notes.domain.AddNote

    public fun android(): Any = AddNote(title = "android")
    """.trimIndent()

private fun commandOffence(
    file: String,
    command: String,
    line: Int,
): String =
    "$file: LP-08 builds domain command '$command' at line $line: " +
        "inbound adapters never build a domain command; each action calls its own use case"

private fun plantCommandFixtures(dir: File) {
    writeFixture(
        root = dir,
        module = "shared-notes/domain",
        path = "knotary/shared/notes/domain/Commands.kt",
        content = COMMAND_DOMAIN,
    )
    writeFixture(
        root = dir,
        module = "core-id",
        path = "knotary/core/id/Commands.kt",
        content = COMMAND_CORE,
    )
    writeFixture(
        root = dir,
        module = "shared-notes/domain",
        path = "knotary/shared/notes/domain/CoreUseCase.kt",
        content = CORE_USE_CASE,
    )
    writeFixture(
        root = dir,
        module = "shared-notes/in-facade",
        path = "knotary/shared/notes/inbound/facade/NotesFacade.kt",
        content = NOTES_FACADE,
    )
}
