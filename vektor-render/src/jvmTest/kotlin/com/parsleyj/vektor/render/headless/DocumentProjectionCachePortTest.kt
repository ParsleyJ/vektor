package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.ArgbColor
import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.RasterFontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.shared.render.inbound.facade.DocProjectionKey
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentProjectionCache
import com.parsleyj.vektor.shared.render.inbound.facade.KeptProjection
import com.parsleyj.vektor.render.toRasterPixelMap
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import com.parsleyj.vektor.scene.ProjectionToken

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
        val fonts = RasterFontResolver { _, _, _ -> null }

        runBlocking {
            rasterizerWith(
                cache = cache,
            ).rasterize(
                document = doc,
                size = PixelSize(width = SIZE.width, height = SIZE.height),
                assetResolver = resolver,
                fontResolver = fonts,
            )
        }

        val expectedKey = DocProjectionKey(document = doc, resolverToken = ProjectionToken(value = resolver), viewport = null)
        assertEquals(
            expected = listOf(element = expectedKey),
            actual = cache.lookups,
            message = "one lookup under the document key",
        )
        assertEquals(
            expected = listOf<ProjectionToken?>(element = ProjectionToken(value = fonts)),
            actual = cache.lookupFonts,
            message = "the lookup carries the caller's font resolver",
        )
        val stored = cache.stores.single()
        assertEquals(
            expected = expectedKey,
            actual = stored.key,
            message = "the computed tree is stored under the looked-up key",
        )
        assertSame(expected = doc, actual = stored.key.document, message = "the key holds the document by reference")
        assertSame(
            expected = resolver,
            actual = stored.key.resolverToken.value,
            message = "the key holds the resolver by reference",
        )
        assertTrue(actual = stored.projection.tree.isNotEmpty(), message = "the stored tree is the computed projection")
        assertFalse(
            actual = stored.projection.dependsOnFonts,
            message = "a document without nested SVG does not depend on fonts",
        )
        assertSame(
            expected = fonts,
            actual = stored.projection.fontResolver?.value,
            message = "the store carries the caller's font resolver",
        )
    }

    @Test
    fun `a hit draws the cached tree and stores nothing`() {
        val cache = RecordingProjectionCache(cached = KeptProjection(tree = emptyList()))

        val result =
            runBlocking {
                rasterizerWith(
                    cache = cache,
                ).rasterize(
                    document = circleDoc(),
                    size = PixelSize(width = SIZE.width, height = SIZE.height),
                    background = ArgbColor.WHITE,
                )
            }

        assertEquals(expected = 0, actual = cache.stores.size, message = "a hit never stores")
        val centre = result.bitmap.toRasterPixelMap()[SIZE.width / 2, SIZE.height / 2]
        assertEquals(
            expected = Color.White,
            actual = centre,
            message = "the empty cached tree is drawn instead of the document's circle",
        )
    }
}

/** One recorded [DocumentProjectionCache.put]. */
private class StoredProjection(
    val key: DocProjectionKey,
    val projection: KeptProjection,
)

/** A [DocumentProjectionCache] answering every lookup with [cached] and recording each call. */
private class RecordingProjectionCache(
    private val cached: KeptProjection?,
) : DocumentProjectionCache {
    override val misses: Int
        get() = 0

    val lookups: MutableList<DocProjectionKey> = mutableListOf()
    val lookupFonts: MutableList<ProjectionToken?> = mutableListOf()
    val stores: MutableList<StoredProjection> = mutableListOf()

    override fun resetMisses() {
        // no misses are counted by this fake
    }

    override fun get(
        key: DocProjectionKey,
        fontResolver: ProjectionToken?,
    ): KeptProjection? {
        lookups += key
        lookupFonts += fontResolver
        return cached
    }

    override fun put(
        key: DocProjectionKey,
        projection: KeptProjection,
        drawn: SvgDocument,
    ) {
        stores += StoredProjection(key = key, projection = projection)
    }
}

/** A default-wired rasterizer whose projection cache is [cache]. */
private fun rasterizerWith(cache: DocumentProjectionCache): VektorRasterizer =
    VektorRasterizer(
        parser = VektorParser.Default,
        pipeline = ProjectAssembly.pipeline(),
        treeRenderer = ComposeCanvasRenderer(),
        projectionCache = cache,
    )

private val SIZE: IntSize = IntSize(width = 64, height = 64)

private fun circleDoc() =
    Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
            circle(cx = 32f, cy = 32f, r = 16f, style = Style(fill = Paint.Solid(color = TestColors.GREEN)))
        }
    }
