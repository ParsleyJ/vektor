package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** Each planted line that must be found ends in the name it is found under. */
class MutableStatePlantedTest {
    @Test
    fun `TS-03 ST-01 in core a working class is hidden and nothing that lasts holds one`(
        @TempDir dir: File,
    ) {
        plant(
            dir = dir,
            module = "core-layout",
            packageName = "knotary.core.layout",
            code =
                """
                import java.util.TreeMap
                import knotary.core.layout.scratch.Scratch as Notes

                internal class Working { var step: Int = 0 }
                private class Wraps(val inner: List<Working>)
                internal class Extends : Base()
                internal abstract class Base { protected val seen = mutableSetOf<Int>() }
                public class Result(public val steps: List<Int>, private val order: Comparator<Working>)
                public class Reads(private val scratch: Int) {
                    public val size: MutableList<Int> get() = mutableListOf(scratch)
                    public fun run(): Int { val work = Working(); work.step += 1; return work.step }
                }
                public object Tables { private val sizes = mapOf(1 to 2); private val all = mutableListOf(1).toList() }
                private val names: List<String> = listOf("a")
                private val steps = mapOf("a" to Working::step, "b" to Reads(1))

                public class PublicVar { private var last = 0 }                     // PublicVar
                public class PublicHolder(private val working: Working)             // PublicHolder
                public class PublicThrough { private val deep = Wraps(emptyList()) } // PublicThrough
                public class PublicHeir : Extends()                                 // PublicHeir
                internal object Memo { private val known = HashMap<Int, Int>() }    // Memo
                internal object Alias { private val notes: Notes? = null }          // Alias
                internal object Java { private val tree = TreeMap<Int, Int>() }     // Java
                internal class Kept { companion object { val shared = listOf(Working()) } } // Companion
                private val cache by lazy { mutableMapOf<Int, Int>() }              // cache
                internal var count: Int = 0                                         // count
                """,
        )
        plant(
            dir = dir,
            module = "core-layout",
            packageName = "knotary.core.layout.scratch",
            code = "internal class Scratch { var a = 1 }",
        )
        assertCaught(
            dir = dir,
            names =
                listOf(
                    "PublicVar",
                    "PublicHolder",
                    "PublicThrough",
                    "PublicHeir",
                    "Memo",
                    "Alias",
                    "Java",
                    "Companion",
                    "cache",
                    "count",
                ),
        )
    }

    @Test
    fun `TS-03 ST-01 a mutable collection is found in every form`(
        @TempDir dir: File,
    ) {
        plant(
            dir = dir,
            module = "core-forms",
            packageName = "knotary.core.forms",
            code =
                """
                import androidx.collection.MutableIntList
                import androidx.collection.mutableIntListOf
                import kotlinx.atomicfu.atomic

                private val order = listOf(1).asReversed()
                private val copy = mutableListOf(1).toList()
                private val build: StringBuilder.() -> Unit = { append("a") }
                private val fill: (MutableList<Int>) -> MutableList<Int> = { it }
                private val named: Map<String, MutableList<Int>.() -> Unit> = emptyMap()
                private val counter = object : Steps { override fun next(): Int { var a = 0; a += 1; return a } }
                internal object Same : Comparator<Int> by naturalOrder()
                public val LocalLanes: ProvidableCompositionLocal<Lanes> = staticCompositionLocalOf { error("none") }
                internal interface Steps { fun next(): Int }
                internal enum class Plain(val width: Int) { ONE(width = 1) }
                internal class Lanes(from: List<Int>) { val free = from.toMutableList() }

                private val listeners: MutableList<(Int) -> Unit> = ArrayList()       // listeners
                private val copied = listOf(1).toMutableList()                        // copied
                private val pairs = listOf(1 to 2).toMap().toMutableMap()             // pairs
                private val sorted = listOf(2).toSortedSet()                          // sorted
                private val late by lazy { listOf(1).toMutableSet() }                 // late
                private val back = mutableListOf(1).asReversed()                      // back
                private val lanes = Lanes(from = emptyList())                         // lanes
                internal object Heir : HashMap<Int, Int>()                            // Heir
                internal abstract class Of<T> { protected val seen = mutableSetOf<T>() }
                internal object Generic : Of<Int>()                                   // Generic
                internal object Proxy : MutableMap<Int, Int> by mutableMapOf()        // Proxy
                internal enum class Seen { ONE; var last = 0 }                        // Seen
                private val bare = object { val a = 1; var n = 0 }                    // bare
                private val steps: Steps = object : Steps { var n = 0 }               // steps
                private val ints = mutableIntListOf(1)                                // ints
                private val more: MutableIntList? = null                              // more
                private val hits = atomic(0)                                          // hits
                private val text = StringBuffer()                                     // text
                private val local = ThreadLocal.withInitial { 0 }                     // local
                """,
        )
        assertCaught(
            dir = dir,
            names =
                (
                    "listeners copied pairs sorted late back lanes Heir Generic " +
                        "Proxy Seen bare steps ints more hits text local"
                ).split(" "),
        )
    }

