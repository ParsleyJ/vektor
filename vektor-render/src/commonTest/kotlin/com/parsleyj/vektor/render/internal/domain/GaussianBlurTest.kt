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
            val across = IntArray(size = LINE)
            across.fill(element = WHITE, toIndex = LINE / 2)
            val down = across.copyOf()
            gaussianBlur(pixels = across, width = LINE, height = 1, sigmaX = sigma, sigmaY = 0f)
            gaussianBlur(pixels = down, width = 1, height = LINE, sigmaX = 0f, sigmaY = sigma)

            assertContentEquals(expected = across, actual = down)
            assertCoverage(line = across, to = LINE / 2, sigma = sigma)
        }
    }

    @Test
    fun `each channel is blurred on its own`() {
        val picture = IntArray(size = LINE)
        picture.fill(element = 0xf0804010.toInt(), toIndex = LINE / 2)
        gaussianBlur(pixels = picture, width = LINE, height = 1, sigmaX = 10f, sigmaY = 0f)

        assertEquals(expected = 0xf0804010.toInt(), actual = picture[LINE / 4], message = "inside")
        assertEquals(expected = 0, actual = picture[LINE - 1], message = "outside")
        val share = coverageLeftOf(distance = .5, sigma = 10f)
        val channels = mapOf(ARGB_ALPHA_SHIFT to 0xf0, ARGB_RED_SHIFT to 0x80, ARGB_GREEN_SHIFT to 0x40, 0 to 0x10)
        for (channel in channels) {
            val level = picture[LINE / 2 - 1] ushr channel.key and CHANNEL_MASK
            assertEquals(
                expected = channel.value * share,
                actual = level.toDouble(),
                absoluteTolerance = 1.0,
                message = "on the edge, shifted by ${channel.key}",
            )
        }
    }

    @Test
    fun `a sigma of any size counts as the largest one`() {
        val largest = IntArray(size = LINE) { WHITE }
        gaussianBlur(pixels = largest, width = LINE, height = 1, sigmaX = LARGEST_SIGMA, sigmaY = 0f)
        assertCoverage(line = largest, to = LINE, sigma = LARGEST_SIGMA)

        for (sigma in listOf(1_000_000f, Float.MAX_VALUE, Float.POSITIVE_INFINITY)) {
            val picture = IntArray(size = LINE) { WHITE }
            gaussianBlur(pixels = picture, width = LINE, height = 1, sigmaX = sigma, sigmaY = 0f)
            assertContentEquals(expected = largest, actual = picture, message = "sigma $sigma")
        }
    }

    @Test
    fun `a sigma that is no positive number changes nothing`() {
        val picture = IntArray(size = LINE) { it * 0x01010101 }
        for (sigma in listOf(Float.NaN, 0f, -1f)) {
            val blurred = picture.copyOf()
            gaussianBlur(pixels = blurred, width = LINE / 4, height = 4, sigmaX = sigma, sigmaY = sigma)
            assertContentEquals(expected = picture, actual = blurred, message = "sigma $sigma")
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
        val expected =
            CHANNEL_MASK *
                (
                    coverageLeftOf(distance = to - x - .5, sigma = sigma) -
                        coverageLeftOf(distance = -x - .5, sigma = sigma)
                )
        assertEquals(
            expected = expected,
            actual = (line[x] ushr ARGB_RED_SHIFT and CHANNEL_MASK).toDouble(),
            absoluteTolerance = 7.0,
            message = "sigma $sigma at $x",
        )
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
        sum += slice * exp(x = -position * position / (2.0 * sigma * sigma)) / (sigma * sqrt(x = 2 * PI))
        position += slice
    }
    return sum
}
