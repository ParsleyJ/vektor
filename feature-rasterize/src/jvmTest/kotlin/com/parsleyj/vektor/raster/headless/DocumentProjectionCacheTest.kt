package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.shared.render.inbound.facade.DocProjectionKey
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentProjectionCache
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly
import com.parsleyj.vektor.raster.toRasterPixelMap
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Integration tests for the document-keyed projection cache.
 *
 * Exercises the cache through [VektorRasterizer.rasterize] on a rasterizer
 * constructed with a spy [InMemoryDocumentProjectionCache] (ADR-0030). Runs headlessly
 * on the JVM/Skiko tier — no Compose runtime required.
 */
class DocumentProjectionCacheTest {
    // -------------------------------------------------------------------------
    // I1 — first-call miss
    //
    // Rasterize a document once with an explicitly-hoisted AssetResolver
    // instance. The cache must record exactly 1 miss (the first projection
    // computed from scratch).
    //
    // The resolver is explicit here; I8 covers the default one.
    // -------------------------------------------------------------------------

    @Test
    fun `I1 first rasterize call is a cache miss`() {
        val spyCache = RenderAssembly.inMemoryDocumentProjectionCache()
        val doc = simpleCircleDoc()
        // Hoist the resolver so it has a stable identity across calls.
        val resolver: AssetResolver = DataUriAssetResolver()

        with(receiver = rasterizerWith(cache = spyCache)) {
            runBlocking {
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    background = ArgbColor.WHITE,
                    assetResolver = resolver,
                )
            }
        }