    @Test
    fun `TS-03 ST-01 domain has no mutable state and a type is known by its package`(
        @TempDir dir: File,
    ) {
        plant(
            dir = dir,
            module = "shared-notes/domain",
            packageName = "knotary.shared.notes.domain",
            code =
                """
                import kotlinx.coroutines.flow.MutableStateFlow

                internal class Channel(val name: String)
                internal class Program(val channel: Channel)

                private class Hidden { var step: Int = 0 }                          // step
                internal class Live { private val flow = MutableStateFlow(0) }      // flow
                """,
        )
        assertCaught(dir = dir, names = listOf("step", "flow"))
    }

    @Test
    fun `TS-03 ST-01 outside core lasting state has a named owner and DI registers no other`(
        @TempDir dir: File,
    ) {
        plant(
            dir = dir,
            module = "shared-notes/out-data",
            packageName = "knotary.shared.notes.outbound.data",
            code =
                """
                public class NotesCache { private val known = mutableMapOf<Int, Int>() }
                public class DefaultNotesRepository(private val cache: NotesCache)
                internal class Collector { val lines = StringBuilder() }

                public class Collected { private val collector = Collector() }      // Collected
                private var opened = 0                                              // opened
                """,
        )
        plant(
            dir = dir,
            module = "shared-notes/in-presentation",
            packageName = "knotary.shared.notes.inbound.presentation",
            code = "public class NotesViewModel { private var selected = 0 }",
        )
        plant(
            dir = dir,
            module = "shared-notes",
            packageName = "knotary.shared.notes.assembly",
            code =
                """
                import knotary.shared.notes.inbound.presentation.NotesViewModel
                import knotary.shared.notes.outbound.data.Collector
                import knotary.shared.notes.outbound.data.DefaultNotesRepository
                import knotary.shared.notes.outbound.data.NotesCache
                import org.koin.dsl.module

                internal val notesModule = module {
                    single { DefaultNotesRepository(cache = get()) }
                    singleOf(::NotesCache)
                    factory { NotesViewModel() }
                    // single { Collector() }
                    single<Any>(createdAtStart = true) { Collector() }              // Collector
                    factoryOf(::Collector)                                          // Collector
                }
                """,
        )
        plant(
            dir = dir,
            module = "shared-notes",
            packageName = "knotary.shared.notes.assembly.other",
            code = "internal fun single(make: () -> Any) = make()\ninternal val notKoin = single { Any() }",
        )
        assertCaught(dir = dir, names = listOf("Collected", "opened", "Collector", "Collector"))
    }

    @Test
    fun `TS-03 ST-01 a root module keeps no state, not even in a hidden class`(
        @TempDir dir: File,
    ) {
        plant(
            dir = dir,
            module = "shared-notes/out-memory",
            packageName = "knotary.shared.notes.outbound.memory",
            code = "public class NotesCache { private val known = mutableMapOf<Int, Int>() }",
        )
        plant(
            dir = dir,
            module = "shared-notes",
            packageName = "knotary.shared.notes.assembly",
            code =
                """
                import knotary.shared.notes.outbound.memory.NotesCache
                import kotlinx.coroutines.flow.MutableStateFlow

                internal class Wires(val cache: NotesCache)
                internal class Hides(val wires: Wires, private val order: List<Int>)
                internal fun count(names: List<String>): Int { var all = 0; names.forEach { all += it.length }; return all }

                internal class DefaultNotesFacade { private val open = MutableStateFlow(0) } // DefaultNotesFacade
                private class Counter { var count = 0 }                             // Counter
                private class Counts(val counter: Counter)                          // Counts
                """,
        )
        assertCaught(dir = dir, names = listOf("DefaultNotesFacade", "Counter", "Counts"))
    }

    @Test
    fun `TS-03 ST-01 the app keeps no state, not even with remember`(
        @TempDir dir: File,
    ) {
        plant(
            dir = dir,
            module = "app",
            packageName = "knotary.app",
            code =
                """
                import androidx.compose.runtime.mutableIntStateOf
                import androidx.compose.runtime.mutableStateListOf
                import androidx.compose.runtime.mutableStateMapOf
                import androidx.compose.runtime.mutableStateOf
                import androidx.compose.runtime.remember
                import androidx.compose.runtime.saveable.rememberSaveable
                import androidx.compose.runtime.toMutableStateList

                @Composable
                public fun AppRoot(graph: AppGraph, names: List<String>) {
                    val scope = rememberCoroutineScope()
                    val list = remember(graph) { graph.createList(scope = scope) }
                    val sizes = remember(names) {
                        val all = mutableListOf<Int>()
                        names.forEach { all += it.length }
                        all
                            .toList()
                    }
                    var studio by remember { mutableStateOf(false) }                // mutableStateOf
                    val open = rememberSaveable(graph, saver = Saver { it }) {
                        val first = names.first()
                        mutableStateListOf(first)                                   // mutableStateListOf
                    }
                    val shown = remember(names) { names.toMutableStateList() }      // toMutableStateList
                    val opened = remember { Opened() }                              // Opened
                    val page = remember { if (names.isEmpty()) mutableIntStateOf(1) else graph.page } // mutableIntStateOf
                    val marks = remember { val all = mutableStateMapOf<Int, Int>(); all } // mutableStateMapOf
                }

                internal class Opened { var last = 0 }                              // Opened
                """,
        )
        assertCaught(
            dir = dir,
            names =
                (
                    "mutableStateOf mutableStateListOf toMutableStateList Opened Opened " +
                        "mutableIntStateOf mutableStateMapOf"
                ).split(" "),
        )
    }

