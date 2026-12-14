package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.model.SvgDocument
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

            assertNull(ResolveNestedSvg()(png, emptySet(), parser, rasterizer))
            assertNull(ResolveNestedSvg()(gzip, emptySet(), parser, rasterizer))
            assertNull(ResolveNestedSvg()("plain text".encodeToByteArray(), emptySet(), parser, rasterizer))
            assertEquals(emptyList(), parser.texts)
            assertEquals(emptyList(), rasterizer.sizes)
        }

    @Test
    fun `a payload already decoding up the chain decodes to null`() =
        runTest {
            val bytes = SIZED.encodeToByteArray()
            val parser = RecordingParser()

            assertNull(ResolveNestedSvg()(bytes, setOf(bytes.contentHashCode()), parser, RecordingRasterizer()))
            assertEquals(emptyList(), parser.texts)
        }

    @Test
    fun `a chain four payloads deep refuses while three deep still decodes`() =
        runTest {
            val bytes = SIZED.encodeToByteArray()
            val useCase = ResolveNestedSvg()
            val parser = RecordingParser()
            val rasterizer = RecordingRasterizer()

            assertNull(useCase(bytes, setOf(1, 2, 3, 4), parser, rasterizer))
            assertNotNull(useCase(bytes, setOf(1, 2, 3), parser, rasterizer))
        }

    @Test
    fun `unparseable markup decodes to null without rasterizing`() =
        runTest {
            val rasterizer = RecordingRasterizer()

            assertNull(ResolveNestedSvg()(SIZED.encodeToByteArray(), emptySet(), { NestedParse.Unparseable }, rasterizer))
            assertEquals(emptyList(), rasterizer.sizes)
        }

    @Test
    fun `a document without a viewBox rasterizes at its intrinsic size`() =
        runTest {
            val rasterizer = RecordingRasterizer()

            val decoded = ResolveNestedSvg()(SIZED.encodeToByteArray(), emptySet(), RecordingParser(), rasterizer)

            assertEquals(listOf(PixelSize(10, 20)), rasterizer.sizes)
            val image = assertNotNull(decoded)
            assertEquals(10, image.width)
            assertEquals(20, image.height)
            assertTrue(image.hasIntrinsicSize)
            assertSame(rasterizer.key, image.key)
        }

    @Test
    fun `a document with a viewBox rasterizes oversampled`() =
        runTest {
            val rasterizer = RecordingRasterizer()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10" width="10" height="10"/>"""

            val decoded = ResolveNestedSvg()(svg.encodeToByteArray(), emptySet(), RecordingParser(), rasterizer)

            assertEquals(listOf(PixelSize(25, 25)), rasterizer.sizes)
            assertEquals(10, assertNotNull(decoded).width)
        }

    @Test
    fun `percent width and height leave the image without an intrinsic size`() =
        runTest {
            val rasterizer = RecordingRasterizer()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 30 40" width="100%" height="50%"/>"""

            val decoded = ResolveNestedSvg()(svg.encodeToByteArray(), emptySet(), RecordingParser(), rasterizer)

            val image = assertNotNull(decoded)
            assertFalse(image.hasIntrinsicSize)
            assertEquals(30, image.width)
            assertEquals(40, image.height)
            assertEquals(listOf(PixelSize(75, 100)), rasterizer.sizes)
        }

    @Test
    fun `raster dimensions clamp to the hard cap and to one pixel`() =
        runTest {
            val rasterizer = RecordingRasterizer()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="5000" height="0.2"/>"""

            val decoded = ResolveNestedSvg()(svg.encodeToByteArray(), emptySet(), RecordingParser(), rasterizer)

            assertEquals(listOf(PixelSize(4096, 1)), rasterizer.sizes)
            assertEquals(5000, assertNotNull(decoded).width)
        }

    @Test
    fun `the rasterizer receives the chain grown by this payload`() =
        runTest {
            val rasterizer = RecordingRasterizer()
            val bytes = SIZED.encodeToByteArray()

            ResolveNestedSvg()(bytes, setOf(7), RecordingParser(), rasterizer)

            assertEquals(listOf(setOf(7, bytes.contentHashCode())), rasterizer.seens)
        }

    @Test
    fun `a cancelled rasterize propagates`() =
        runTest {
            val cancelling = NestedSvgRasterizer { _, _, _, _ -> throw CancellationException("cancelled") }

            assertFailsWith<CancellationException> {
                ResolveNestedSvg()(SIZED.encodeToByteArray(), emptySet(), RecordingParser(), cancelling)
            }
        }
}

/** Parses with the real parser and records every text it was asked for. */
private class RecordingParser : NestedSvgParser {
    val texts: MutableList<String> = mutableListOf()

    override suspend fun parse(text: String): NestedParse {
        texts += text
        val doc: SvgDocument = VektorParser.parse(text).doc
        return NestedParse.Parsed(doc)
    }
}

/** Records every size and recursion guard it was asked to rasterize at; answers with [key]. */
private class RecordingRasterizer : NestedSvgRasterizer {
    val key: ImageRef.Key = FakeKey()
    val sizes: MutableList<PixelSize> = mutableListOf()
    val seens: MutableList<Set<Int>> = mutableListOf()

    override suspend fun rasterize(
        doc: SvgDocument,
        width: Int,
        height: Int,
        seen: Set<Int>,
    ): ImageRef.Key {
        sizes += PixelSize(width, height)
        seens += seen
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
