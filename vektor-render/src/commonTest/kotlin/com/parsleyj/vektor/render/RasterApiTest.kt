package com.parsleyj.vektor.render

import com.parsleyj.vektor.ArgbColor
import com.parsleyj.vektor.Density
import com.parsleyj.vektor.FontData
import com.parsleyj.vektor.FontWeight
import com.parsleyj.vektor.ImageFormat
import com.parsleyj.vektor.Insets
import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.RasterFontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.rasterFontResolverOf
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
        assertEquals(0x12345678, size.width)
        assertEquals(0x0ABCDEF0, size.height)
        assertEquals((0x12345678L shl 32) or 0x0ABCDEF0L, size.packed)
        assertEquals(PixelSize.Zero, PixelSize(0, 0))
    }

    @Test
    fun `density and argb color keep their packed value`() {
        assertEquals(2f, Density(2f).density)
        val color = ArgbColor(0x80123456.toInt())
        assertEquals(0x80123456.toInt(), color.argb)
        assertEquals(0x80, color.alpha)
        assertEquals(0x12, color.red)
        assertEquals(0x34, color.green)
        assertEquals(0x56, color.blue)
        assertEquals(ArgbColor.Transparent, ArgbColor(0))
        assertEquals(ArgbColor.Black, ArgbColor(0xFF000000.toInt()))
        assertEquals(ArgbColor.White, ArgbColor(0xFFFFFFFF.toInt()))
    }

    @Test
    fun `insets default to zero and carry pixel values`() {
        assertEquals(Insets.Zero, Insets())
        val insets = Insets(left = 1f, top = 2f, right = 3f, bottom = 4f)
        assertEquals(1f, insets.left)
        assertEquals(2f, insets.top)
        assertEquals(3f, insets.right)
        assertEquals(4f, insets.bottom)
    }

    @Test
    fun `font data wraps a private copy of its bytes`() {
        val source = byteArrayOf(1, 2, 3)
        val font = FontData("face", source)
        source[0] = 9
        assertContentEquals(byteArrayOf(1, 2, 3), font.toByteArray())
        val copy = font.toByteArray()
        copy[1] = 9
        assertContentEquals(byteArrayOf(1, 2, 3), font.toByteArray())
        assertEquals(3, font.size)
        assertEquals("face", font.identity)
    }

    @Test
    fun `raster font resolver helper matches names ignoring case and surrounding spaces`() {
        val data = FontData("face", byteArrayOf(1))
        val resolver = rasterFontResolverOf(mapOf(" Brand " to data))
        assertEquals(data, resolver.resolve("brand", FontWeight.Normal, FontStyle.NORMAL))
        assertEquals(null, resolver.resolve("other", FontWeight.Normal, FontStyle.NORMAL))
    }

    @Test
    fun `raster image exposes size pixels and immutable read copies`() =
        runTest {
            awaitSkiaRuntime()
            val red = ArgbColor(0xFFFF0000.toInt())
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 4 4"><rect x="2" y="2" width="2" height="2" fill="black"/></svg>""",
                    size = PixelSize(4, 4),
                    background = red,
                )
            val image = result.bitmap
            assertEquals(PixelSize(4, 4), image.size)
            assertEquals(red, image.pixelAt(0, 0))
            assertEquals(ArgbColor.Black, image.pixelAt(2, 2))

            val pixels = image.readPixels()
            assertEquals(PixelSize(4, 4), pixels.size)
            assertEquals(red, pixels.pixelAt(0, 0))
            val first = pixels.toIntArray()
            first[0] = 0
            assertEquals(red, pixels.pixelAt(0, 0))
            assertNotEquals(0, image.readPixels().toIntArray()[0])

            assertFailsWith<IllegalArgumentException> { image.pixelAt(4, 0) }
            assertFailsWith<IllegalArgumentException> { image.pixelAt(0, -1) }

            val encoded = image.encode(ImageFormat.PNG)
            assertTrue(encoded.size > 0)
            val bytes = encoded.toByteArray()
            assertTrue(bytes.size == encoded.size)
            val copy = encoded.toByteArray()
            copy[0] = 0
            assertNotEquals(copy[0], encoded.toByteArray()[0])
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
                    asked += Triple(family, weight.weight, style)
                    null
                }
            VektorRasterizer.rasterizeSvg(
                xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 20 20"><text x="1" y="12" font-family="Brand" font-weight="700" font-style="italic">A</text></svg>""",
                size = PixelSize(20, 20),
                fontResolver = resolver,
            )
            assertTrue(Triple("Brand", 700, FontStyle.ITALIC) in asked, asked.toString())
        }

    @Test
    fun `rasterizeToPng returns the encoded bytes`() =
        runTest {
            awaitSkiaRuntime()
            val bytes =
                VektorRasterizer.rasterizeSvgTo(
                    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 2 2"><rect width="2" height="2"/></svg>""",
                    PixelSize(2, 2),
                    ImageFormat.PNG,
                )
            assertTrue(bytes.size > 0)
            assertEquals(0x89.toByte(), bytes[0])
        }
}
