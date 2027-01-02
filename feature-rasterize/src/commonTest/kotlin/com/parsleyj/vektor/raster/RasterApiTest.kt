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

}