        assertEquals(
            expected = 1,
            actual = spyCache.misses,
            message = "first rasterize call must be a cache miss (misses == 1)",
        )
    }

    // -------------------------------------------------------------------------
    // I2 — same-instance hit after warm-up
    //
    // Rasterize doc with resolver R; reset misses; rasterize same doc with
    // same resolver R → misses should be 0 (the second call hits the cache).
    // -------------------------------------------------------------------------

    @Test
    fun `I2 second rasterize of same doc and resolver is a cache hit`() {
        val spyCache = RenderAssembly.inMemoryDocumentProjectionCache()
        val doc = simpleCircleDoc()
        val resolver: AssetResolver = DataUriAssetResolver()

        with(receiver = rasterizerWith(cache = spyCache)) {
            runBlocking {
                // Warm up.
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    background = ArgbColor.WHITE,
                    assetResolver = resolver,
                )
            }
            spyCache.resetMisses()

            runBlocking {
                // Second call — same doc instance, same resolver.
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    background = ArgbColor.WHITE,
                    assetResolver = resolver,
                )
            }
        }

        assertEquals(
            expected = 0,
            actual = spyCache.misses,
            message = "second rasterize of the same doc+resolver must be a cache hit (misses == 0)",
        )
    }

    // -------------------------------------------------------------------------
    // I3 — multi-density hit (headline)
    //
    // The projection tree lives in viewBox space (density-independent). After
    // warm-up at density 1f, rasterize the SAME document instance at density
    // 2f and then at density 3f → both should be cache hits (misses == 0 each).
    //
    // Only the density axis varies; doc, resolver, size, and background are
    // identical across all three calls so that cache-key partitioning on
    // density is the only possible explanation for a hit.
    // -------------------------------------------------------------------------

    @Test
    fun `I3 rasterize at different densities reuses the cached projection`() {
        val spyCache = RenderAssembly.inMemoryDocumentProjectionCache()
        val doc = simpleCircleDoc()
        val resolver: AssetResolver = DataUriAssetResolver()

        with(receiver = rasterizerWith(cache = spyCache)) {
            runBlocking {
                // Warm up at density 1f.
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    density = com.parsleyj.vektor.raster.Density(density = 1f),
                    background = ArgbColor.WHITE,
                    assetResolver = resolver,
                )
            }

            spyCache.resetMisses()

            runBlocking {
                // Same document, same resolver — only density differs (2f).
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    density = com.parsleyj.vektor.raster.Density(density = 2f),
                    background = ArgbColor.WHITE,
                    assetResolver = resolver,
                )
            }

            val missesAt2f = spyCache.misses
            spyCache.resetMisses()

            runBlocking {
                // Same document, same resolver — only density differs (3f).
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    density = com.parsleyj.vektor.raster.Density(density = 3f),
                    background = ArgbColor.WHITE,
                    assetResolver = resolver,
                )
            }

            val missesAt3f = spyCache.misses

            assertEquals(
                expected = 0,
                actual = missesAt2f,
                message = "rasterize at density 2f should be a cache hit — tree is density-independent (viewBox space)",
            )
            assertEquals(
                expected = 0,
                actual = missesAt3f,
                message = "rasterize at density 3f should be a cache hit — tree is density-independent (viewBox space)",
            )
        }
    }

    // -------------------------------------------------------------------------
    // I4 — output-equivalence on hit (correctness net)
    //
    // Pixels produced by a cached-path rasterize must equal pixels produced by
    // a maxEntries=0 (always-compute) rasterize at the same size+density.
    // Guards against returning a stale or corrupt tree from the cache.
    //
    // Both branches use separate rasterizers so there is no
    // cross-contamination between the spy and the disabled-cache run.
    // -------------------------------------------------------------------------

    @Test
    fun `I4 cached rasterize produces pixel-identical output to always-compute rasterize`() {
        val doc = simpleCircleDoc()
        val resolver: AssetResolver = DataUriAssetResolver()

        // Cached path: warm up once, then rasterize again — second call hits cache.
        val spyCache = RenderAssembly.inMemoryDocumentProjectionCache()
        val cachedPixels =
            with(receiver = rasterizerWith(cache = spyCache)) {
                runBlocking {
                    rasterize(
                        document = doc,
                        size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                        background = ArgbColor.WHITE,
                        assetResolver = resolver,
                    )
                    // Second call: this is the "cached" rasterize in the green world.
                    rasterize(
                        document = doc,
                        size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                        background = ArgbColor.WHITE,
                        assetResolver = resolver,
                    )
                }.bitmap.toRasterPixelMap()
            }

        // Oracle path: maxEntries=0 always re-computes.
        val disabledCache = RenderAssembly.inMemoryDocumentProjectionCache(maxEntries = 0)
        val freshPixels =
            with(receiver = rasterizerWith(cache = disabledCache)) {
                runBlocking {
                    rasterize(
                        document = doc,
                        size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                        background = ArgbColor.WHITE,
                        assetResolver = resolver,
                    )
                }.bitmap.toRasterPixelMap()
            }

        // Sample a grid of pixels and assert they match within tolerance.
        var maxDelta = 0f
        for (x in 0 until DEFAULT_SIZE.width step 8) {
            for (y in 0 until DEFAULT_SIZE.height step 8) {
                val cached = cachedPixels[x, y]
                val fresh = freshPixels[x, y]
                maxDelta =
                    maxOf(
                        a = maxDelta,
                        kotlin.math.abs(x = cached.red - fresh.red),
                        kotlin.math.abs(x = cached.green - fresh.green),
                        kotlin.math.abs(x = cached.blue - fresh.blue),
                    )
            }
        }

        assertTrue(
            actual = maxDelta <= RenderTestSupport.DEFAULT_EPS,
            message =
                "cached rasterize output differs from always-compute output by $maxDelta " +
                    "(tolerance ${RenderTestSupport.DEFAULT_EPS}); " +
                    "the cache must return a correct, non-stale projection tree",
        )
    }

    // -------------------------------------------------------------------------
    // I5 — stale-guard: different resolver produces different output
    //
    // Rasterize a doc containing an <image> element with resolver A (solid-red
    // 8×8 PNG) then with resolver B (solid-blue 8×8 PNG). The second rasterize
    // must reflect resolver B's output — the resolverToken axis keeps A and B
    // in separate cache entries. The blue-pixel assertion also guards against
    // the resolver being ignored entirely.
    // -------------------------------------------------------------------------

    @Test
    fun `I5 rasterize with a different resolver reflects the new resolver output`() {
        // Document: one <image> element that fills the canvas.
        // The href is a plain custom scheme — the fixture resolvers intercept it.
        val imageHref = "fixture://color-block"
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    image(href = imageHref, x = 0f, y = 0f, width = 64f, height = 64f)
                }
            }

        // Resolver A: returns a solid-red 8×8 PNG for any href.
        val resolverA = RedBlockResolver
        // Resolver B: returns a solid-blue 8×8 PNG for any href.
        val resolverB = BlueBlockResolver

        val spyCache = RenderAssembly.inMemoryDocumentProjectionCache()

        // Warm-up with resolver A.
        with(receiver = rasterizerWith(cache = spyCache)) {
            runBlocking {
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    background = ArgbColor.WHITE,
                    assetResolver = resolverA,
                )
            }
        }

        // Rasterize again with resolver B — must reflect B, not A.
        val pixelsWithB =
            with(receiver = rasterizerWith(cache = spyCache)) {
                runBlocking {
                    rasterize(
                        document = doc,
                        size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                        background = ArgbColor.WHITE,
                        assetResolver = resolverB,
                    )
                }.bitmap.toRasterPixelMap()
            }

        val center = pixelsWithB[DEFAULT_SIZE.width / 2, DEFAULT_SIZE.height / 2]
        assertNotNull(actual = center, message = "pixel at center must be readable")

        // The output must reflect resolver B (blue), not resolver A (red).
        assertTrue(
            actual = center.blue > 0.5f,
            message =
                "center pixel must be predominantly blue (resolver B); " +
                    "got $center — stale projection from resolver A would be predominantly red. " +
                    "resolverToken distinguishes the two cache keys; " +
                    "if the implementation collapses them the wrong color shows",
        )
        assertTrue(
            actual = center.red < 0.5f,
            message =
                "center pixel must NOT be predominantly red (that would be resolver A's stale output); " +
                    "got $center",
        )
    }

    // I6 — the FontResolver matters only to trees whose load rasterized a
    // nested SVG. Without one, any resolver instance hits.
    @Test
    fun `I6 a new font resolver hits when no nested svg image was rasterized`() {
        val spyCache = RenderAssembly.inMemoryDocumentProjectionCache()
        val doc = simpleCircleDoc()
        val resolver: AssetResolver = DataUriAssetResolver()

        with(receiver = rasterizerWith(cache = spyCache)) {
            runBlocking {
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    assetResolver = resolver,
                    fontResolver =
                        RasterFontResolver {
                            _,
                            _,
                            _,
                            ->
                            null
                        },
                )
                spyCache.resetMisses()
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    assetResolver = resolver,
                    fontResolver =
                        RasterFontResolver {
                            _,
                            _,
                            _,
                            ->
                            null
                        },
                )
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    assetResolver = resolver,
                )
                assertEquals(
                    expected = 0,
                    actual = spyCache.misses,
                    message = "a document without nested svg images must ignore the font resolver",
                )
            }
        }
    }

    // I7 — a tree holding nested-SVG bitmaps hits only with the same resolver.
    @Test
    fun `I7 nested svg image tree hits with the same font resolver and misses with a new one`() {
        val spyCache = RenderAssembly.inMemoryDocumentProjectionCache()
        val doc = nestedSvgImageDoc()
        val resolver: AssetResolver = DataUriAssetResolver()
        val fontsA = RasterFontResolver { _, _, _ -> null }
        val fontsB = RasterFontResolver { _, _, _ -> null }

        with(receiver = rasterizerWith(cache = spyCache)) {
            runBlocking {
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    assetResolver = resolver,
                    fontResolver = fontsA,
                )
                spyCache.resetMisses()
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    assetResolver = resolver,
                    fontResolver = fontsA,
                )
                assertEquals(expected = 0, actual = spyCache.misses, message = "same font resolver instance must hit")
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    assetResolver = resolver,
                    fontResolver = fontsB,
                )
                assertEquals(expected = 1, actual = spyCache.misses, message = "a new font resolver instance must miss")
                spyCache.resetMisses()
                rasterize(
                    document = doc,
                    size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    assetResolver = resolver,
                )
                assertEquals(expected = 1, actual = spyCache.misses, message = "dropping the font resolver must miss")
            }
        }
    }

    // -------------------------------------------------------------------------
    // I8 — default resolver
    //
    // The default argument is a new DataUriAssetResolver on every call. All of
    // them load the same, so the second call must find the drawing of the first.
    // -------------------------------------------------------------------------

    @Test
    fun `I8 a second rasterize with default arguments is a cache hit`() {
        val spyCache = RenderAssembly.inMemoryDocumentProjectionCache()
        val doc = simpleCircleDoc()

        with(receiver = rasterizerWith(cache = spyCache)) {
            runBlocking {
                repeat(times = 2) {
                    rasterize(
                        document = doc,
                        size = PixelSize(width = DEFAULT_SIZE.width, height = DEFAULT_SIZE.height),
                    )
                }
            }
        }

        assertEquals(expected = 1, actual = spyCache.misses)
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (house rules: no local functions)
// ---------------------------------------------------------------------------

/** A default-wired rasterizer whose projection cache is [cache]. */
private fun rasterizerWith(cache: DocumentProjectionCache) =
    VektorRasterizer(
        pipeline = ProjectAssembly.pipeline(),
        treeRenderer = ComposeCanvasRenderer(),
        projectionCache = cache,
    )

/** Default canvas size for integration tests: 64×64. */
private val DEFAULT_SIZE = IntSize(width = 64, height = 64)

/**
 * A simple green-circle document for miss/hit counter tests.
 * No images, so the assetResolver content is irrelevant.
 */
private fun simpleCircleDoc() =
    Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
            circle(
                cx = 32f,
                cy = 32f,
                r = 16f,
                style = Style(fill = Paint.Solid(color = TestColors.GREEN)),
            )
        }
    }

