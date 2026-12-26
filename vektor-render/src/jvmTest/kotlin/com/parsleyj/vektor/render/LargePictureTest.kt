package com.parsleyj.vektor.render

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.loadAssets
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.render.internal.outbound.BitmapKey
import kotlinx.coroutines.test.runTest
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame

class LargePictureTest {
    @Test
    fun `ordinary photo sizes and a long panorama stay whole`() =
        runTest {
            for (size in listOf(IntSize(4000, 3000), IntSize(4032, 3024), IntSize(4080, 3072), IntSize(12000, 1000))) {
                val decoded = DefaultImageDecoder.decode(blackPng(size.width, size.height)).let(::assertNotNull)
                val bitmap = assertIs<BitmapKey>(decoded.key).bitmap
                assertEquals(size, IntSize(decoded.width, decoded.height))
                assertEquals(size, IntSize(bitmap.width, bitmap.height))
            }
        }

    @Test
    fun `ten equal hrefs across images tiles and filters read and decode once and share a bitmap`() =
        runTest {
            val picture = """<image href="same.png" width="8" height="8"/>"""
            val doc =
                VektorParser
                    .parse(
                        """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 8 8">
                    <defs>
                        <pattern id="tile" width="8" height="8">$picture</pattern>
                        <filter id="effect"><feImage href="same.png"/></filter>
                    </defs>
                    ${picture.repeat(8)}
                </svg>""",
                    ).doc
            val bytes = blackPng(4000, 4000)
            assertEquals(2022, bytes.size)
            val reads = mutableListOf<String>()
            val decoder = CountingDecoder()
            val loaded =
                loadAssets(
                    doc,
                    AssetResolver { href ->
                        reads += href
                        bytes
                    },
                    decoder,
                )
            assertEquals(listOf("same.png"), reads)
            assertEquals(1, decoder.count)
            val keys = mutableListOf<ImageRef.Key>()
            loaded.walk { node ->
                when {
                    node is SvgImage -> {
                        keys += assertIs<ImageRef.Resolved>(node.href).key
                    }

                    node is SvgPattern -> {
                        keys += assertIs<ImageRef.Resolved>(assertIs<SvgImage>(node.tile.single()).href).key
                    }

                    node is SvgFilter -> {
                        keys +=
                            assertIs<ImageRef.Resolved>(assertIs<FilterPrimitive.Image>(node.primitives.single()).image).key
                    }
                }
            }
            assertEquals(10, keys.size)
            keys.forEach { assertSame(keys.first(), it) }
        }
}

private class CountingDecoder : ImageDecoder {
    var count = 0
        private set

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        count++
        return DefaultImageDecoder.decode(bytes)
    }
}

private fun blackPng(
    width: Int,
    height: Int,
): ByteArray {
    val image = BufferedImage(width, height, BufferedImage.TYPE_BYTE_BINARY)
    val bytes = ByteArrayOutputStream()
    ImageIO.write(image, "png", bytes)
    return bytes.toByteArray()
}
