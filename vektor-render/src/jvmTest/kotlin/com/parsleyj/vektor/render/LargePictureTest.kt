package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.loadAssets
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.render.internal.outbound.BitmapKey
import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.impl.use
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import java.awt.Color as AwtColor

class LargePictureTest {
    @Test
    fun `default limit reports a picture that declares too many pixels`() =
        runTest {
            val issues = mutableListOf<SvgIssue>()
            assertNull(warningImageDecoder(issues::add).decode(progressiveJpeg(claimedSide = 65_000)))
            assertTrue(issues.any { it.message.contains(DEFAULT_MAX_IMAGE_PIXELS.toString()) })
        }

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
    fun `a picture that claims more pixels than Skia can hold is refused before it is read`() =
        runTest {
            assertNull(DefaultImageDecoder.decode(progressiveJpeg(claimedSide = 65_000)))
        }

    @Test
    fun `a large picture that is cut off shows the part that is there`() =
        runTest {
            for (format in listOf("jpg", "png")) {
                val whole = encoded(filled(5000, 4000, AwtColor.RED), format)
                val decoded = DefaultImageDecoder.decode(whole.copyOf(whole.size * 6 / 10)).let(::assertNotNull)
                val pixels = assertIs<BitmapKey>(decoded.key).bitmap.toRasterPixelMap()
                assertTrue(pixels[pixels.width / 2, pixels.height / 4].red > 0.9f, format)
            }
        }

    @Test
    fun `a picture that is cut off or damaged gives a warning in every size and format`() =
        runTest {
            for (format in listOf("jpg", "png", "gif")) {
                for (size in listOf(IntSize(200, 100), IntSize(5000, 4000))) {
                    val whole = encoded(noise(size), format)
                    val damaged = whole.copyOf().also { bytes -> bytes.fill(0x55, bytes.size / 2, bytes.size / 2 + 16) }
                    val name = "$format $size"

                    assertEquals(0, partialWarnings(whole), name)
                    assertEquals(1, partialWarnings(whole.copyOf(whole.size * 6 / 10)), "$name cut off")
                    if (format == "png") {
                        assertEquals(1, partialWarnings(damaged), "$name damaged")
                    }
                }
            }
        }

    @Test
    fun `thin lines of a large picture stay in its smaller copy`() =
        runTest {
            val lines = filled(12_000, 6000, AwtColor.WHITE)
            for (x in 0 until lines.width step 40) {
                for (y in 0 until lines.height) {
                    lines.setRGB(x, y, AwtColor.BLACK.rgb)
                }
            }
            val decoded = DefaultImageDecoder.decode(encoded(lines, "png")).let(::assertNotNull)
            val pixels = assertIs<BitmapKey>(decoded.key).bitmap.toRasterPixelMap()
            val spacing = 40f * pixels.width / lines.width
            for (line in 1 until 100) {
                val x = (line * spacing).toInt()
                val darkest = (x - 1..x + 1).minOf { pixels[it, pixels.height / 2].red }
                assertTrue(darkest < 0.95f, "line $line is gone")
            }
        }

    @Test
    fun `a colour profile counts in small and in large pictures`() =
        runTest {
            for (size in listOf(IntSize(40, 30), IntSize(5000, 4000))) {
                val decoded = DefaultImageDecoder.decode(displayP3Png(size)).let(::assertNotNull)
                val pixel = assertIs<BitmapKey>(decoded.key).bitmap.toRasterPixelMap()[20, 20]
                assertEquals(0f, pixel.red, 0.02f, "$size")
                assertEquals(0.8f, pixel.green, 0.02f, "$size")
                assertEquals(0.03f, pixel.blue, 0.03f, "$size")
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
): ByteArray = encoded(BufferedImage(width, height, BufferedImage.TYPE_BYTE_BINARY), "png")

private fun filled(
    width: Int,
    height: Int,
    color: AwtColor,
): BufferedImage {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val graphics = image.createGraphics()
    graphics.color = color
    graphics.fillRect(0, 0, width, height)
    graphics.dispose()
    return image
}

/** Stripes of many colours, so that every part of the encoded file matters. */
private fun noise(size: IntSize): BufferedImage {
    val image = filled(size.width, size.height, AwtColor.RED)
    for (x in 0 until size.width) {
        for (y in 0 until size.height) {
            image.setRGB(x, y, x * y * 31)
        }
    }
    return image
}

/** How many warnings about a file that is cut off or damaged [bytes] give. */
private suspend fun partialWarnings(bytes: ByteArray): Int {
    val issues = mutableListOf<SvgIssue>()
    assertNotNull(warningImageDecoder { issues += it }.decode(bytes))
    return issues.count { "cut off or damaged" in it.message }
}

private fun encoded(
    image: BufferedImage,
    format: String,
): ByteArray {
    val bytes = ByteArrayOutputStream()
    ImageIO.write(image, format, bytes)
    return bytes.toByteArray()
}

/** A progressive JPEG of a few hundred bytes whose header claims to be [claimedSide] pixels wide and high. */
private fun progressiveJpeg(claimedSide: Int): ByteArray {
    val writer = ImageIO.getImageWritersByFormatName("jpg").next()
    val bytes = ByteArrayOutputStream()
    ImageIO.createImageOutputStream(bytes).use { stream ->
        writer.output = stream
        val param = writer.defaultWriteParam
        param.progressiveMode = ImageWriteParam.MODE_DEFAULT
        writer.write(null, IIOImage(filled(8, 8, AwtColor.RED), null, null), param)
    }
    writer.dispose()
    val jpeg = bytes.toByteArray()
    val frame = jpeg.indices.first { jpeg[it] == 0xFF.toByte() && jpeg[it + 1] == 0xC2.toByte() }
    for (offset in listOf(5, 7)) {
        jpeg[frame + offset] = (claimedSide shr 8).toByte()
        jpeg[frame + offset + 1] = claimedSide.toByte()
    }
    return jpeg
}

/** The Display P3 colour (19, 200, 59), which is (0, 204, 8) in sRGB. */
private fun displayP3Png(size: IntSize): ByteArray {
    val color = byteArrayOf(19, 200.toByte(), 59, -1)
    val info = ImageInfo(size.width, size.height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE, ColorSpace.displayP3)
    val pixels = ByteArray(size.width * size.height * color.size) { color[it % color.size] }
    return Image.makeRaster(info, pixels, size.width * color.size).use { image ->
        checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { it.bytes }
    }
}
