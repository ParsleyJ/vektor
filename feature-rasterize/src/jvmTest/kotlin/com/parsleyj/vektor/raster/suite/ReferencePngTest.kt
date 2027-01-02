package com.parsleyj.vektor.raster.suite

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [loadPng] returns the colours a PNG stores, whatever its colour type.
 *
 * Each file in `test-resources/png-samples` holds five known colours in a row;
 * files with transparency repeat them in a second row at alpha 128.
 */
class ReferencePngTest {
    private val grey = listOf(0x000000, 0x404040, 0x7f7f7f, 0xc8c8c8, 0xffffff)
    private val rgb = listOf(0x00ff7f, 0x40c8c8, 0x7f7fff, 0xc84000, 0xff0040)

    @Test
    fun `grey samples retain their stored values`() {
        assertSamples(name = "grey", colours = grey, rowAlphas = listOf(element = 255))
    }

    @Test
    fun `grey with alpha retains its stored values`() {
        assertSamples(name = "grey-alpha", colours = grey, rowAlphas = listOf(255, 128))
    }

    @Test
    fun `a gamma chunk does not change the stored values`() {
        assertSamples(name = "grey-alpha-gamma", colours = grey, rowAlphas = listOf(255, 128))
    }

    @Test
    fun `RGB samples retain their stored values`() {
        assertSamples(name = "rgb", colours = rgb, rowAlphas = listOf(element = 255))
    }

    @Test
    fun `RGBA samples retain their stored values`() {
        assertSamples(name = "rgba", colours = rgb, rowAlphas = listOf(255, 128))
    }

    @Test
    fun `palette indices expand to the stored colours and transparency`() {
        assertSamples(name = "palette", colours = rgb, rowAlphas = listOf(255, 128))
    }

    private fun assertSamples(
        name: String,
        colours: List<Int>,
        rowAlphas: List<Int>,
    ) {
        val bitmap = loadPng(path = Path.of("test-resources/png-samples/$name.png"))
        assertEquals(expected = colours.size, actual = bitmap.width)
        assertEquals(expected = rowAlphas.size, actual = bitmap.height)
        val pixels = IntArray(size = bitmap.width * bitmap.height)
        bitmap.readPixels(buffer = pixels)
        val expected = rowAlphas.flatMap { alpha -> colours.map { (alpha shl 24) or it } }
        assertEquals(
            expected =
                expected.map {
                    it.toHexString()
                },
            actual = pixels.map { it.toHexString() },
            message = "$name ARGB",
        )
    }
}
