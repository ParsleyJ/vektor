package com.parsleyj.vektor.render

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.infra.draw.assembly.KEPT_TEXT_ENVIRONMENTS
import com.parsleyj.vektor.infra.draw.assembly.RenderTextMeasureCache
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.render.internal.outbound.RenderProjectionCache
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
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
    fun `separate rasterizers do not share, supplied holder does`() =
        runBlocking {
            val firstCache = projectionCache() as RenderProjectionCache
            val secondCache = projectionCache() as RenderProjectionCache
            val first = VektorRasterizer(projectionCache = firstCache)
            val second = VektorRasterizer(projectionCache = secondCache)
            val shared = VektorRasterizer(projectionCache = firstCache)
            val document = svgDoc()
            val resolver = DataUriAssetResolver()
            first.rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            second.rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            shared.rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            assertEquals(expected = 1, actual = firstCache.documents.misses)
            assertEquals(expected = 1, actual = secondCache.documents.misses)
        }

    @Test
    fun `zero document limit and zero byte budget retain nothing`() =
        runBlocking {
            for (cache in listOf(projectionCache(maxDocuments = 0), projectionCache(maxBytes = 0))) {
                val holder = cache as RenderProjectionCache
                val rasterizer = VektorRasterizer(projectionCache = holder)
                val document = svgDoc()
                val resolver = DataUriAssetResolver()
                repeat(times = 2) {
                    rasterizer.rasterize(
                        document = document,
                        size = PixelSize(width = 10, height = 10),
                        assetResolver = resolver,
                    )
                }
                assertEquals(expected = 2, actual = holder.documents.misses)
            }
        }

    @Test
    fun `zero subtree limit retains no subtree entries`() {
        val holder = projectionCache(maxDocuments = 0, maxSubtrees = 0) as RenderProjectionCache
        ProjectAssembly.pipeline().renderTree(
            document = svgDoc(),
            viewport = null,
            budget = CreationBudget(),
            issues =
                IssueSink {
                },
            projectionCache = holder,
        )
        assertEquals(expected = 0L, actual = holder.budget.retainedBytes)
    }

    @Test
    fun `default rasterizer retains nothing and new rasterizers are independent`() =
        runBlocking {
            var loads = 0
            val resolver =
                AssetResolver {
                    loads++
                    null
                }
            val document = svgDoc { image(href = "file:test", x = 0f, y = 0f, width = 1f, height = 1f) }
            val size = PixelSize(width = 10, height = 10)
            VektorRasterizer.Default.rasterize(document = document, size = size, assetResolver = resolver)
            VektorRasterizer.Default.rasterize(document = document, size = size, assetResolver = resolver)
            assertEquals(expected = 2, actual = loads)
            val first = VektorRasterizer()
            val second = VektorRasterizer()
            first.rasterize(document = document, size = size, assetResolver = resolver)
            first.rasterize(document = document, size = size, assetResolver = resolver)
            second.rasterize(document = document, size = size, assetResolver = resolver)
            assertEquals(expected = 4, actual = loads)
        }

    @Test
    fun `each tier can use more than half of the same budget`() =
        runBlocking {
            val document = svgDoc()
            val subtreeProbe = projectionCache(maxDocuments = 0) as RenderProjectionCache
            ProjectAssembly.pipeline().renderTree(
                document = document,
                viewport = null,
                budget = CreationBudget(),
                issues =
                    IssueSink {
                    },
                projectionCache = subtreeProbe,
            )
            val subtreeBytes = subtreeProbe.budget.retainedBytes
            assertTrue(actual = subtreeBytes > 0)
            val subtree = projectionCache(maxBytes = subtreeBytes + 1, maxDocuments = 0) as RenderProjectionCache
            ProjectAssembly.pipeline().renderTree(
                document = document,
                viewport = null,
                budget = CreationBudget(),
                issues =
                    IssueSink {
                    },
                projectionCache = subtree,
            )
            assertTrue(actual = subtree.budget.retainedBytes > (subtreeBytes + 1) / 2)

            val documentProbe = projectionCache(maxSubtrees = 0) as RenderProjectionCache
            val resolver = DataUriAssetResolver()
            VektorRasterizer(
                projectionCache = documentProbe,
            ).rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            val documentBytes = documentProbe.budget.retainedBytes
            assertTrue(actual = documentBytes > 0)
            val documents = projectionCache(maxBytes = documentBytes + 1, maxSubtrees = 0) as RenderProjectionCache
            VektorRasterizer(
                projectionCache = documents,
            ).rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            assertTrue(actual = documents.budget.retainedBytes > (documentBytes + 1) / 2)

            val limit = maxOf(a = subtreeBytes, b = documentBytes) + 1
            val both = projectionCache(maxBytes = limit) as RenderProjectionCache
            val rasterizer = VektorRasterizer(projectionCache = both)
            repeat(times = 2) {
                rasterizer.rasterize(
                    document = document,
                    size = PixelSize(width = 10, height = 10),
                    assetResolver = resolver,
                )
            }
            assertTrue(actual = both.budget.retainedBytes <= limit)
            assertEquals(expected = 1, actual = both.documents.misses)
        }

    @Test
    fun `shared budget evicts the least recently used entry across tiers`() =
        runBlocking {
            val document = svgDoc()
            val resolver = DataUriAssetResolver()
            val subtreeProbe = projectionCache(maxDocuments = 0) as RenderProjectionCache
            ProjectAssembly.pipeline().renderTree(
                document = document,
                viewport = null,
                budget = CreationBudget(),
                issues =
                    IssueSink {
                    },
                projectionCache = subtreeProbe,
            )
            val subtreeBytes = subtreeProbe.budget.retainedBytes
            assertTrue(actual = subtreeBytes > 0)
            val documentProbe = projectionCache(maxSubtrees = 0) as RenderProjectionCache
            VektorRasterizer(
                projectionCache = documentProbe,
            ).rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            val documentBytes = documentProbe.budget.retainedBytes
            assertTrue(actual = documentBytes > 0)
            val limit = maxOf(a = subtreeBytes, b = documentBytes) + 1

            val documentsFirst = projectionCache(maxBytes = limit) as RenderProjectionCache
            val documentsOnly =
                VektorRasterizer(
                    parser = VektorParser.Default,
                    pipeline = ProjectAssembly.pipeline(),
                    treeRenderer = ComposeCanvasRenderer(),
                    projectionCache = documentsFirst.documents,
                )
            documentsOnly.rasterize(
                document = document,
                size = PixelSize(width = 10, height = 10),
                assetResolver = resolver,
            )
            assertEquals(expected = documentBytes, actual = documentsFirst.budget.retainedBytes)
            ProjectAssembly.pipeline().renderTree(
                document = document,
                viewport = null,
                budget = CreationBudget(),
                issues =
                    IssueSink {
                    },
                projectionCache = documentsFirst,
            )
            assertEquals(
                expected = subtreeBytes,
                actual = documentsFirst.budget.retainedBytes,
                message = "the new subtree entry is retained",
            )
            VektorRasterizer(
                projectionCache = documentsFirst,
            ).rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            assertEquals(
                expected = 2,
                actual = documentsFirst.documents.misses,
                message = "the older document entry was evicted",
            )

            val subtreesFirst = projectionCache(maxBytes = limit) as RenderProjectionCache
            ProjectAssembly.pipeline().renderTree(
                document = document,
                viewport = null,
                budget = CreationBudget(),
                issues =
                    IssueSink {
                    },
                projectionCache = subtreesFirst,
            )
            assertEquals(expected = subtreeBytes, actual = subtreesFirst.budget.retainedBytes)
            val subtreesRasterizer = VektorRasterizer(projectionCache = subtreesFirst)
            subtreesRasterizer.rasterize(
                document = document,
                size = PixelSize(width = 10, height = 10),
                assetResolver = resolver,
            )
            assertTrue(actual = subtreesFirst.budget.retainedBytes <= limit)
            subtreesRasterizer.rasterize(
                document = document,
                size = PixelSize(width = 10, height = 10),
                assetResolver = resolver,
            )
            assertEquals(
                expected = 1,
                actual = subtreesFirst.documents.misses,
                message = "the new document entry is retained",
            )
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
        assertTrue(actual = "projectionCache()" in projectionError.message.orEmpty())

        val foreignText = object : TextMeasureCache {}
        val textError =
            assertFailsWith<IllegalArgumentException> {
                VektorRasterizer(textMeasureCache = foreignText)
            }
        assertTrue(actual = "textMeasureCache()" in textError.message.orEmpty())

        val pipelineError =
            assertFailsWith<IllegalArgumentException> {
                ProjectAssembly
                    .pipeline()
                    .renderTree(
                        document = svgDoc(),
                        viewport = null,
                        budget = CreationBudget(),
                        issues =
                            IssueSink {
                            },
                        projectionCache = foreignProjection,
                    )
            }
        assertTrue(actual = "projectionCache()" in pipelineError.message.orEmpty())
    }

    @Test
    fun `text measure cache keeps a bounded set of environments`() {
        val cache: TextMeasureCache = textMeasureCache()
        val resolver = createFontFamilyResolver()
        val first: TextMeasurer =
            cache.measurer(
                resolver = resolver,
                density = Density(density = 1f),
                direction = LayoutDirection.Ltr,
            )
        val second: TextMeasurer =
            cache.measurer(
                resolver = resolver,
                density = Density(density = 2f),
                direction = LayoutDirection.Ltr,
            )
        val again: TextMeasurer =
            cache.measurer(
                resolver = resolver,
                density = Density(density = 1f),
                direction = LayoutDirection.Ltr,
            )
        assertSame(expected = first, actual = again)
        assertNotSame(illegal = first, actual = second)
        (1..KEPT_TEXT_ENVIRONMENTS).forEach { index ->
            cache.measurer(
                resolver = resolver,
                density = Density(density = index + 2f),
                direction = LayoutDirection.Ltr,
            )
        }
        val afterEviction: TextMeasurer =
            cache.measurer(
                resolver = resolver,
                density = Density(density = 1f),
                direction = LayoutDirection.Ltr,
            )
        assertNotSame(illegal = first, actual = afterEviction)
        assertNotSame(illegal = second, actual = afterEviction)
    }
}
