package com.parsleyj.vektor.raster

import com.parsleyj.vektor.document.style.FontStyle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RasterizeSvgApiTest {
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
