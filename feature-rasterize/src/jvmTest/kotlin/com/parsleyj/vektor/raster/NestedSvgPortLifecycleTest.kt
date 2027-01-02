package com.parsleyj.vektor.raster

import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.feature.rasterize.outbound.render.svgAwareDecoder
import com.parsleyj.vektor.shared.render.inbound.facade.EmbeddedPictureCount
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * Lifecycle of the nested-SVG ports behind one SVG-aware decoder: an accepted
 * raster builds nothing, the first rejected payload builds the rasterizer
 * port, sibling SVGs reuse it, and each nested document decodes its own
 * children through a decoder guarded by its own branch: a self-reference is
 * read once per visit and refused, never followed.
 */
class NestedSvgPortLifecycleTest {
    @Test
    fun `sibling svgs share the parent port and start at the same depth`() {
        val reads = mutableListOf<String>()
        val resolver =
            AssetResolver { href ->
                reads += href
                NESTED[href]?.encodeToByteArray()
            }
        val rasterizer = VektorRasterizer.Default
        val parser = rasterizer.nestedParser
        val decoder =
            svgAwareDecoder(
                engine = rasterizer.engine,
                platform = RasterOnly,
                resolver = resolver,
                fontLookup = null,
                pictures = EmbeddedPictureCount(),
            )

        runBlocking {
            assertSame(expected = RasterOnly.image, actual = decoder.decode(bytes = RasterOnly.bytes))
            assertNull(actual = decoder.builtRasterizerPort)

            assertNotNull(actual = decoder.decode(bytes = NESTED.getValue(key = "a.svg").encodeToByteArray()))
            val port = decoder.builtRasterizerPort.let(block = ::assertNotNull)

            // b.svg nests a.svg: a depth shared with the first sibling would refuse it,
            // and no limit at all would follow a.svg's self-reference for ever.
            assertNotNull(actual = decoder.decode(bytes = SIBLING_B.encodeToByteArray()))
            assertSame(expected = port, actual = decoder.builtRasterizerPort)
        }

        val level = listOf("c.svg", "a.svg")
        assertEquals(
            expected =
                List(size = 4) {
                    level
                }.flatten() + "a.svg" + List(size = 3) { level }.flatten(),
            actual = reads,
        )
        assertSame(expected = parser, actual = rasterizer.nestedParser)
    }

    private object RasterOnly : ImageDecoder {
        val bytes: ByteArray = byteArrayOf(RASTER_MARKER)
        val image: DecodedImage = DecodedImage(width = 1, height = 1, key = RasterKey)

        override suspend fun decode(bytes: ByteArray): DecodedImage? =
            if (bytes.contentEquals(other = this.bytes)) {
                image
            } else {
                null
            }
    }

    private object RasterKey : ImageRef.CustomKey
}

private const val RASTER_MARKER: Byte = 7

private const val SIBLING_B: String =
    """<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><image width="10" height="10" href="a.svg"/></svg>"""

private val NESTED: Map<String, String> =
    mapOf(
        "a.svg" to
            """<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><image width="10" height="10" href="c.svg"/><image width="10" height="10" href="a.svg"/></svg>""",
        "c.svg" to
            """<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><rect width="10" height="10" fill="lime"/></svg>""",
    )
