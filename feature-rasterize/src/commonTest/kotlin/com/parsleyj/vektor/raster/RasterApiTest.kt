package com.parsleyj.vektor.raster

import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.Density
import com.parsleyj.vektor.raster.FontData
import com.parsleyj.vektor.raster.FontWeight
import com.parsleyj.vektor.raster.ImageFormat
import com.parsleyj.vektor.raster.Insets
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.raster.rasterFontResolverOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RasterApiTest {
    @Test
    fun `pixel size packs width in the high half and height in the low half`() {
        val size = PixelSize(width = 0x12345678, height = 0x0ABCDEF0)
        assertEquals(expected = 0x12345678, actual = size.width)
        assertEquals(expected = 0x0ABCDEF0, actual = size.height)
        assertEquals(expected = (0x12345678L shl 32) or 0x0ABCDEF0L, actual = size.packed)
        assertEquals(expected = PixelSize.ZERO, actual = PixelSize(width = 0, height = 0))
    }

    @Test
    fun `density and argb color keep their packed value`() {
        assertEquals(expected = 2f, actual = Density(density = 2f).density)
        val color = ArgbColor(argb = 0x80123456.toInt())
        assertEquals(expected = 0x80123456.toInt(), actual = color.argb)
        assertEquals(expected = 0x80, actual = color.alpha)
        assertEquals(expected = 0x12, actual = color.red)
        assertEquals(expected = 0x34, actual = color.green)
        assertEquals(expected = 0x56, actual = color.blue)
        assertEquals(expected = ArgbColor.TRANSPARENT, actual = ArgbColor(argb = 0))
        assertEquals(expected = ArgbColor.BLACK, actual = ArgbColor(argb = 0xFF000000.toInt()))
        assertEquals(expected = ArgbColor.WHITE, actual = ArgbColor(argb = 0xFFFFFFFF.toInt()))
    }

    @Test
    fun `insets default to zero and carry pixel values`() {
        assertEquals(expected = Insets.ZERO, actual = Insets())
        val insets = Insets(left = 1f, top = 2f, right = 3f, bottom = 4f)
        assertEquals(expected = 1f, actual = insets.left)
        assertEquals(expected = 2f, actual = insets.top)
        assertEquals(expected = 3f, actual = insets.right)
        assertEquals(expected = 4f, actual = insets.bottom)
    }

    @Test
    fun `font data wraps a private copy of its bytes`() {
        val source = byteArrayOf(1, 2, 3)
        val font = FontData(identity = "face", data = source)
        source[0] = 9
        assertContentEquals(expected = byteArrayOf(1, 2, 3), actual = font.toByteArray())
        val copy = font.toByteArray()
        copy[1] = 9
        assertContentEquals(expected = byteArrayOf(1, 2, 3), actual = font.toByteArray())
        assertEquals(expected = 3, actual = font.size)
        assertEquals(expected = "face", actual = font.identity)
    }

    @Test
    fun `raster font resolver helper matches names ignoring case and surrounding spaces`() {
        val data = FontData(identity = "face", data = byteArrayOf(1))
        val resolver = rasterFontResolverOf(families = mapOf(pair = " Brand " to data))
        assertEquals(
            expected = data,
            actual = resolver.resolve(family = "brand", weight = FontWeight.NORMAL, style = FontStyle.NORMAL),
        )
        assertEquals(
            expected = null,
            actual = resolver.resolve(family = "other", weight = FontWeight.NORMAL, style = FontStyle.NORMAL),
        )
    }

    @Test
    fun `raster image exposes size pixels and immutable read copies`() =
        runTest {
            awaitSkiaRuntime()
            val red = ArgbColor(argb = 0xFFFF0000.toInt())
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 4 4"><rect x="2" y="2" width="2" height="2" fill="black"/></svg>""",
                    size = PixelSize(width = 4, height = 4),
                    background = red,
                )
            val image = result.bitmap
            assertEquals(expected = PixelSize(width = 4, height = 4), actual = image.size)
            assertEquals(expected = red, actual = image.pixelAt(x = 0, y = 0))
            assertEquals(expected = ArgbColor.BLACK, actual = image.pixelAt(x = 2, y = 2))

            val pixels = image.readPixels()
            assertEquals(expected = PixelSize(width = 4, height = 4), actual = pixels.size)
            assertEquals(expected = red, actual = pixels.pixelAt(x = 0, y = 0))
            val first = pixels.toIntArray()
            first[0] = 0
            assertEquals(expected = red, actual = pixels.pixelAt(x = 0, y = 0))
            assertNotEquals(illegal = 0, actual = image.readPixels().toIntArray()[0])

            assertFailsWith<IllegalArgumentException> { image.pixelAt(x = 4, y = 0) }
            assertFailsWith<IllegalArgumentException> { image.pixelAt(x = 0, y = -1) }

            val encoded = image.encode(format = ImageFormat.PNG)
            assertTrue(actual = encoded.size > 0)
            val bytes = encoded.toByteArray()
            assertTrue(actual = bytes.size == encoded.size)
            val copy = encoded.toByteArray()
            copy[0] = 0
            assertNotEquals(illegal = copy[0], actual = encoded.toByteArray()[0])
        }

    @Test
    fun `raster font resolver receives the requested weight and style`() =
        runTest {
            awaitSkiaRuntime()
            if (testTextMeasurer() == null) {
                return@runTest
            }
            val asked = mutableListOf<Triple<String, Int, FontStyle>>()
            val resolver =
                RasterFontResolver { family, weight, style ->
                    asked += Triple(first = family, second = weight.weight, third = style)
                    null
                }
            VektorRasterizer.rasterizeSvg(
                xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 20 20"><text x="1" y="12" font-family="Brand" font-weight="700" font-style="italic">A</text></svg>""",
                size = PixelSize(width = 20, height = 20),
                fontResolver = resolver,
            )
            assertTrue(
                actual = Triple(first = "Brand", second = 700, third = FontStyle.ITALIC) in asked,
                message = asked.toString(),
            )
        }

    @Test
    fun `rasterizeToPng returns the encoded bytes`() =
        runTest {
            awaitSkiaRuntime()
            val bytes =
                VektorRasterizer.rasterizeSvgTo(
                    xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 2 2"><rect width="2" height="2"/></svg>""",
                    size = PixelSize(width = 2, height = 2),
                    format = ImageFormat.PNG,
                )
            assertTrue(actual = bytes.size > 0)
            assertEquals(expected = 0x89.toByte(), actual = bytes[0])
        }
}
