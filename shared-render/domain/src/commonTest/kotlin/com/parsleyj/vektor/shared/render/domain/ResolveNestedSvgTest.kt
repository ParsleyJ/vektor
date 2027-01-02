package com.parsleyj.vektor.shared.render.domain

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.shared.parse.assembly.SvgParseAssembly
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.model.SvgDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** [ResolveNestedSvg] over plain fake ports: no raster backend involved. */
class ResolveNestedSvgTest {
    @Test
    fun `a payload that is not svg decodes to null without parsing`() =
        runTest {
            val parser = RecordingParser()
            val rasterizer = RecordingRasterizer()
            val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D)
            val gzip = byteArrayOf(0x1F, 0x8B.toByte(), 0x08, 0x00, 0x00)

            assertNull(actual = ResolveNestedSvg()(bytes = png, depth = 0, parser = parser, rasterizer = rasterizer))
            assertNull(actual = ResolveNestedSvg()(bytes = gzip, depth = 0, parser = parser, rasterizer = rasterizer))
            assertNull(
                actual =
                    ResolveNestedSvg()(
                        bytes = "plain text".encodeToByteArray(),
                        depth = 0,
                        parser = parser,
                        rasterizer = rasterizer,
                    ),
            )
            assertEquals(expected = emptyList(), actual = parser.texts)
            assertEquals(expected = emptyList(), actual = rasterizer.sizes)
        }

    @Test
    fun `a chain four payloads deep refuses while three deep still decodes`() =
        runTest {
            val bytes = SIZED.encodeToByteArray()
            val useCase = ResolveNestedSvg()
            val parser = RecordingParser()
            val rasterizer = RecordingRasterizer()

            assertNull(actual = useCase(bytes = bytes, depth = 4, parser = parser, rasterizer = rasterizer))
            assertNotNull(actual = useCase(bytes = bytes, depth = 3, parser = parser, rasterizer = rasterizer))
        }

    @Test
    fun `unparseable markup decodes to null without rasterizing`() =
        runTest {
            val rasterizer = RecordingRasterizer()

            assertNull(
                actual =
                    ResolveNestedSvg()(bytes = SIZED.encodeToByteArray(), depth = 0, parser = {
                        NestedParse.Unparseable
                    }, rasterizer = rasterizer),
            )
            assertEquals(expected = emptyList(), actual = rasterizer.sizes)
        }

    @Test
    fun `a document without a viewBox rasterizes at its intrinsic size`() =
        runTest {
            val rasterizer = RecordingRasterizer()

            val decoded =
                ResolveNestedSvg()(
                    bytes = SIZED.encodeToByteArray(),
                    depth = 0,
                    parser = RecordingParser(),
                    rasterizer = rasterizer,
                )

            assertEquals(expected = listOf(element = PixelSize(width = 10, height = 20)), actual = rasterizer.sizes)
            val image = assertNotNull(actual = decoded)
            assertEquals(expected = 10, actual = image.width)
            assertEquals(expected = 20, actual = image.height)
            assertTrue(actual = image.hasIntrinsicSize)
            assertSame(expected = rasterizer.key, actual = image.key)
        }

    @Test
    fun `a document with a viewBox rasterizes oversampled`() =
        runTest {
            val rasterizer = RecordingRasterizer()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10" width="10" height="10"/>"""

            val decoded =
                ResolveNestedSvg()(
                    bytes = svg.encodeToByteArray(),
                    depth = 0,
                    parser = RecordingParser(),
                    rasterizer = rasterizer,
                )

            assertEquals(expected = listOf(element = PixelSize(width = 25, height = 25)), actual = rasterizer.sizes)
            assertEquals(expected = 10, actual = assertNotNull(actual = decoded).width)
        }

    @Test
    fun `percent width and height leave the image without an intrinsic size`() =
        runTest {
            val rasterizer = RecordingRasterizer()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 30 40" width="100%" height="50%"/>"""

            val decoded =
                ResolveNestedSvg()(
                    bytes = svg.encodeToByteArray(),
                    depth = 0,
                    parser = RecordingParser(),
                    rasterizer = rasterizer,
                )

            val image = assertNotNull(actual = decoded)
            assertFalse(actual = image.hasIntrinsicSize)
            assertEquals(expected = 30, actual = image.width)
            assertEquals(expected = 40, actual = image.height)
            assertEquals(expected = listOf(element = PixelSize(width = 75, height = 100)), actual = rasterizer.sizes)
        }

    @Test
    fun `raster dimensions clamp to the hard cap and to one pixel`() =
        runTest {
            val rasterizer = RecordingRasterizer()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="5000" height="0.2"/>"""

            val decoded =
                ResolveNestedSvg()(
                    bytes = svg.encodeToByteArray(),
                    depth = 0,
                    parser = RecordingParser(),
                    rasterizer = rasterizer,
                )

            assertEquals(expected = listOf(element = PixelSize(width = 4096, height = 1)), actual = rasterizer.sizes)
            assertEquals(expected = 5000, actual = assertNotNull(actual = decoded).width)
        }

    @Test
    fun `the rasterizer receives the depth of what is inside this payload`() =
        runTest {
            val rasterizer = RecordingRasterizer()

            ResolveNestedSvg()(
                bytes = SIZED.encodeToByteArray(),
                depth = 2,
                parser = RecordingParser(),
                rasterizer = rasterizer,
            )

            assertEquals(expected = listOf(element = 3), actual = rasterizer.depths)
        }

    @Test
    fun `a cancelled rasterize propagates`() =
        runTest {
            val cancelling = NestedSvgRasterizer { _, _, _, _ -> throw CancellationException("cancelled") }

            assertFailsWith<CancellationException> {
                ResolveNestedSvg()(
                    bytes = SIZED.encodeToByteArray(),
                    depth = 0,
                    parser = RecordingParser(),
                    rasterizer = cancelling,
                )
            }
        }
}

/** Parses with the real parser and records every text it was asked for. */
private class RecordingParser : NestedSvgParser {
    val texts: MutableList<String> = mutableListOf()

    override suspend fun parse(text: String): NestedParse {
        texts += text
        val doc: SvgDocument =
            SvgParseAssembly
                .parserFactory()
                .create(
                    xml = text,
                    strict = false,
                    unknown = UnknownPolicy.Drop,
                    css = CssPolicy.Inline,
                    systemLanguages = listOf(element = "en"),
                ).parse().doc
        return NestedParse.Parsed(doc = doc)
    }
}

/** Records every size and depth it was asked to rasterize at; answers with [key]. */
private class RecordingRasterizer : NestedSvgRasterizer {
    val key: ImageRef.Key = FakeKey()
    val sizes: MutableList<PixelSize> = mutableListOf()
    val depths: MutableList<Int> = mutableListOf()

    override suspend fun rasterize(
        doc: SvgDocument,
        width: Int,
        height: Int,
        depth: Int,
    ): ImageRef.Key {
        sizes += PixelSize(width = width, height = height)
        depths += depth
        return key
    }
}

private class FakeKey : ImageRef.CustomKey

/** The pixel size one rasterize call was asked for. */
private data class PixelSize(
    val width: Int,
    val height: Int,
)

private const val SIZED: String = """<svg xmlns="http://www.w3.org/2000/svg" width="10" height="20"/>"""
