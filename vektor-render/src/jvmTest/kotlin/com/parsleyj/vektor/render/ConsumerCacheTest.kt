package com.parsleyj.vektor.render

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.CreationBudget
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.ProjectionCache
import com.parsleyj.vektor.core.TextMeasureCache
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.render.internal.outbound.ComposeCanvasRenderer
import com.parsleyj.vektor.render.internal.outbound.KEPT_TEXT_ENVIRONMENTS
import com.parsleyj.vektor.render.internal.outbound.RenderProjectionCache
import com.parsleyj.vektor.render.internal.outbound.RenderTextMeasureCache
import com.parsleyj.vektor.testsupport.svgDoc
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ConsumerCacheTest {
    @Test
    fun `separate rasterizers do not share, supplied holder does`() = runBlocking {
        val firstCache = projectionCache() as RenderProjectionCache
        val secondCache = projectionCache() as RenderProjectionCache
        val first = VektorRasterizer(firstCache)
        val second = VektorRasterizer(secondCache)
        val shared = VektorRasterizer(firstCache)
        val document = svgDoc()
        val resolver = DataUriAssetResolver()
        first.rasterize(document, PixelSize(10, 10), assetResolver = resolver)
        second.rasterize(document, PixelSize(10, 10), assetResolver = resolver)
        shared.rasterize(document, PixelSize(10, 10), assetResolver = resolver)
        assertEquals(1, firstCache.documents.misses)
        assertEquals(1, secondCache.documents.misses)
    }

    @Test
    fun `zero document limit and zero byte budget retain nothing`() = runBlocking {
        for (cache in listOf(projectionCache(maxDocuments = 0), projectionCache(maxBytes = 0))) {
            val holder = cache as RenderProjectionCache
            val rasterizer = VektorRasterizer(holder)
            val document = svgDoc()
            val resolver = DataUriAssetResolver()
            repeat(2) { rasterizer.rasterize(document, PixelSize(10, 10), assetResolver = resolver) }
            assertEquals(2, holder.documents.misses)
        }
    }

    @Test
    fun `zero subtree limit retains no subtree entries`() {
        val holder = projectionCache(maxDocuments = 0, maxSubtrees = 0) as RenderProjectionCache
        VektorPipeline.renderTree(svgDoc(), null, CreationBudget(), IssueSink {}, holder)
        assertEquals(0L, holder.budget.retainedBytes)
    }

    @Test
    fun `default rasterizer retains nothing and new rasterizers are independent`() = runBlocking {
        var loads = 0
        val resolver = AssetResolver { loads++; null }
        val document = svgDoc { image(href = "file:test", x = 0f, y = 0f, width = 1f, height = 1f) }
        val size = PixelSize(10, 10)
        VektorRasterizer.Default.rasterize(document, size, assetResolver = resolver)
        VektorRasterizer.Default.rasterize(document, size, assetResolver = resolver)
        assertEquals(2, loads)
        val first = VektorRasterizer()
        val second = VektorRasterizer()
        first.rasterize(document, size, assetResolver = resolver)
        first.rasterize(document, size, assetResolver = resolver)
        second.rasterize(document, size, assetResolver = resolver)
        assertEquals(4, loads)
    }

    @Test
    fun `each tier can use more than half of the same budget`() = runBlocking {
        val document = svgDoc()
        val subtreeProbe = projectionCache(maxDocuments = 0) as RenderProjectionCache
        VektorPipeline.renderTree(document, null, CreationBudget(), IssueSink {}, subtreeProbe)
        val subtreeBytes = subtreeProbe.budget.retainedBytes
        assertTrue(subtreeBytes > 0)
        val subtree = projectionCache(maxBytes = subtreeBytes + 1, maxDocuments = 0) as RenderProjectionCache
        VektorPipeline.renderTree(document, null, CreationBudget(), IssueSink {}, subtree)
        assertTrue(subtree.budget.retainedBytes > (subtreeBytes + 1) / 2)

        val documentProbe = projectionCache(maxSubtrees = 0) as RenderProjectionCache
        val resolver = DataUriAssetResolver()
        VektorRasterizer(documentProbe).rasterize(document, PixelSize(10, 10), assetResolver = resolver)
        val documentBytes = documentProbe.budget.retainedBytes
        assertTrue(documentBytes > 0)
        val documents = projectionCache(maxBytes = documentBytes + 1, maxSubtrees = 0) as RenderProjectionCache
        VektorRasterizer(documents).rasterize(document, PixelSize(10, 10), assetResolver = resolver)
        assertTrue(documents.budget.retainedBytes > (documentBytes + 1) / 2)

        val limit = maxOf(subtreeBytes, documentBytes) + 1
        val both = projectionCache(maxBytes = limit) as RenderProjectionCache
        val rasterizer = VektorRasterizer(both)
        repeat(2) { rasterizer.rasterize(document, PixelSize(10, 10), assetResolver = resolver) }
        assertTrue(both.budget.retainedBytes <= limit)
        assertEquals(1, both.documents.misses)
    }

    @Test
    fun `shared budget evicts the least recently used entry across tiers`() = runBlocking {
        val document = svgDoc()
        val resolver = DataUriAssetResolver()
        val subtreeProbe = projectionCache(maxDocuments = 0) as RenderProjectionCache
        VektorPipeline.renderTree(document, null, CreationBudget(), IssueSink {}, subtreeProbe)
        val subtreeBytes = subtreeProbe.budget.retainedBytes
        assertTrue(subtreeBytes > 0)
        val documentProbe = projectionCache(maxSubtrees = 0) as RenderProjectionCache
        VektorRasterizer(documentProbe).rasterize(document, PixelSize(10, 10), assetResolver = resolver)
        val documentBytes = documentProbe.budget.retainedBytes
        assertTrue(documentBytes > 0)
        val limit = maxOf(subtreeBytes, documentBytes) + 1

        val documentsFirst = projectionCache(maxBytes = limit) as RenderProjectionCache
        val documentsOnly =
            VektorRasterizer(VektorParser.Default, VektorPipeline.Default, ComposeCanvasRenderer(), documentsFirst.documents)
        documentsOnly.rasterize(document, PixelSize(10, 10), assetResolver = resolver)
        assertEquals(documentBytes, documentsFirst.budget.retainedBytes)
        VektorPipeline.renderTree(document, null, CreationBudget(), IssueSink {}, documentsFirst)
        assertEquals(subtreeBytes, documentsFirst.budget.retainedBytes, "the new subtree entry is retained")
        VektorRasterizer(documentsFirst).rasterize(document, PixelSize(10, 10), assetResolver = resolver)
        assertEquals(2, documentsFirst.documents.misses, "the older document entry was evicted")

        val subtreesFirst = projectionCache(maxBytes = limit) as RenderProjectionCache
        VektorPipeline.renderTree(document, null, CreationBudget(), IssueSink {}, subtreesFirst)
        assertEquals(subtreeBytes, subtreesFirst.budget.retainedBytes)
        val subtreesRasterizer = VektorRasterizer(subtreesFirst)
        subtreesRasterizer.rasterize(document, PixelSize(10, 10), assetResolver = resolver)
        assertTrue(subtreesFirst.budget.retainedBytes <= limit)
        subtreesRasterizer.rasterize(document, PixelSize(10, 10), assetResolver = resolver)
        assertEquals(1, subtreesFirst.documents.misses, "the new document entry is retained")
    }

    @Test
    fun `foreign cache holders fail with the factory message`() {
        val foreignProjection =
            object : ProjectionCache {
                override fun subtreeMemo(): Any = Any()
            }
        val projectionError =
            assertFailsWith<IllegalArgumentException> {
                VektorRasterizer(projectionCache = foreignProjection)
            }
        assertTrue("projectionCache()" in projectionError.message.orEmpty())

        val foreignText = object : TextMeasureCache {}
        val textError =
            assertFailsWith<IllegalArgumentException> {
                VektorRasterizer(textMeasureCache = foreignText)
            }
        assertTrue("textMeasureCache()" in textError.message.orEmpty())

        val pipelineError =
            assertFailsWith<IllegalArgumentException> {
                VektorPipeline.renderTree(svgDoc(), null, CreationBudget(), IssueSink {}, foreignProjection)
            }
        assertTrue("projectionCache()" in pipelineError.message.orEmpty())
    }

    @Test
    fun `text measure cache keeps a bounded set of environments`() {
        val cache: TextMeasureCache = textMeasureCache()
        val resolver = createFontFamilyResolver()
        val first: TextMeasurer = cache.measurer(resolver, Density(1f), LayoutDirection.Ltr)
        val second: TextMeasurer = cache.measurer(resolver, Density(2f), LayoutDirection.Ltr)
        val again: TextMeasurer = cache.measurer(resolver, Density(1f), LayoutDirection.Ltr)
        assertSame(first, again)
        assertNotSame(first, second)
        (1..KEPT_TEXT_ENVIRONMENTS).forEach { index ->
            cache.measurer(resolver, Density(index + 2f), LayoutDirection.Ltr)
        }
        val afterEviction: TextMeasurer = cache.measurer(resolver, Density(1f), LayoutDirection.Ltr)
        assertNotSame(first, afterEviction)
        assertNotSame(second, afterEviction)
    }
}
