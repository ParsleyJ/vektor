package com.parsleyj.vektor.raster

import com.parsleyj.vektor.infra.draw.assembly.warningImageDecoder

import com.parsleyj.vektor.infra.draw.assembly.DefaultImageDecoder

import com.parsleyj.vektor.infra.draw.assembly.DEFAULT_MAX_IMAGE_PIXELS

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.shared.render.assembly.loadAssets
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.infra.draw.assembly.BitmapKey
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
            assertNull(
                actual =
                    warningImageDecoder(
                        onIssue = issues::add,
                    ).decode(bytes = progressiveJpeg(claimedSide = 65_000)),
            )
            assertTrue(actual = issues.any { it.message.contains(other = DEFAULT_MAX_IMAGE_PIXELS.toString()) })
        }

    @Test
    fun `ordinary photo sizes and a long panorama stay whole`() =
        runTest {
            for (size in listOf(
                IntSize(width = 4000, height = 3000),
                IntSize(width = 4032, height = 3024),
                IntSize(width = 4080, height = 3072),
                IntSize(width = 12000, height = 1000),
            )) {
                val decoded =
                    DefaultImageDecoder
                        .decode(
                            bytes = blackPng(width = size.width, height = size.height),
                        ).let(block = ::assertNotNull)
                val bitmap = assertIs<BitmapKey>(value = decoded.key).bitmap
                assertEquals(expected = size, actual = IntSize(width = decoded.width, height = decoded.height))
                assertEquals(expected = size, actual = IntSize(width = bitmap.width, height = bitmap.height))
            }
        }

    @Test
    fun `a picture that claims more pixels than Skia can hold is refused before it is read`() =
        runTest {
            assertNull(actual = DefaultImageDecoder.decode(bytes = progressiveJpeg(claimedSide = 65_000)))
        }

    @Test
    fun `a large picture that is cut off shows the part that is there`() =
        runTest {
            for (format in listOf("jpg", "png")) {
                val whole = encoded(image = filled(width = 5000, height = 4000, color = AwtColor.RED), format = format)
                val decoded =
                    DefaultImageDecoder
                        .decode(
                            bytes = whole.copyOf(newSize = whole.size * 6 / 10),
                        ).let(block = ::assertNotNull)
                val pixels = assertIs<BitmapKey>(value = decoded.key).bitmap.toRasterPixelMap()
                assertTrue(actual = pixels[pixels.width / 2, pixels.height / 4].red > 0.9f, message = format)
            }
        }

    @Test
    fun `a picture that is cut off or damaged gives a warning in every size and format`() =
        runTest {
            for (format in listOf("jpg", "png", "gif")) {
                for (size in listOf(IntSize(width = 200, height = 100), IntSize(width = 5000, height = 4000))) {
                    val whole = encoded(image = noise(size = size), format = format)
                    val damaged =
                        whole.copyOf().also { bytes ->
                            bytes.fill(
                                element = 0x55,
                                fromIndex = bytes.size / 2,
                                toIndex =
                                    bytes.size / 2 + 16,
                            )
                        }
                    val name = "$format $size"

                    assertEquals(expected = 0, actual = partialWarnings(bytes = whole), message = name)
                    assertEquals(
                        expected = 1,
                        actual =
                            partialWarnings(
                                bytes =
                                    whole.copyOf(
                                        newSize =
                                            whole.size * 6 / 10,
                                    ),
                            ),
                        message = "$name cut off",
                    )
                    if (format == "png") {
                        assertEquals(expected = 1, actual = partialWarnings(bytes = damaged), message = "$name damaged")
                    }
                }
            }
        }

    @Test
    fun `thin lines of a large picture stay in its smaller copy`() =
        runTest {
            val lines = filled(width = 12_000, height = 6000, color = AwtColor.WHITE)
            for (x in 0 until lines.width step 40) {
                for (y in 0 until lines.height) {
                    lines.setRGB(x, y, AwtColor.BLACK.rgb)
                }
            }
            val decoded =
                DefaultImageDecoder
                    .decode(
                        bytes = encoded(image = lines, format = "png"),
                    ).let(block = ::assertNotNull)
            val pixels = assertIs<BitmapKey>(value = decoded.key).bitmap.toRasterPixelMap()
            val spacing = 40f * pixels.width / lines.width
            for (line in 1 until 100) {
                val x = (line * spacing).toInt()
                val darkest = (x - 1..x + 1).minOf { pixels[it, pixels.height / 2].red }
                assertTrue(actual = darkest < 0.95f, message = "line $line is gone")
            }
        }

    @Test
    fun `a colour profile counts in small and in large pictures`() =
        runTest {
            for (size in listOf(IntSize(width = 40, height = 30), IntSize(width = 5000, height = 4000))) {
                val decoded = DefaultImageDecoder.decode(bytes = displayP3Png(size = size)).let(block = ::assertNotNull)
                val pixel = assertIs<BitmapKey>(value = decoded.key).bitmap.toRasterPixelMap()[20, 20]
                assertEquals(expected = 0f, actual = pixel.red, absoluteTolerance = 0.02f, message = "$size")
                assertEquals(expected = 0.8f, actual = pixel.green, absoluteTolerance = 0.02f, message = "$size")
                assertEquals(expected = 0.03f, actual = pixel.blue, absoluteTolerance = 0.03f, message = "$size")
            }
        }

    @Test
    fun `ten equal hrefs across images tiles and filters read and decode once and share a bitmap`() =
        runTest {
            val picture = """<image href="same.png" width="8" height="8"/>"""
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 8 8">
                    <defs>
                        <pattern id="tile" width="8" height="8">$picture</pattern>
                        <filter id="effect"><feImage href="same.png"/></filter>
                    </defs>
                    ${picture.repeat(n = 8)}
                </svg>""",
                    ).doc
            val bytes = blackPng(width = 4000, height = 4000)
            assertEquals(expected = 2022, actual = bytes.size)
            val reads = mutableListOf<String>()
            val decoder = CountingDecoder()
            val loaded =
                loadAssets(
                    doc = doc,
                    resolver =
                        AssetResolver { href ->
                            reads += href
                            bytes
                        },
                    decoder = decoder,
                )
            assertEquals(expected = listOf(element = "same.png"), actual = reads)
            assertEquals(expected = 1, actual = decoder.count)
            val keys = mutableListOf<ImageRef.Key>()
            loaded.walk { node ->
                when {
                    node is SvgImage -> {
                        keys += assertIs<ImageRef.Resolved>(value = node.href).key
                    }

                    node is SvgPattern -> {
                        keys +=
                            assertIs<ImageRef.Resolved>(value = assertIs<SvgImage>(value = node.tile.single()).href).key
                    }

                    node is SvgFilter -> {
                        keys +=
                            assertIs<ImageRef.Resolved>(
                                value = assertIs<FilterPrimitive.Image>(value = node.primitives.single()).image,
                            ).key
                    }
                }
            }
            assertEquals(expected = 10, actual = keys.size)
            keys.forEach { assertSame(expected = keys.first(), actual = it) }
        }
}

private class CountingDecoder : ImageDecoder {
    var count = 0
        private set

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        count++
        return DefaultImageDecoder.decode(bytes = bytes)
    }
}

private fun blackPng(
    width: Int,
    height: Int,
): ByteArray = encoded(image = BufferedImage(width, height, BufferedImage.TYPE_BYTE_BINARY), format = "png")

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
    val image = filled(width = size.width, height = size.height, color = AwtColor.RED)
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
    assertNotNull(actual = warningImageDecoder { issues += it }.decode(bytes = bytes))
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
        writer.write(null, IIOImage(filled(width = 8, height = 8, color = AwtColor.RED), null, null), param)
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
    val info =
        ImageInfo(
            width = size.width,
            height = size.height,
            colorType = ColorType.RGBA_8888,
            alphaType = ColorAlphaType.OPAQUE,
            colorSpace = ColorSpace.displayP3,
        )
    val pixels = ByteArray(size = size.width * size.height * color.size) { color[it % color.size] }
    return Image.makeRaster(imageInfo = info, bytes = pixels, rowBytes = size.width * color.size).use { image ->
        checkNotNull(value = image.encodeToData(format = EncodedImageFormat.PNG)).use { it.bytes }
    }
}
