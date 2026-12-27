package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.render.internal.domain.DocProjectionKey
import com.parsleyj.vektor.render.internal.domain.DocumentProjectionCache
import com.parsleyj.vektor.render.internal.outbound.ComposeCanvasRenderer
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * [VektorRasterizer.rasterize] against the [DocumentProjectionCache] port,
 * with a fake in place of the in-memory adapter.
 */
class DocumentProjectionCachePortTest {
    @Test
    fun `a miss looks up and stores the projection under the document, resolver and no viewport`() {
        val cache = RecordingProjectionCache(cached = null)
        val doc = circleDoc()
        val resolver: AssetResolver = DataUriAssetResolver()
        val fonts = FontResolver { _, _, _ -> null }

        runBlocking {
            rasterizerWith(cache).rasterize(document = doc, size = SIZE, assetResolver = resolver, fontResolver = fonts)
        }

        val expectedKey = DocProjectionKey(document = doc, resolverToken = resolver, viewport = null)
        assertEquals(listOf(expectedKey), cache.lookups, "one lookup under the document key")
        assertEquals(listOf<Any?>(fonts), cache.lookupFonts, "the lookup carries the caller's font resolver")
        val stored = cache.stores.single()
        assertEquals(expectedKey, stored.key, "the computed tree is stored under the looked-up key")
        assertSame(doc, stored.key.document, "the key holds the document by reference")
        assertSame(resolver, stored.key.resolverToken, "the key holds the resolver by reference")
        assertTrue(stored.tree.isNotEmpty(), "the stored tree is the computed projection")
        assertFalse(stored.dependsOnFonts, "a document without nested SVG does not depend on fonts")
        assertSame(fonts, stored.fontResolver, "the store carries the caller's font resolver")
    }

    @Test
    fun `a hit draws the cached tree and stores nothing`() {
        val cache = RecordingProjectionCache(cached = emptyList())

        val result =
            runBlocking {
                rasterizerWith(cache).rasterize(document = circleDoc(), size = SIZE, background = Color.White)
            }

        assertEquals(0, cache.stores.size, "a hit never stores")
        val centre = result.bitmap.toPixelMap()[SIZE.width / 2, SIZE.height / 2]
        assertEquals(Color.White, centre, "the empty cached tree is drawn instead of the document's circle")
    }
}

/** One recorded [DocumentProjectionCache.put]. */
private class StoredProjection(
    val key: DocProjectionKey,
    val tree: List<Renderable>,
    val dependsOnFonts: Boolean,
    val fontResolver: Any?,
)

/** A [DocumentProjectionCache] answering every lookup with [cached] and recording each call. */
private class RecordingProjectionCache(
    private val cached: List<Renderable>?,
) : DocumentProjectionCache {
    val lookups: MutableList<DocProjectionKey> = mutableListOf()
    val lookupFonts: MutableList<Any?> = mutableListOf()
    val stores: MutableList<StoredProjection> = mutableListOf()

    override fun get(
        key: DocProjectionKey,
        fontResolver: Any?,
    ): List<Renderable>? {
        lookups += key
        lookupFonts += fontResolver
        return cached
    }

    override fun put(
        key: DocProjectionKey,
        tree: List<Renderable>,
        dependsOnFonts: Boolean,
        fontResolver: Any?,
        drawn: SvgDocument,
    ) {
        stores += StoredProjection(key, tree, dependsOnFonts, fontResolver)
    }
}

/** A default-wired rasterizer whose projection cache is [cache]. */
private fun rasterizerWith(cache: DocumentProjectionCache): VektorRasterizer =
    VektorRasterizer(VektorParser.Default, VektorPipeline.Default, ComposeCanvasRenderer(), cache)

private val SIZE: IntSize = IntSize(64, 64)

private fun circleDoc() =
    Build.document {
        svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
            circle(cx = 32f, cy = 32f, r = 16f, style = Style(fill = Paint.Solid(TestColors.GREEN)))
        }
    }
