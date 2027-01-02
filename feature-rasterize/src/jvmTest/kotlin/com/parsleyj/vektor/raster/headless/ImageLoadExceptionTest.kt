package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.prepareSvg
import com.parsleyj.vektor.raster.prepareSvgUnloaded

import com.parsleyj.vektor.raster.rasterizeSvgTo

import com.parsleyj.vektor.raster.rasterizeSvg

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.ImageFormat
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.infra.draw.assembly.DefaultImageDecoder
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.shared.render.inbound.facade.DocProjectionKey
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly
import com.parsleyj.vektor.raster.toRasterPixelMap
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import com.parsleyj.vektor.scene.ProjectionToken

/**
 * A resolver or a decoder that throws leaves its picture out of the drawing
 * with one warning, and the incomplete tree is not remembered: the next call
 * tries again.
 */
class ImageLoadExceptionTest {
    private val cache = RenderAssembly.inMemoryDocumentProjectionCache()
    private val rasterizer =
        VektorRasterizer(
            pipeline = ProjectAssembly.pipeline(),
            treeRenderer = ComposeCanvasRenderer(),
            projectionCache = cache,
        )

    @Test
    fun `every entry point draws the rest and warns once`() {
        val offline = AssetResolver { throw IOException("offline") }
        val doc = parsed(svg = PICTURE_AND_RECT)
        val entryPoints =
            mapOf<String, suspend (onIssue: (SvgIssue) -> Unit) -> Unit>(
                "rasterize" to
                    {
                        rasterizer.rasterize(
                            document = doc,
                            size = PixelSize(width = SIZE.width, height = SIZE.height),
                            assetResolver = offline,
                            onIssue = it,
                        )
                    },
                "rasterizeTo" to
                    {
                        rasterizer.rasterizeTo(
                            document = doc,
                            size = PixelSize(width = SIZE.width, height = SIZE.height),
                            format = ImageFormat.PNG,
                            assetResolver = offline,
                            onIssue = it,
                        )
                    },
                "rasterizeToPng" to
                    {
                        rasterizer.rasterizeToPng(
                            document = doc,
                            size = PixelSize(width = SIZE.width, height = SIZE.height),
                            assetResolver = offline,
                            onIssue = it,
                        )
                    },
                "rasterizeSvg" to
                    {
                        rasterizer.rasterizeSvg(
                            xml = PICTURE_AND_RECT,
                            size = PixelSize(width = SIZE.width, height = SIZE.height),
                            assetResolver = offline,
                            onIssue = it,
                        )
                    },
                "rasterizeSvgTo" to {
                    rasterizer.rasterizeSvgTo(
                        xml = PICTURE_AND_RECT,
                        size = PixelSize(width = SIZE.width, height = SIZE.height),
                        format = ImageFormat.PNG,
                        assetResolver = offline,
                        onIssue = it,
                    )
                },
                "prepareSvg" to { rasterizer.prepareSvg(document = doc, resolver = offline, onIssue = it) },
            )
        for (entryPoint in entryPoints) {
            val issues = mutableListOf<SvgIssue>()
            runBlocking { entryPoint.value { issues += it } }
            assertEquals(
                expected = listOf(element = OFFLINE_WARNING),
                actual = issues.unresolved(),
                message = entryPoint.key,
            )
        }
    }

    @Test
    fun `a failed picture is asked for again until it works and is then remembered`() {
        val resolver = FlakyResolver(failures = 2)
        val doc = parsed(svg = PICTURE_AND_RECT)

        repeat(times = 2) {
            assertPicture(
                doc = doc,
                resolver = resolver,
                expected = Color.White,
                warnings = listOf(element = OFFLINE_WARNING),
            )
        }
        assertPicture(doc = doc, resolver = resolver, expected = Color.Red, warnings = emptyList())
        assertPicture(doc = doc, resolver = resolver, expected = Color.Red, warnings = emptyList())
        assertEquals(expected = 3, actual = resolver.calls, message = "the complete drawing comes from the cache")
    }

    @Test
    fun `a failed picture inside an SVG picture warns and is asked for again`() {
        val resolver = FlakyResolver(failures = 1)
        val doc = parsed(svg = svgPicture(svg = PICTURE_AND_RECT))

        assertPicture(
            doc = doc,
            resolver = resolver,
            expected = Color.White,
            warnings = listOf(element = OFFLINE_WARNING),
        )
        assertPicture(doc = doc, resolver = resolver, expected = Color.Red, warnings = emptyList())
        assertPicture(doc = doc, resolver = resolver, expected = Color.Red, warnings = emptyList())
        assertEquals(expected = 2, actual = resolver.calls, message = "the complete drawing comes from the cache")
    }