/** A document whose only `<image>` is a nested SVG holding text. */
private fun nestedSvgImageDoc() =
    Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
            val inner =
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"64\" height=\"64\" viewBox=\"0 0 64 64\">" +
                    "<text x=\"2\" y=\"30\" font-size=\"20\">A</text></svg>"
            image(
                href =
                    "data:image/svg+xml;base64," +
                        java.util.Base64
                            .getEncoder()
                            .encodeToString(inner.encodeToByteArray()),
                width = 64f,
                height = 64f,
            )
        }
    }

/**
 * Solid-red 8×8 PNG encoded as a byte array.
 *
 * PNG structure: 8×8 RGB, all pixels `(255, 0, 0)`.
 * Generated with Python's `zlib`+`struct` offline and embedded literally
 * so the test has no IO dependency. Verified decodable by Skiko on JVM.
 */
private val RED_8X8_PNG: ByteArray by lazy {
    val b64 = "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4z8CAFWEXHbQSACj/P8Fu7N9hAAAAAElFTkSuQmCC"
    java.util.Base64
        .getDecoder()
        .decode(b64)
}

/**
 * Solid-blue 8×8 PNG encoded as a byte array.
 *
 * PNG structure: 8×8 RGB, all pixels `(0, 0, 255)`.
 * Generated with the same method as [RED_8X8_PNG].
 */
private val BLUE_8X8_PNG: ByteArray by lazy {
    val b64 = "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEElEQVR4nGNgYPiPAw0pCQCpcD/BFMrqcwAAAABJRU5ErkJggg=="
    java.util.Base64
        .getDecoder()
        .decode(b64)
}

/**
 * [AssetResolver] that returns a solid-red 8×8 PNG for every href.
 * Used as "resolver A" in the I5 stale-guard test.
 */
private object RedBlockResolver : AssetResolver {
    override suspend fun resolve(href: String): ByteArray = RED_8X8_PNG
}

/**
 * [AssetResolver] that returns a solid-blue 8×8 PNG for every href.
 * Used as "resolver B" in the I5 stale-guard test.
 */
private object BlueBlockResolver : AssetResolver {
    override suspend fun resolve(href: String): ByteArray = BLUE_8X8_PNG
}
