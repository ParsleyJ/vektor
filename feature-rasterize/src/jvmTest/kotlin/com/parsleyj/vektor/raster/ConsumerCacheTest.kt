package com.parsleyj.vektor.raster

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.infra.draw.assembly.KEPT_TEXT_ENVIRONMENTS
import com.parsleyj.vektor.infra.draw.assembly.RenderTextMeasureCache
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.testsupport.svgDoc
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ConsumerCacheTest {
    @Test
    fun `separate rasterizers do not share, supplied holder does`() =
        runBlocking {
            val firstCache = projectionCache()
            val secondCache = projectionCache()
            val first = VektorRasterizer(projectionCache = firstCache)
            val second = VektorRasterizer(projectionCache = secondCache)
            val shared = VektorRasterizer(projectionCache = firstCache)
            val document = svgDoc()
            val resolver = DataUriAssetResolver()
            first.rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            second.rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            shared.rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            assertEquals(expected = 1, actual = RenderAssembly.documentsOf(holder = firstCache).misses)
            assertEquals(expected = 1, actual = RenderAssembly.documentsOf(holder = secondCache).misses)
        }

    @Test
    fun `zero document limit and zero byte budget retain nothing`() =
        runBlocking {
            for (cache in listOf(projectionCache(maxDocuments = 0), projectionCache(maxBytes = 0))) {
                val holder = cache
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
                assertEquals(expected = 2, actual = RenderAssembly.documentsOf(holder = holder).misses)
            }
        }

    @Test
    fun `zero subtree limit retains no subtree entries`() {
        val holder = projectionCache(maxDocuments = 0, maxSubtrees = 0)
        ProjectAssembly.pipeline().renderTree(
            document = svgDoc(),
            viewport = null,
            budget = CreationBudget(),
            issues =
                IssueSink {
                },
            projectionCache = holder,
        )
        assertEquals(expected = 0L, actual = RenderAssembly.retainedBytesOf(holder = holder))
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
            val subtreeProbe = projectionCache(maxDocuments = 0)
            ProjectAssembly.pipeline().renderTree(
                document = document,
                viewport = null,
                budget = CreationBudget(),
                issues =
                    IssueSink {
                    },
                projectionCache = subtreeProbe,
            )
            val subtreeBytes = RenderAssembly.retainedBytesOf(holder = subtreeProbe)
            assertTrue(actual = subtreeBytes > 0)
            val subtree = projectionCache(maxBytes = subtreeBytes + 1, maxDocuments = 0)
            ProjectAssembly.pipeline().renderTree(
                document = document,
                viewport = null,
                budget = CreationBudget(),
                issues =
                    IssueSink {
                    },
                projectionCache = subtree,
            )
            assertTrue(actual = RenderAssembly.retainedBytesOf(holder = subtree) > (subtreeBytes + 1) / 2)

            val documentProbe = projectionCache(maxSubtrees = 0)
            val resolver = DataUriAssetResolver()
            VektorRasterizer(
                projectionCache = documentProbe,
            ).rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            val documentBytes = RenderAssembly.retainedBytesOf(holder = documentProbe)
            assertTrue(actual = documentBytes > 0)
            val documents = projectionCache(maxBytes = documentBytes + 1, maxSubtrees = 0)
            VektorRasterizer(
                projectionCache = documents,
            ).rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            assertTrue(actual = RenderAssembly.retainedBytesOf(holder = documents) > (documentBytes + 1) / 2)

            val limit = maxOf(a = subtreeBytes, b = documentBytes) + 1
            val both = projectionCache(maxBytes = limit)
            val rasterizer = VektorRasterizer(projectionCache = both)
            repeat(times = 2) {
                rasterizer.rasterize(
                    document = document,
                    size = PixelSize(width = 10, height = 10),
                    assetResolver = resolver,
                )
            }
            assertTrue(actual = RenderAssembly.retainedBytesOf(holder = both) <= limit)
            assertEquals(expected = 1, actual = RenderAssembly.documentsOf(holder = both).misses)
        }

    @Test
    fun `shared budget evicts the least recently used entry across tiers`() =
        runBlocking {
            val document = svgDoc()
            val resolver = DataUriAssetResolver()
            val subtreeProbe = projectionCache(maxDocuments = 0)
            ProjectAssembly.pipeline().renderTree(
                document = document,
                viewport = null,
                budget = CreationBudget(),
                issues =
                    IssueSink {
                    },
                projectionCache = subtreeProbe,
            )
            val subtreeBytes = RenderAssembly.retainedBytesOf(holder = subtreeProbe)
            assertTrue(actual = subtreeBytes > 0)
            val documentProbe = projectionCache(maxSubtrees = 0)
            VektorRasterizer(
                projectionCache = documentProbe,
            ).rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            val documentBytes = RenderAssembly.retainedBytesOf(holder = documentProbe)
            assertTrue(actual = documentBytes > 0)
            val limit = maxOf(a = subtreeBytes, b = documentBytes) + 1

            val documentsFirst = projectionCache(maxBytes = limit)
            val documentsOnly =
                VektorRasterizer(
                    pipeline = ProjectAssembly.pipeline(),
                    treeRenderer = ComposeCanvasRenderer(),
                    projectionCache = RenderAssembly.documentsOf(holder = documentsFirst),
                )
            documentsOnly.rasterize(
                document = document,
                size = PixelSize(width = 10, height = 10),
                assetResolver = resolver,
            )
            assertEquals(expected = documentBytes, actual = RenderAssembly.retainedBytesOf(holder = documentsFirst))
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
                actual = RenderAssembly.retainedBytesOf(holder = documentsFirst),
                message = "the new subtree entry is retained",
            )
            VektorRasterizer(
                projectionCache = documentsFirst,
            ).rasterize(document = document, size = PixelSize(width = 10, height = 10), assetResolver = resolver)
            assertEquals(
                expected = 2,
                actual = RenderAssembly.documentsOf(holder = documentsFirst).misses,
                message = "the older document entry was evicted",
            )

            val subtreesFirst = projectionCache(maxBytes = limit)
            ProjectAssembly.pipeline().renderTree(
                document = document,
                viewport = null,
                budget = CreationBudget(),
                issues =
                    IssueSink {
                    },
                projectionCache = subtreesFirst,
            )
            assertEquals(expected = subtreeBytes, actual = RenderAssembly.retainedBytesOf(holder = subtreesFirst))
            val subtreesRasterizer = VektorRasterizer(projectionCache = subtreesFirst)
            subtreesRasterizer.rasterize(
                document = document,
                size = PixelSize(width = 10, height = 10),
                assetResolver = resolver,
            )
            assertTrue(actual = RenderAssembly.retainedBytesOf(holder = subtreesFirst) <= limit)
            subtreesRasterizer.rasterize(
                document = document,
                size = PixelSize(width = 10, height = 10),
                assetResolver = resolver,
            )
            assertEquals(
                expected = 1,
                actual = RenderAssembly.documentsOf(holder = subtreesFirst).misses,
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
        val cache: RenderTextMeasureCache = assertIs<RenderTextMeasureCache>(value = textMeasureCache())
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