    @Test
    fun `a failed picture two SVG pictures deep warns once and is asked for again`() {
        val resolver = FlakyResolver(failures = 1)
        val doc = parsed(svg = svgPicture(svg = svgPicture(svg = PICTURE_AND_RECT)))

        assertPicture(
            doc = doc,
            resolver = resolver,
            expected = Color.White,
            warnings = listOf(element = OFFLINE_WARNING),
        )
        assertPicture(doc = doc, resolver = resolver, expected = Color.Red, warnings = emptyList())
    }

    @Test
    fun `only the failed picture inside an SVG picture is reported`() {
        // The unknown paint server warns inside the nested document; such issues stay dropped.
        val nested = PICTURE_AND_RECT.replace(oldValue = "lime", newValue = "url(#missing) lime")
        val doc = parsed(svg = svgPicture(svg = nested))
        val issues = mutableListOf<SvgIssue>()
        runBlocking {
            rasterizer.rasterize(
                document = doc,
                size =
                    PixelSize(
                        width = SIZE.width,
                        height = SIZE.height,
                    ),
                assetResolver = FlakyResolver(failures = 1),
                onIssue = {
                    issues +=
                        it
                },
            )
        }
        assertEquals(expected = listOf(element = OFFLINE_WARNING), actual = issues.map { it.message })
    }

    @Test
    fun `a timeout inside the resolver leaves the picture out and is not remembered`() {
        val resolver = FlakyResolver(failures = 1) { withTimeout(timeMillis = 5) { awaitCancellation() } }
        val doc = parsed(svg = PICTURE_AND_RECT)

        assertPicture(
            doc = doc,
            resolver = resolver,
            expected = Color.White,
            warnings =
                listOf(
                    element = "image href 'logo.png' did not resolve (Timed out waiting for 5 ms); leaving unresolved",
                ),
        )
        assertPicture(doc = doc, resolver = resolver, expected = Color.Red, warnings = emptyList())
    }

    @Test
    fun `a timeout around the call ends it without a warning and stores nothing`() {
        val waiting = AssetResolver { awaitCancellation() }
        val doc = parsed(svg = PICTURE_AND_RECT)
        val issues = mutableListOf<SvgIssue>()
        assertFailsWith<TimeoutCancellationException> {
            runBlocking {
                withTimeout(timeMillis = 50) {
                    rasterizer.rasterize(
                        document = doc,
                        size =
                            PixelSize(
                                width = SIZE.width,
                                height = SIZE.height,
                            ),
                        assetResolver = waiting,
                        onIssue = {
                            issues +=
                                it
                        },
                    )
                }
            }
        }
        assertEquals(expected = emptyList(), actual = issues)
        assertNull(actual = cache.get(key = DocProjectionKey(document = doc, resolverToken = ProjectionToken(value = waiting), viewport = null)))
    }

    @Test
    fun `a decoder that throws is tried again until it works and the drawing is then remembered`() {
        val decoder = FlakyDecoder()
        val resolver = FlakyResolver(failures = 0)
        val doc = parsed(svg = PICTURE_AND_RECT)
        val issues = mutableListOf<SvgIssue>()

        runBlocking {
            repeat(times = 3) {
                rasterizer.rasterize(
                    document = doc,
                    size =
                        PixelSize(
                            width = SIZE.width,
                            height = SIZE.height,
                        ),
                    assetResolver = resolver,
                    imageDecoder = decoder,
                    onIssue = {
                        issues +=
                            it
                    },
                )
            }
        }
        assertEquals(
            expected =
                listOf(
                    element = "image href 'logo.png' resolved but did not decode (bad data); leaving unresolved",
                ),
            actual = issues.undecoded(),
        )
        assertEquals(expected = 2, actual = decoder.calls, message = "the complete drawing comes from the cache")
    }

    @Test
    fun `an SVG picture whose own drawing throws is left out and tried again`() {
        assertBrokenPictureLeftOut(doc = parsed(svg = PICTURE_AND_RECT))
    }

    @Test
    fun `an SVG picture whose drawing throws inside another SVG picture warns once and is tried again`() {
        assertBrokenPictureLeftOut(doc = parsed(svg = svgPicture(svg = PICTURE_AND_RECT)))
    }

