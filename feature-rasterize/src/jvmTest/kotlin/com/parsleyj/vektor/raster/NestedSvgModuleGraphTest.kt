package com.parsleyj.vektor.raster

import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.feature.rasterize.outbound.render.nestedSvgRasterizer
import com.parsleyj.vektor.shared.render.inbound.facade.EmbeddedPictureCount
import com.parsleyj.vektor.shared.render.inbound.facade.ResolveNestedSvg
import com.parsleyj.vektor.feature.rasterize.outbound.render.VektorNestedSvgParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Nested SVG resolution reaches each call's resolver and decoder.
 */
class NestedSvgModuleGraphTest {
    @Test
    fun `nested svg module binds one ResolveNestedSvg that reaches each call's own resolver and platform decoder`() =
        runTest {
            val rasterizer = VektorRasterizer()
            val first = SentinelResolver(sentinel = "first")
            val second = SentinelResolver(sentinel = "second")
            val firstPlatform = RecordingDecoder()
            val secondPlatform = RecordingDecoder()
            val firstResolve = ResolveNestedSvg()
            val secondResolve = ResolveNestedSvg()
            val parser = VektorNestedSvgParser { text -> VektorParser.parse(xml = text).doc }

            assertNotNull(
                actual =
                    secondResolve.resolve(
                        bytes = NESTED.encodeToByteArray(),
                        depth = 0,
                        parser = parser,
                        rasterizer =
                            nestedSvgRasterizer(
                                engine = rasterizer.engine,
                                platform = secondPlatform,
                                resolver = second,
                                fontLookup = null,
                                pictures = EmbeddedPictureCount(),
                            ),
                    ),
            )

            assertEquals(expected = emptyList(), actual = first.hrefs)
            assertEquals(expected = listOf(element = "file:a.png"), actual = second.hrefs)
            assertEquals(expected = emptyList(), actual = firstPlatform.payloads)
            assertEquals(expected = listOf(element = "second"), actual = secondPlatform.payloads)

            assertNotNull(
                actual =
                    firstResolve.resolve(
                        bytes = NESTED.encodeToByteArray(),
                        depth = 0,
                        parser = parser,
                        rasterizer =
                            nestedSvgRasterizer(
                                engine = rasterizer.engine,
                                platform = firstPlatform,
                                resolver = first,
                                fontLookup = null,
                                pictures = EmbeddedPictureCount(),
                            ),
                    ),
            )

            assertEquals(expected = listOf(element = "file:a.png"), actual = first.hrefs)
            assertEquals(expected = listOf(element = "file:a.png"), actual = second.hrefs)
            assertEquals(expected = listOf(element = "first"), actual = firstPlatform.payloads)
            assertEquals(expected = listOf(element = "second"), actual = secondPlatform.payloads)
        }
}

/** Records every href it is asked for and answers each with the bytes of [sentinel]. */
private class SentinelResolver(
    private val sentinel: String,
) : AssetResolver {
    val hrefs: MutableList<String> = mutableListOf()

    override suspend fun resolve(href: String): ByteArray {
        hrefs += href
        return sentinel.encodeToByteArray()
    }
}

/** Records every payload it is asked to decode, as text, and decodes none. */
private class RecordingDecoder : ImageDecoder {
    val payloads: MutableList<String> = mutableListOf()

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        payloads += bytes.decodeToString()
        return null
    }
}

private const val NESTED: String =
    """<svg xmlns="http://www.w3.org/2000/svg" width="4" height="4"><image href="file:a.png" width="1" height="1"/></svg>"""
