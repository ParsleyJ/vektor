package com.parsleyj.vektor.render

import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.render.internal.outbound.PathTranslator
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/**
 * Cache contracts for [PathTranslator]: structural-equality hits
 * return the SAME [androidx.compose.ui.graphics.Path] instance
 * (acceptance criterion), recency refreshes on hit, and the LRU cap
 * evicts the coldest entry.
 */
class PathTranslatorCacheTest {
    @Test
    fun `same path data yields the same translated instance`() {
        val translator = PathTranslator()
        val data = pathDataAt(x = 1f)
        assertSame(expected = translator.translate(data = data), actual = translator.translate(data = data))
        // Structural equality suffices — a rebuilt-but-equal value hits too.
        assertSame(
            expected = translator.translate(data = data),
            actual = translator.translate(data = pathDataAt(x = 1f)),
        )
    }

    @Test
    fun `cap evicts the least recently used entry`() {
        val translator = PathTranslator()
        val cold = pathDataAt(x = -1f)
        val coldPath = translator.translate(data = cold)
        // Fill the cache to capacity with distinct entries.
        repeat(times = PathTranslator.MAX_ENTRIES) { i ->
            translator.translate(data = pathDataAt(x = i.toFloat()))
        }
        // `cold` was the eldest — it must have been evicted.
        assertNotSame(illegal = coldPath, actual = translator.translate(data = cold))
    }

    @Test
    fun `hits refresh recency`() {
        val translator = PathTranslator()
        val keptWarm = pathDataAt(x = -1f)
        val warmPath = translator.translate(data = keptWarm)
        // Fill to one below cap, touching keptWarm again afterwards.
        repeat(times = PathTranslator.MAX_ENTRIES - 1) { i ->
            translator.translate(data = pathDataAt(x = i.toFloat()))
        }
        assertSame(expected = warmPath, actual = translator.translate(data = keptWarm), message = "still cached at cap")
        // One more distinct entry pushes PAST cap: the eldest is now the
        // i=0 filler, not keptWarm (refreshed by the hit above).
        translator.translate(data = pathDataAt(x = 9999f))
        assertSame(
            expected = warmPath,
            actual = translator.translate(data = keptWarm),
            message = "hit must refresh recency",
        )
    }

    private fun pathDataAt(x: Float): PathData =
        PathData(
            commands = persistentListOf(PathCommand.MoveTo(x = x, y = 0f), PathCommand.LineTo(x = x, y = 1f)),
        )
}
