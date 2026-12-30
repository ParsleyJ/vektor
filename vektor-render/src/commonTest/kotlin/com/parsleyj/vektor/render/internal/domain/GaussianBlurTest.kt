package com.parsleyj.vektor.render.internal.domain

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

private const val WHITE = 0xffffffff.toInt()
private const val LINE = 400
private const val LARGEST_SIGMA = 532f

class GaussianBlurTest {
    @Test
    fun `an edge gets the shape of a Gaussian of the given sigma and so does the edge of the picture`() {
        for (sigma in listOf(1f, 2f, 5.5f, 30f, 200f)) {
            val across = IntArray(LINE)
            across.fill(WHITE, toIndex = LINE / 2)
            val down = across.copyOf()
            gaussianBlur(across, LINE, 1, sigma, 0f)
            gaussianBlur(down, 1, LINE, 0f, sigma)

            assertContentEquals(across, down)
            assertCoverage(across, to = LINE / 2, sigma)
        }
    }

    @Test
    fun `each channel is blurred on its own`() {
        val picture = IntArray(LINE)
        picture.fill(0xf0804010.toInt(), toIndex = LINE / 2)
        gaussianBlur(picture, LINE, 1, 10f, 0f)

        assertEquals(0xf0804010.toInt(), picture[LINE / 4], "inside")
        assertEquals(0, picture[LINE - 1], "outside")
        val share = coverageLeftOf(.5, 10f)
        val channels = mapOf(ARGB_ALPHA_SHIFT to 0xf0, ARGB_RED_SHIFT to 0x80, ARGB_GREEN_SHIFT to 0x40, 0 to 0x10)
        for (channel in channels) {
            val level = picture[LINE / 2 - 1] ushr channel.key and CHANNEL_MASK
            assertEquals(channel.value * share, level.toDouble(), 1.0, "on the edge, shifted by ${channel.key}")
        }
    }

    @Test
    fun `a sigma of any size counts as the largest one`() {
        val largest = IntArray(LINE) { WHITE }
        gaussianBlur(largest, LINE, 1, LARGEST_SIGMA, 0f)
        assertCoverage(largest, to = LINE, LARGEST_SIGMA)

        for (sigma in listOf(1_000_000f, Float.MAX_VALUE, Float.POSITIVE_INFINITY)) {
            val picture = IntArray(LINE) { WHITE }
            gaussianBlur(picture, LINE, 1, sigma, 0f)
            assertContentEquals(largest, picture, "sigma $sigma")
        }
    }

    @Test
    fun `a sigma that is no positive number changes nothing`() {
        val picture = IntArray(LINE) { it * 0x01010101 }
        for (sigma in listOf(Float.NaN, 0f, -1f)) {
            val blurred = picture.copyOf()
            gaussianBlur(blurred, LINE / 4, 4, sigma, sigma)
            assertContentEquals(picture, blurred, "sigma $sigma")
        }
    }
}

/** Compares [line], white from its start until [to] before the blur, with a Gaussian of [sigma]. */
private fun assertCoverage(
    line: IntArray,
    to: Int,
    sigma: Float,
) {
    for (x in line.indices) {
        val expected = CHANNEL_MASK * (coverageLeftOf(to - x - .5, sigma) - coverageLeftOf(-x - .5, sigma))
        assertEquals(expected, (line[x] ushr ARGB_RED_SHIFT and CHANNEL_MASK).toDouble(), 7.0, "sigma $sigma at $x")
    }
}

/** The share of a Gaussian of [sigma] that lies below [distance], by adding up thin slices. */
private fun coverageLeftOf(
    distance: Double,
    sigma: Float,
): Double {
    val slice = sigma / 50.0
    var position = -6.0 * sigma
    var sum = 0.0
    while (position < distance) {
        sum += slice * exp(-position * position / (2.0 * sigma * sigma)) / (sigma * sqrt(2 * PI))
        position += slice
    }
    return sum
}
