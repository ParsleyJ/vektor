package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.prepareSvg
import com.parsleyj.vektor.raster.prepareSvgUnloaded

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.shared.render.inbound.facade.DocProjectionKey
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentProjectionCache
import com.parsleyj.vektor.shared.render.inbound.facade.KeptProjection
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import com.parsleyj.vektor.scene.ProjectionToken

/**
 * Characterization of the preparation half of [VektorRasterizer]: issue
 * order on every path, the projection-cache calls of `rasterize` and their
 * absence from `prepareSvg` and `prepareSvgUnloaded`, and the font
 * dependency each path records.
 */
class PreparationCharacterizationTest {
    @Test
    fun `a rasterize miss reports load issues then pipeline issues and stores once`() {
        val cache = RecordingCache(cached = null)
        val issues = mutableListOf<SvgIssue>()
        val resolver = MapResolver(payloads = mapOf(pair = GARBAGE to "not an image".encodeToByteArray()))
        val fonts = RasterFontResolver { _, _, _ -> null }

        runBlocking {
            rasterizerWith(cache = cache).rasterize(
                document = issueDocument(),
                size = PixelSize(width = SIZE.width, height = SIZE.height),
                assetResolver = resolver,
                fontResolver = fonts,
                onIssue = { issues += it },
            )
        }

        assertEquals(expected = LOAD_THEN_PIPELINE, actual = issues.map { it.message })
        assertEquals(expected = listOf("get", "put"), actual = cache.calls)
        assertFalse(
            actual =
                cache.stores
                    .single()
                    .projection.dependsOnFonts,
            message = "no nested svg was rasterized",
        )
        assertSame(
            expected = fonts,
            actual =
                cache.stores
                    .single()
                    .projection.fontResolver
                    ?.value,
        )
    }

    @Test
    fun `a rasterize hit reports the kept issues and stores nothing`() {
        val kept = SvgIssue(severity = Severity.Warning, message = "kept", source = null)
        val cache = RecordingCache(cached = KeptProjection(tree = emptyList(), issues = listOf(element = kept)))
        val issues = mutableListOf<SvgIssue>()
        val resolver = MapResolver(payloads = mapOf(pair = GARBAGE to "not an image".encodeToByteArray()))

        runBlocking {
            rasterizerWith(
                cache = cache,
            ).rasterize(
                document = issueDocument(),
                size =
                    PixelSize(
                        width = SIZE.width,
                        height = SIZE.height,
                    ),
                assetResolver = resolver,
                onIssue = {
                    issues +=
                        it
                },
            )
        }

        assertEquals(expected = listOf(element = kept), actual = issues)
        assertEquals(expected = listOf(element = "get"), actual = cache.calls)
        assertEquals(expected = emptyList(), actual = resolver.fetched, message = "a hit loads nothing")
    }

    @Test
    fun `a rasterize miss with a nested svg stores the outer tree only, as font-dependent`() {
        val cache = RecordingCache(cached = null)
        val resolver = MapResolver(payloads = mapOf(pair = NESTED_HREF to NESTED_SVG.encodeToByteArray()))
        val doc = imageDocument(href = NESTED_HREF)

        runBlocking {
            rasterizerWith(
                cache = cache,
            ).rasterize(
                document = doc,
                size = PixelSize(width = SIZE.width, height = SIZE.height),
                assetResolver = resolver,
            )
        }

        assertEquals(expected = listOf("get", "put"), actual = cache.calls)
        val stored = cache.stores.single()
        assertSame(expected = doc, actual = stored.key.document)
        assertTrue(actual = stored.projection.dependsOnFonts, message = "the outer load rasterized a nested svg")
    }

    @Test
    fun `a rasterize decoder override bypasses the svg-aware decoder and never depends on fonts`() {
        val cache = RecordingCache(cached = null)
        val issues = mutableListOf<SvgIssue>()
        val resolver = MapResolver(payloads = mapOf(pair = NESTED_HREF to NESTED_SVG.encodeToByteArray()))

        runBlocking {
            rasterizerWith(cache = cache).rasterize(
                document = imageDocument(href = NESTED_HREF),
                size = PixelSize(width = SIZE.width, height = SIZE.height),
                assetResolver = resolver,
                onIssue = { issues += it },
                imageDecoder = RefusingDecoder,
            )
        }

        assertEquals(
            expected =
                listOf(
                    "image href '$NESTED_HREF' resolved but did not decode; leaving unresolved",
                    "image not loaded; reserving bounds and painting nothing",
                ),
            actual = issues.map { it.message },
        )
        assertEquals(expected = listOf("get", "put"), actual = cache.calls)
        assertFalse(
            actual =
                cache.stores
                    .single()
                    .projection.dependsOnFonts,
        )
    }

