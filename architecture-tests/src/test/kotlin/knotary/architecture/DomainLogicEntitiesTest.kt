package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Core (LP-08): an inbound adapter never constructs a domain entity itself. */
class DomainLogicEntitiesTest {
    @Test
    fun `LP-08 distinguishes an applicable function from an incompatible constructor`(
        @TempDir dir: File,
    ) {
        plantEntityFixtures(dir = dir)
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/Overload.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Note
                fun Note(id: Int) = id
                fun display() = Note(id = 1)
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkEntities(files = files)
        assertEquals(expected = 0, actual = found.count { it.path.endsWith(suffix = "Overload.kt") })
    }

    @Test
    fun `LP-08 flags a constructor despite an unrelated class member of the same name`(
        @TempDir dir: File,
    ) {
        plantEntityFixtures(dir = dir)
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/MemberCollision.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Note
                class Display { fun Note(id: Int) {} }
                fun build() = Note(id = "text")
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkEntities(files = files)
        assertEquals(expected = 1, actual = found.count { it.path.endsWith(suffix = "MemberCollision.kt") })
    }

    @Test
    fun `LP-08 sees entities constructed in string templates`(
        @TempDir dir: File,
    ) {
        plantEntityFixtures(dir = dir)
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/Template.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Note
                fun display() = "${'$'}{Note(id = "a")}"
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkEntities(files = files)
        assertEquals(expected = 1, actual = found.count { it.path.endsWith(suffix = "Template.kt") })
    }

