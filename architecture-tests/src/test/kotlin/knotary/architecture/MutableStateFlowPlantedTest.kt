package knotary.architecture

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test

/** ST-01 rule 3: in `:domain`, one collection of a cold flow is one operation. */
class MutableStateFlowPlantedTest {
    @Test
    fun `TS-03 ST-01 a private class of the domain lives for one collection of a flow`(
        @TempDir dir: File,
    ) {
        plant(
            dir = dir,
            module = "shared-notes/domain",
            packageName = "knotary.shared.notes.domain.preview",
            code =
                """
                import kotlinx.coroutines.flow.MutableStateFlow

                public class ObservePreview {
                    public operator fun invoke(requests: Flow<PreviewRequest>): Flow<Preview> =
                        flow {
                            val screen = Screen()
                            try { emitAll(requests.map { screen.show(it) }) } finally { screen.close() }
                        }
                }

                // Screen() in a comment, and "Screen()" in a string
                private class Screen : AutoCloseable {
                    private val observation = MutableStateFlow(ReplacingObservation<Shown>())
                    override fun close() { }
                }
                """,
        )
        assertCaught(dir = dir, names = emptyList())
    }

    /** `class Screen(` itself looks like a call: the class's own text doesn't count as building it. */
    @Test
    fun `TS-03 ST-01 a private class with a constructor lives for one collection of a flow`(
        @TempDir dir: File,
    ) {
        plant(
            dir = dir,
            module = "shared-notes/domain",
            packageName = "knotary.shared.notes.domain.counted",
            code =
                """
                public fun count(first: Int): Flow<Int> = flow { emit(value = Screen(first = first).next()) }

                private class Screen(private val first: Int) {
                    private var shown = first
                    fun next(): Int = ++shown
                }
                """,
        )
        assertCaught(dir = dir, names = emptyList())
    }

    @Test
    fun `TS-03 ST-01 the domain keeps no class that outlives the flow, is seen outside or is never built`(
        @TempDir dir: File,
    ) {
        plant(
            dir = dir,
            module = "shared-notes/domain",
            packageName = "knotary.shared.notes.domain.twice",
            code =
                """
                import kotlinx.coroutines.flow.MutableStateFlow

                public fun observe(): Flow<Int> = flow<Int> { emit(value = Twice().next()) }
                public fun peek(): Int { return Twice().next() }
                private class Twice { private val seen = MutableStateFlow(0) }     // seen
                """,
        )
        plant(
            dir = dir,
            module = "shared-notes/domain",
            packageName = "knotary.shared.notes.domain.shared",
            code =
                """
                public fun observe(): Flow<Int> = flow { emit(value = Shared().next()) }
                internal class Shared { private var count = 0 }                    // count
                """,
        )
        plant(
            dir = dir,
            module = "shared-notes/domain",
            packageName = "knotary.shared.notes.domain.unused",
            code = "private class Unused { private var left = 0 }                     // left",
        )
        assertCaught(dir = dir, names = listOf("seen", "count", "left"))
    }
}