    @Test
    fun `TS-03 ST-01 the app names no ViewModel, it calls a Destination and passes the factory on`(
        @TempDir dir: File,
    ) {
        plant(
            dir = dir,
            module = "app",
            packageName = "knotary.app",
            code =
                """
                import knotary.feature.list.inbound.presentation.NoteListViewModel   // NoteListViewModel
                import org.koin.compose.viewmodel.koinViewModel                      // koinViewModel

                // a NoteListViewModel in a comment
                @Composable
                public fun AppRoot(graph: AppGraph) {
                    val scope = rememberCoroutineScope()
                    val list = remember(key1 = graph) { graph.createListViewModel(scope = scope) } // createListViewModel
                    val detail: NoteDetailViewModel = koinViewModel<NoteDetailViewModel>() // NoteDetailViewModel koinViewModel NoteDetailViewModel
                    val title = "NoteListViewModel"
                }
                """,
        )
        plant(
            dir = dir,
            module = "app",
            packageName = "knotary.app.destination",
            code =
                """
                import knotary.feature.list.inbound.presentation.NoteListViewModelFactory

                public class AppGraph(notes: NotesFacade) {
                    public val noteList: NoteListViewModelFactory = NoteListAssembly.createViewModelFactory(notesFacade = notes)
                }

                @Composable
                public fun AppRoot(graph: AppGraph) {
                    NoteListDestination(factory = graph.noteList, navigation = NoteListNavigation(onOpenDetail = {}))
                }
                """,
        )
        plant(dir = dir, module = "app-desktop", packageName = "knotary.app", code = "fun main() = DesktopViewModel()")
        val names = "NoteListViewModel koinViewModel createListViewModel NoteDetailViewModel koinViewModel"
        val found = assertCaught(dir = dir, names = names.split(" ") + "NoteDetailViewModel" + "DesktopViewModel")
        val what = found.map { it.what }
        val because =
            "a feature's <Name>Destination holds its ViewModel (cookbook: AndroidX ViewModels and Destinations)"
        assertContains(iterable = what, element = "ST-01 :app names 'createListViewModel' at line 10; $because")
        assertContains(iterable = what, element = "ST-01 :app-desktop names 'DesktopViewModel' at line 3; $because")
    }

    @Test
    fun `TS-03 ST-01 a flat UI kit owns its session and its named owners`(
        @TempDir dir: File,
    ) {
        plant(
            dir = dir,
            module = "paint",
            packageName = "paint.kit",
            code =
                """
                import androidx.compose.runtime.mutableStateOf

                public class PaintState { public var zoom: Int by mutableStateOf(1) }
                public fun Paint() { val zoom = remember { mutableStateOf(1) } }
                internal object GlyphCache { private val known = mutableMapOf<Int, Int>() }

                internal object Glyphs { private val known = mutableMapOf<Int, Int>() } // Glyphs
                """,
        )
        dir
            .resolve(
                relative = ModuleDeclarations.PATH,
            ).writeText(text = ":paint tier=infra package=paint.kit published ui-kit")
        assertCaught(dir = dir, names = listOf(element = "Glyphs"))
    }

    @Test
    fun `TS-03 LB-05 a sample app is built like every other app and keeps no state`(
        @TempDir dir: File,
    ) {
        plant(
            dir = dir,
            module = "sample",
            packageName = "scriba.sample",
            code =
                """
                import androidx.compose.runtime.mutableStateOf
                import androidx.compose.runtime.remember

                private var opened = 0                                              // opened
                internal class Opened { var last = 0 }                             // Opened
                public fun AppRoot() { val open = remember { mutableStateOf(0) } } // mutableStateOf
                """,
        )
        dir
            .resolve(relative = ModuleDeclarations.PATH)
            .apply { parentFile.mkdirs() }
            .writeText(text = ":sample tier=app package=scriba.sample sample\n")
        assertCaught(dir = dir, names = listOf("opened", "Opened", "mutableStateOf"))
    }
}

/** ST-01 finds exactly the names in [names] in what [plant] put into [dir]. */
internal fun assertCaught(
    dir: File,
    names: List<String>,
): List<Offence> {
    val offences =
        MutableStateChecks.check(
            files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files,
        )
    assertEquals(
        expected = names.sorted(),
        actual = offences.map { it.what.substringAfter(delimiter = "'").substringBefore(delimiter = "'") }.sorted(),
        message = offences.joinToString(separator = "\n"),
    )
    return offences
}

internal fun plant(
    dir: File,
    module: String,
    packageName: String,
    code: String,
) {
    writeFixture(
        root = dir,
        module = module,
        path = "${packageName.replace(oldChar = '.', newChar = '/')}/Planted.kt",
        content = "package $packageName\n\n" + code.trimIndent(),
    )
}