    @Test
    fun `LP-08 sees entities in androidMain`(
        @TempDir dir: File,
    ) {
        plantEntityFixtures(dir = dir)
        val source =
            File(
                dir,
                "feature-list/in-presentation/src/androidMain/kotlin/knotary/feature/list/inbound/presentation/Android.kt",
            )
        source.parentFile.mkdirs()
        source.writeText(
            text =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Note
                fun build() = Note(id = "android")
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkEntities(files = files)
        assertEquals(expected = 1, actual = found.count { it.path.endsWith(suffix = "Android.kt") })
    }

    @Test
    fun `LP-08 ignores matching functions declared in another file of the same package`(
        @TempDir dir: File,
    ) {
        plantEntityFixtures(dir = dir)
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/DisplayFunction.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                fun Note(note: String, big: Boolean) {}
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/DisplayCall.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Note
                fun display() { Note(note = "a", big = true) }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkEntities(files = files)
        assertEquals(expected = 0, actual = found.count { it.path.endsWith(suffix = "DisplayCall.kt") })
    }

    @Test
    fun `LP-08 ignores named functions and members that are not constructors`(
        @TempDir dir: File,
    ) {
        plantEntityFixtures(dir = dir)
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/Display.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Note
                fun <T> Note(note: T, big: Boolean) {}
                fun display(note: Note) {
                    Note(note = note, big = true)
                    scope().Note(note = note, big = true)
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkEntities(files = files)
        assertEquals(expected = 0, actual = found.count { it.path.endsWith(suffix = "Display.kt") })
    }

    @Test
    fun `LP-08 sees a domain entity through an adapter type alias`(
        @TempDir dir: File,
    ) {
        plantEntityFixtures(dir = dir)
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "knotary/feature/list/inbound/presentation/Aliased.kt",
            content =
                """
                package knotary.feature.list.inbound.presentation
                import knotary.shared.notes.domain.Note
                private typealias N = Note
                fun build() = N(id = "a")
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkEntities(files = files)
        assertEquals(expected = 1, actual = found.count { it.path.endsWith(suffix = "Aliased.kt") })
    }

    @Test
    fun `LP-08 entities flags val id built in an inbound adapter and skips the rest`(
        @TempDir dir: File,
    ) {
        plantEntityFixtures(dir = dir)
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkEntities(files = files)

        assertEquals(
            expected =
                listOf(
                    entityOffence(
                        file = ENTITIES_NOTE,
                        entity = "knotary.shared.notes.domain.Note",
                        line = 14,
                    ),
                    entityOffence(
                        file = ENTITIES_NOTE,
                        entity = "knotary.shared.notes.domain.Draft",
                        line = 15,
                    ),
                    entityOffence(
                        file = ENTITIES_NOTE,
                        entity = "knotary.shared.notes.domain.Entry",
                        line = 16,
                    ),
                    entityOffence(
                        file = ENTITIES_NOTE,
                        entity = "knotary.core.id.Box",
                        line = 19,
                    ),
                    entityOffence(
                        file = ENTITIES_NOTE,
                        entity = "knotary.shared.notes.domain.Outer.Inner",
                        line = 20,
                    ),
                    entityOffence(
                        file = ENTITIES_NOTE,
                        entity = "knotary.shared.notes.domain.Note",
                        line = 21,
                    ),
                    entityOffence(
                        file = ENTITIES_NOTE,
                        entity = "knotary.shared.notes.domain.Note",
                        line = 24,
                    ),
                    entityOffence(
                        file = ENTITIES_NOTE,
                        entity = "knotary.shared.notes.domain.Outer.Inner",
                        line = 25,
                    ),
                ),
            actual =
                found.map { offence ->
                    "${offence.path.substringAfter(delimiter = "${dir.name}/")}: ${offence.what}"
                },
        )
    }
}

private const val ENTITIES_NOTE =
    "feature-list/in-presentation/src/commonMain/kotlin/knotary/feature/list/inbound/presentation/InEntities.kt"

private val ENTITIES_DOMAIN =
    """
    package knotary.shared.notes.domain

    public class Note(public val id: String)

    public class Draft(public val title: String) {
        public val id: String = title
    }

    public data class Entry(public val id: String)

    public data class Plain(public val title: String)

    @JvmInline
    public value class NoteRef(public val id: String)

    public class ParameterOnly(id: String)

    public class MutableId(public var id: String)

    public class Outer {
        public class Inner(public val id: Int)
    }
    """.trimIndent()

private val DOMAIN_ONLY =
    """
    package knotary.shared.notes.domain

    public fun domainNote(): Note = Note(id = "from-domain")
    """.trimIndent()

private val CORE_BOX =
    """
    package knotary.core.id

    public class Box(public val id: Int)
    """.trimIndent()

private val OUT_ONLY =
    """
    package knotary.shared.notes.outbound.data

    import knotary.shared.notes.domain.Note

    public fun outNote(): Note = Note(id = "from-out")
    """.trimIndent()

private val IN_ENTITIES =
    """
    package knotary.feature.list.inbound.presentation

    import knotary.core.id.Box as CoreBox
    import knotary.shared.notes.domain.Draft
    import knotary.shared.notes.domain.Entry
    import knotary.shared.notes.domain.MutableId
    import knotary.shared.notes.domain.Note
    import knotary.shared.notes.domain.NoteRef
    import knotary.shared.notes.domain.Outer
    import knotary.shared.notes.domain.ParameterOnly
    import knotary.shared.notes.domain.Plain

    public fun build(): List<Any> {
        val note = Note(id = "a")
        val draft = Draft(title = "b")
        val entry = Entry(id = "c")
        val plain = Plain(title = "d")
        val ref = NoteRef(id = "e")
        val box = CoreBox(id = 1)
        val inner = Outer.Inner(id = 2)
        val direct = knotary.shared.notes.domain.Note(id = "f")
        val parameter = ParameterOnly(id = "g")
        val mutable = MutableId(id = "h")
        val noteFactory = ::Note
        val innerFactory = Outer::Inner
        return listOf(note, draft, entry, plain, ref, box, inner, direct, parameter, mutable)
    }
    """.trimIndent()

private fun entityOffence(
    file: String,
    entity: String,
    line: Int,
): String =
    "$file: LP-08 constructs domain entity '$entity' at line $line: " +
        "a use case creates the object with its defaults"

private fun plantEntityFixtures(dir: File) {
    writeFixture(
        root = dir,
        module = "shared-notes/domain",
        path = "knotary/shared/notes/domain/Entities.kt",
        content = ENTITIES_DOMAIN,
    )
    writeFixture(
        root = dir,
        module = "shared-notes/domain",
        path = "knotary/shared/notes/domain/DomainOnly.kt",
        content = DOMAIN_ONLY,
    )
    writeFixture(
        root = dir,
        module = "core-id",
        path = "knotary/core/id/Box.kt",
        content = CORE_BOX,
    )
    writeFixture(
        root = dir,
        module = "shared-notes/out-data",
        path = "knotary/shared/notes/outbound/data/OutOnly.kt",
        content = OUT_ONLY,
    )
    writeFixture(
        root = dir,
        module = "feature-list/in-presentation",
        path = "knotary/feature/list/inbound/presentation/InEntities.kt",
        content = IN_ENTITIES,
    )
}