    private fun assertBrokenPictureLeftOut(doc: SvgDocument) {
        val resolver = FlakyResolver(failures = 0, picture = BROKEN_SVG.encodeToByteArray())
        repeat(times = 2) {
            val result =
                runBlocking {
                    rasterizer.rasterize(
                        document = doc,
                        size = PixelSize(width = SIZE.width, height = SIZE.height),
                        background = ArgbColor.WHITE,
                        assetResolver = resolver,
                        fontResolver = BROKEN_FONTS,
                    )
                }
            val pixels = result.bitmap.toRasterPixelMap()
            assertEquals(expected = Color.White, actual = pixels[16, 32], message = "the picture, on the left")
            assertEquals(
                expected = Color.Green,
                actual = pixels[48, 32],
                message = "the rest of the drawing, on the right",
            )
            assertEquals(
                expected =
                    listOf(
                        element = "image href 'logo.png' resolved but did not decode (no font); leaving unresolved",
                    ),
                actual = result.issues.undecoded(),
            )
        }
        assertEquals(expected = 2, actual = resolver.calls, message = "the incomplete drawing is not remembered")
    }

    private fun assertPicture(
        doc: SvgDocument,
        resolver: AssetResolver,
        expected: Color,
        warnings: List<String>,
    ) {
        val live = mutableListOf<SvgIssue>()
        val result =
            runBlocking {
                rasterizer.rasterize(
                    document = doc,
                    size =
                        PixelSize(
                            width = SIZE.width,
                            height = SIZE.height,
                        ),
                    background = ArgbColor.WHITE,
                    assetResolver = resolver,
                    onIssue = {
                        live +=
                            it
                    },
                )
            }
        val pixels = result.bitmap.toRasterPixelMap()
        assertEquals(expected = expected, actual = pixels[16, 32], message = "the picture, on the left")
        assertEquals(expected = Color.Green, actual = pixels[48, 32], message = "the rest of the drawing, on the right")
        assertEquals(expected = warnings, actual = live.unresolved())
        assertEquals(expected = live, actual = result.issues)
    }
}

private val SIZE = IntSize(width = 64, height = 64)

private const val OFFLINE_WARNING = "image href 'logo.png' did not resolve (offline); leaving unresolved"

/** A picture on the left half, a green rectangle on the right half. */
private const val PICTURE_AND_RECT =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" width="64" height="64">""" +
        """<image href="logo.png" width="32" height="64" preserveAspectRatio="none"/>""" +
        """<rect x="32" width="32" height="64" fill="lime"/></svg>"""

/** Solid red 8×8 PNG. */
private const val RED_PNG =
    "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4z8CAFWEXHbQSACj/P8Fu7N9hAAAAAElFTkSuQmCC"

/** Red all over; its text needs a font from [BROKEN_FONTS], which ends the drawing. */
private const val BROKEN_SVG =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 8 8" width="8" height="8">""" +
        """<rect width="8" height="8" fill="red"/><text y="8" font-size="2" font-family="Brand">a</text></svg>"""

private val BROKEN_FONTS = RasterFontResolver { _, _, _ -> error(message = "no font") }

/** A document whose only content is [svg] as a full-size picture. */
private fun svgPicture(svg: String): String {
    val data = Base64.getEncoder().encodeToString(svg.encodeToByteArray())
    return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" width="64" height="64">""" +
        """<image href="data:image/svg+xml;base64,$data" width="64" height="64"/></svg>"""
}

private fun parsed(svg: String): SvgDocument = runBlocking { VektorParser.parse(xml = svg).doc }

private fun List<SvgIssue>.unresolved(): List<String> = map { it.message }.filter { "did not resolve" in it }

private fun List<SvgIssue>.undecoded(): List<String> = map { it.message }.filter { "did not decode" in it }

/** Throws on the first call, then decodes. */
private class FlakyDecoder : ImageDecoder {
    var calls: Int = 0
        private set

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        calls++
        check(value = calls > 1) { "bad data" }
        return DefaultImageDecoder.decode(bytes = bytes)
    }
}

/** Decodes `data:` hrefs; any other href fails with [failure] for the first [failures] calls, then is [picture]. */
private class FlakyResolver(
    private val failures: Int,
    private val picture: ByteArray = Base64.getDecoder().decode(RED_PNG),
    private val failure: suspend () -> Nothing = { throw IOException("offline") },
) : AssetResolver {
    var calls: Int = 0
        private set

    override suspend fun resolve(href: String): ByteArray {
        if (href.startsWith(prefix = "data:")) {
            return Base64.getDecoder().decode(href.substringAfter(delimiter = ','))
        }
        calls++
        if (calls <= failures) {
            failure()
        }
        return picture
    }
}
