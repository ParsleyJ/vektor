package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlantedOffenceNegativeTest {
    @Test
    fun `TS-03 LP-03 GL-02 planted domain offences fail layer and guardrail checks`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "knotary/shared/notes/domain/a/BadDomain.kt",
            content =
                """
                package knotary.shared.notes.domain.a

                import androidx.compose.runtime.Composable
                import org.koin.core.module.Module
                import knotary.shared.notes.domain.b.SiblingThing

                class BadDomain {
                    var leakedState: Int = 0
                    fun badPair(): Pair<Int, Int> {
                        fun illegalLocal(): Int = 1
                        return Pair(illegalLocal(), leakedState)
                    }
                }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "knotary/shared/notes/domain/b/SiblingThing.kt",
            content =
                """
                package knotary.shared.notes.domain.b

                class SiblingThing
                """.trimIndent(),
        )

        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertCaught(rule = "LP-03", offences = LayerPlacementChecks.checkDomainAndCorePurity(files = files))
        assertCaught(rule = "ST-01", offences = MutableStateChecks.check(files = files))
        assertCaught(rule = "LP-06", offences = LayerPlacementChecks.checkDiConfinement(files = files))
        assertCaught(rule = "FP-04", offences = PackageGraphChecks.check(files = files))
        assertCaught(rule = "GL-02", offences = GuardrailChecks.checkNoLocalFunctions(files = files))
        assertCaught(rule = "K-05", offences = PairChecks.check(files = files))
    }

    @Test
    fun `TS-03 BP-02 BP-04 FP-03 planted adapter and facade offences fail boundary and shape checks`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes",
            path = "knotary/shared/notes/assembly/DefaultNotesFacade.kt",
            content =
                """
                package knotary.shared.notes.assembly

                public class DefaultNotesFacade
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "shared-notes/in-facade",
            path = "knotary/shared/notes/inbound/facade/LeakyFacade.kt",
            content =
                """
                package knotary.shared.notes.inbound.facade

                public interface LeakyFacade {
                    public fun readRaw(input: ByteArray): IntArray
                }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-data",
            path = "knotary/shared/notes/outbound/data/Utils.kt",
            content =
                """
                package knotary.shared.notes.outbound.data

                class BadOutUseCase {
                    operator fun invoke() {}
                }
                """.trimIndent(),
        )

        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val boundaryOffences = LayerPlacementChecks.checkFacadeBoundaries(files = files)
        assertTrue(actual = boundaryOffences.any { "BP-04" in it.what }, message = "Expected BP-04 offence")
        assertTrue(
            actual = boundaryOffences.any { "BP-02" in it.what && "IntArray" in it.what },
            message = "Expected BP-02 return offence",
        )
        assertTrue(
            actual = boundaryOffences.any { "BP-02" in it.what && "ByteArray" in it.what },
            message = "Expected BP-02 param offence",
        )
        assertCaught(rule = "LP-02", offences = LayerPlacementChecks.checkUseCasePlacement(files = files))
        assertTrue(actual = ShapeChecks.checkFileNames(files = files).isNotEmpty(), message = "Expected FP-03 offence")
    }

    @Test
    fun `TS-03 LP-02 catches a use case that takes another one`(
        @TempDir dir: File,
    ) {
        val load =
            """
            package notes.load

            public fun interface Notes { public operator fun invoke(id: Int): String }
            public class LoadNote(private val notes: Notes) { public operator fun invoke(id: Int): String = notes(id) }
            public class LoadAll(private val one: LoadNote) { public operator fun invoke(): String = one(1) }
            public class Loaded(public val by: LoadNote)
            public object LoadNone { public operator fun invoke(): String = "" }
            public class LoadFirst(private val notes: Notes) : Notes { override fun invoke(id: Int): String = notes(1) }
            public class LoadBoth(private val none: LoadNone, private val first: LoadFirst) : Notes {
                override fun invoke(id: Int): String = none() + first(id)
            }
            """
        val save =
            """
            package notes.save

            import notes.load.LoadNote as Load
            import notes.load.Notes

            public class SaveNote(private val notes: Notes, private val load: Lazy<Load>) {
                public suspend operator fun invoke(id: Int) {}
            }
            public class LoadNote(public val id: Int)
            public class Rename(private val to: LoadNote) { public operator fun invoke() {} }
            """
        writeFixture(root = dir, module = "shared-notes/domain", path = "LoadNote.kt", content = load.trimIndent())
        writeFixture(root = dir, module = "shared-notes/domain", path = "SaveNote.kt", content = save.trimIndent())
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                listOf(
                    "use case 'LoadAll' takes 'one: LoadNote'",
                    "use case 'LoadBoth' takes 'first: LoadFirst'",
                    "use case 'LoadBoth' takes 'none: LoadNone'",
                    "use case 'SaveNote' takes 'load: Lazy<Load>'",
                ),
            actual = LayerPlacementChecks.checkUseCasePlacement(files = files).map { it.what }.sorted(),
        )
    }

    @Test
    fun `TS-03 LP-02 catches a use case outside domain, but not an adapter behind a port`(
        @TempDir dir: File,
    ) {
        val port = "package notes\n\npublic fun interface Notes { public operator fun invoke(id: Int): String }"
        val adapters =
            """
            import notes.Notes
            import ticks.Ticks

            internal class DiskNotes : Notes { override fun invoke(id: Int): String = "" }
            internal class EveryHour : Ticks { override fun invoke() = Unit }
            internal class FastNotes : Notes { override operator fun invoke(id: Int): String = "" }
            internal interface Sweeps { operator fun invoke() }
            internal class Sweep : Sweeps { override fun invoke() = Unit }
            internal object Clean { operator fun invoke() = Unit }
            internal class Slug(val text: String) { companion object { operator fun invoke(): Slug = Slug("") } }
            internal class Click : (Int) -> Unit { override fun invoke(at: Int) = Unit }
            """.trimIndent()
        val callback = "package ticks\n\npublic fun interface Ticks { public operator fun invoke() }"
        writeFixture(root = dir, module = "shared-notes/domain", path = "Notes.kt", content = port)
        writeFixture(root = dir, module = "infra-clock/in-facade", path = "Ticks.kt", content = callback)
        for (zone in listOf("out-data", "in-cli")) {
            writeFixture(root = dir, module = "shared-notes/$zone", path = "$zone.kt", content = adapters)
        }
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = LayerPlacementChecks.checkUseCasePlacement(files = files)
        val names = found.groupBy { it.path.substringAfterLast(delimiter = '/') }
        assertEquals(
            expected =
                mapOf(
                    "in-cli.kt" to listOf("Clean", "DiskNotes", "EveryHour", "FastNotes", "Sweep"),
                    "out-data.kt" to listOf("Clean", "Sweep"),
                ),
            actual =
                names.mapValues { (_, offences) ->
                    offences.map { it.what.substringAfter(delimiter = '\'').substringBefore(delimiter = '\'') }.sorted()
                },
        )
    }

    @Test
    fun `TS-03 FP-02 allows depth 2 and rejects depth 3 subpackages`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-data",
            path = "knotary/shared/notes/outbound/data/a/b/DepthTwoOk.kt",
            content =
                """
                package knotary.shared.notes.outbound.data.a.b

                internal class DepthTwoOk
                """.trimIndent(),
        )
        val okFiles = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(
            actual = ShapeChecks.checkPackageFormulaAndDepth(files = okFiles).isEmpty(),
            message = "Expected depth 2 to pass FP-02",
        )

        writeFixture(
            root = dir,
            module = "shared-notes/out-data",
            path = "knotary/shared/notes/outbound/data/a/b/c/DepthThreeBad.kt",
            content =
                """
                package knotary.shared.notes.outbound.data.a.b.c

                internal class DepthThreeBad
                """.trimIndent(),
        )
        val badFiles = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(
            actual = ShapeChecks.checkPackageFormulaAndDepth(files = badFiles).any { "FP-02" in it.what },
            message = "Expected depth 3 to fail FP-02",
        )
    }

    @Test
    fun `TS-03 LP-04 KM-01 BP-01 FP-01 planted core and facade offences fail the import and package checks`(
        @TempDir dir: File,
    ) {
        val core =
            """
            package knotary.core.other

            import kotlinx.coroutines.launch
            import org.koin.core.module.Module

            expect class Clock
            """
        val facade =
            """
            package knotary.shared.notes.inbound.facade

            import kotlinx.serialization.Serializable
            """
        writeFixture(root = dir, module = "core-id", path = "knotary/core/id/Id.kt", content = core.trimIndent())
        writeFixture(root = dir, module = "shared-notes/in-facade", path = "Notes.kt", content = facade.trimIndent())
        val facadeDi =
            """
            package knotary.shared.notes.inbound.facade.di

            import org.koin.core.module.Module
            import org.koin.dsl.module

            public val notesFacadeModule: Module = module { }
            """
        writeFixture(
            root = dir,
            module = "shared-notes/in-facade",
            path = "knotary/shared/notes/inbound/facade/di/NotesFacadeDi.kt",
            content = facadeDi.trimIndent(),
        )

        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files

        val found =
            LayerPlacementChecks.checkDomainAndCorePurity(files = files) +
                LayerPlacementChecks.checkFacadeBoundaries(files = files) +
                ShapeChecks.checkPackageFormulaAndDepth(files = files)
        assertEquals(
            expected =
                listOf(
                    "LP-04 forbidden import 'kotlinx.coroutines.launch'",
                    "LP-04 coroutine scheduling import 'kotlinx.coroutines.launch' forbidden in core-*",
                    "LP-04 forbidden import 'org.koin.core.module.Module'",
                    "KM-01 expect/actual forbidden in domain and core-*",
                    "BP-01 third-party import 'kotlinx.serialization.Serializable' leaked in :in-facade",
                    "package 'knotary.core.other' does not match canonical 'knotary.core.id'",
                    "FP-01 file path does not mirror package 'knotary.core.other'",
                    "FP-01 file path does not mirror package 'knotary.shared.notes.inbound.facade'",
                ).sorted(),
            actual = found.map { it.what }.sorted(),
        )
    }

    private fun assertCaught(
        rule: String,
        offences: List<Offence>,
    ) {
        assertTrue(actual = offences.isNotEmpty(), message = "Expected $rule offence")
    }
}

/** Plants a file in a module of [root], which counts as a repository of its own. */
internal fun writeFixture(
    root: File,
    module: String,
    path: String,
    content: String,
) {
    val file = File(root, "$module/src/commonMain/kotlin/$path")
    file.parentFile.mkdirs()
    file.writeText(text = content)
    root.resolve(relative = ModuleDeclarations.PATH).apply { parentFile.mkdirs() }.appendText(text = "")
}
