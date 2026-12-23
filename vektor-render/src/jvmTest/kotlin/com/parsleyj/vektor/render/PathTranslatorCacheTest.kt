package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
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
        val data = pathDataAt(1f)
        assertSame(translator.translate(data), translator.translate(data))
        // Structural equality suffices — a rebuilt-but-equal value hits too.
        assertSame(translator.translate(data), translator.translate(pathDataAt(1f)))
    }

    @Test
    fun `cap evicts the least recently used entry`() {
        val translator = PathTranslator()
        val cold = pathDataAt(-1f)
        val coldPath = translator.translate(cold)
        // Fill the cache to capacity with distinct entries.
        repeat(PathTranslator.MAX_ENTRIES) { i ->
            translator.translate(pathDataAt(i.toFloat()))
        }
        // `cold` was the eldest — it must have been evicted.
        assertNotSame(coldPath, translator.translate(cold))
    }

    @Test
    fun `hits refresh recency`() {
        val translator = PathTranslator()
        val keptWarm = pathDataAt(-1f)
        val warmPath = translator.translate(keptWarm)
        // Fill to one below cap, touching keptWarm again afterwards.
        repeat(PathTranslator.MAX_ENTRIES - 1) { i ->
            translator.translate(pathDataAt(i.toFloat()))
        }
        assertSame(warmPath, translator.translate(keptWarm), "still cached at cap")
        // One more distinct entry pushes PAST cap: the eldest is now the
        // i=0 filler, not keptWarm (refreshed by the hit above).
        translator.translate(pathDataAt(9999f))
        assertSame(warmPath, translator.translate(keptWarm), "hit must refresh recency")
    }

    private fun pathDataAt(x: Float): PathData =
        PathData(
            persistentListOf(PathCommand.MoveTo(x, 0f), PathCommand.LineTo(x, 1f)),
        )
}