    @Test
    fun `prepareSvg reports the same issues, never touches the cache and records the font dependency`() {
        val cache = RecordingCache(cached = null)
        val issues = mutableListOf<SvgIssue>()
        val rasterizer = rasterizerWith(cache = cache)
        val plain = issueDocument()
        val nested = imageDocument(href = NESTED_HREF)
        val resolver =
            MapResolver(
                payloads =
                    mapOf(
                        GARBAGE to "not an image".encodeToByteArray(),
                        NESTED_HREF to NESTED_SVG.encodeToByteArray(),
                    ),
            )

        val plainPrepared =
            runBlocking {
                rasterizer.prepareSvg(document = plain, resolver = resolver, onIssue = {
                    issues +=
                        it
                })
            }
        val nestedPrepared = runBlocking { rasterizer.prepareSvg(document = nested, resolver = resolver) }

        assertEquals(expected = LOAD_THEN_PIPELINE, actual = issues.map { it.message })
        assertEquals(expected = emptyList(), actual = cache.calls)
        assertFalse(actual = plainPrepared.dependsOnFontResolver)
        assertTrue(actual = nestedPrepared.dependsOnFontResolver)
        assertSame(
            expected = plain,
            actual = plainPrepared.resolved,
            message = "a load that resolves no image keeps the document",
        )
        assertNotSame(
            illegal = nested,
            actual = nestedPrepared.resolved,
            message = "a load that resolves an image returns a copy",
        )
        assertSame(expected = nestedPrepared.resolved.root.viewBox, actual = nestedPrepared.viewBox)
        assertTrue(actual = plainPrepared.tree.isNotEmpty())
    }

    @Test
    fun `prepareSvgUnloaded reports pipeline issues only, keeps the document and never touches the cache`() {
        val cache = RecordingCache(cached = KeptProjection(tree = emptyList()))
        val issues = mutableListOf<SvgIssue>()
        val doc = issueDocument()

        val prepared = rasterizerWith(cache = cache).prepareSvgUnloaded(document = doc) { issues += it }

        assertEquals(expected = LOAD_THEN_PIPELINE.drop(n = LOAD_ISSUES), actual = issues.map { it.message })
        assertEquals(expected = emptyList(), actual = cache.calls)
        assertSame(expected = doc, actual = prepared.resolved)
        assertSame(expected = doc.root.viewBox, actual = prepared.viewBox)
        assertFalse(actual = prepared.dependsOnFontResolver)
    }
}

/** One recorded [DocumentProjectionCache.put]. */
private class Store(
    val key: DocProjectionKey,
    val projection: KeptProjection,
)

/** A [DocumentProjectionCache] answering every lookup with [cached] and recording each call in order. */
private class RecordingCache(
    private val cached: KeptProjection?,
) : DocumentProjectionCache {
    override val misses: Int
        get() = 0

    val calls: MutableList<String> = mutableListOf()
    val stores: MutableList<Store> = mutableListOf()

    override fun resetMisses() {
        // no misses are counted by this fake
    }

    override fun get(
        key: DocProjectionKey,
        fontResolver: ProjectionToken?,
    ): KeptProjection? {
        calls += "get"
        return cached
    }

    override fun put(
        key: DocProjectionKey,
        projection: KeptProjection,
        drawn: SvgDocument,
    ) {
        calls += "put"
        stores += Store(key = key, projection = projection)
    }
}

/** Serves fixed payloads by href and records every href it is asked for. */
private class MapResolver(
    private val payloads: Map<String, ByteArray>,
) : AssetResolver {
    val fetched: MutableList<String> = mutableListOf()

    override suspend fun resolve(href: String): ByteArray? {
        fetched += href
        return payloads[href]
    }
}

/** Decoder that rejects every payload. */
private object RefusingDecoder : ImageDecoder {
    override suspend fun decode(bytes: ByteArray): DecodedImage? = null
}

private fun rasterizerWith(cache: DocumentProjectionCache): VektorRasterizer =
    VektorRasterizer(
        pipeline = ProjectAssembly.pipeline(),
        treeRenderer = ComposeCanvasRenderer(),
        projectionCache = cache,
    )

private fun parse(svg: String): SvgDocument = runBlocking { VektorParser.parse(xml = svg).doc }

/** Two images that fail to load and a dangling `<use>`: two load issues, three pipeline issues. */
private fun issueDocument(): SvgDocument =
    parse(
        svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 20 20">
              <image xlink:href="missing.png" width="4" height="4"/>
              <image xlink:href="$GARBAGE" x="5" width="4" height="4"/>
              <use xlink:href="#nowhere"/>
            </svg>
            """.trimIndent(),
    )

private fun imageDocument(href: String): SvgDocument =
    parse(
        svg =
            """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 20 20">""" +
                """<image xlink:href="$href" width="10" height="10"/></svg>""",
    )

private const val GARBAGE: String = "garbage.bin"
private const val NESTED_HREF: String = "nested.svg"
private const val NESTED_SVG: String =
    """<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><rect width="10" height="10" fill="red"/></svg>"""

private const val LOAD_ISSUES: Int = 2
private val LOAD_THEN_PIPELINE: List<String> =
    listOf(
        "image href 'missing.png' did not resolve; leaving unresolved",
        "image href '$GARBAGE' resolved but did not decode; leaving unresolved",
        "unresolved use href '#nowhere'; node dropped",
        "image not loaded; reserving bounds and painting nothing",
        "image not loaded; reserving bounds and painting nothing",
    )

private val SIZE: IntSize = IntSize(width = 20, height = 20)
