package com.parsleyj.vektor.render.internal.domain

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

private const val WIDTH = 9
private const val HEIGHT = 5
private const val WHITE = 0xffffffff.toInt()
private const val LINE = 400

class StackBlurTest {
    @Test
    fun `an edge gets the shape of a Gaussian of the given sigma`() {
        for (sigma in listOf(1f, 2f, 5.5f, 30f)) {
            val across = IntArray(LINE)
            across.fill(WHITE, toIndex = LINE / 2)
            val down = across.copyOf()
            gaussianBlur(across, LINE, 1, sigma, 0f)
            gaussianBlur(down, 1, LINE, 0f, sigma)

            assertContentEquals(across, down)
            for (x in across.indices) {
                val expected = CHANNEL_MASK * coverageLeftOf(LINE / 2 - x - .5, sigma)
                assertEquals(expected, (across[x] ushr ARGB_RED_SHIFT and CHANNEL_MASK).toDouble(), 7.0, "sigma $sigma at $x")
            }
        }
    }

    @Test
    fun `a sigma of any size ends and keeps the colours in range`() {
        val inner = IntArray(WIDTH * HEIGHT)
        inner[2 * WIDTH + 4] = WHITE
        for (sigma in listOf(1_000_000f, 1e9f, Float.MAX_VALUE)) {
            val uniform = IntArray(WIDTH * HEIGHT) { WHITE }
            gaussianBlur(uniform, WIDTH, HEIGHT, sigma, sigma)
            assertContentEquals(IntArray(WIDTH * HEIGHT) { WHITE }, uniform, "one colour, sigma $sigma")

            val spread = inner.copyOf()
            gaussianBlur(spread, WIDTH, HEIGHT, sigma, sigma)
            assertContentEquals(IntArray(WIDTH * HEIGHT), spread, "dot in a clear layer, sigma $sigma")
        }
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
