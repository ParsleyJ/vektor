package com.parsleyj.vektor.render.internal.domain

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals

private const val WIDTH = 9
private const val HEIGHT = 5
private const val WHITE = 0xffffffff.toInt()

class StackBlurTest {
    /** The loops end at the edges of the layer, but the picture is that of a loop over the whole window. */
    @Test
    fun `a radius below and beyond the layer gives the mean of the whole window`() {
        val source = IntArray(WIDTH * HEIGHT) { Random(it).nextInt() }
        for (radius in listOf(1, 2, HEIGHT - 1, HEIGHT, WIDTH - 1, WIDTH, WIDTH + 1, 40, 2_000)) {
            val blurred = source.copyOf()
            stackBlurArgb(blurred, WIDTH, HEIGHT, radius)
            assertContentEquals(blurredByDefinition(source, radius), blurred, "radius $radius")
        }
    }

    /** 4_210_752 is the first radius at which the window's channel sums exceed an Int. */
    @Test
    fun `a radius of any size ends and keeps the colours in range`() {
        val inner = IntArray(WIDTH * HEIGHT)
        inner[2 * WIDTH + 4] = WHITE
        for (radius in listOf(1_000_000, 4_210_752, Int.MAX_VALUE)) {
            val uniform = IntArray(WIDTH * HEIGHT) { WHITE }
            stackBlurArgb(uniform, WIDTH, HEIGHT, radius)
            assertContentEquals(IntArray(WIDTH * HEIGHT) { WHITE }, uniform, "one colour, radius $radius")

            val spread = inner.copyOf()
            stackBlurArgb(spread, WIDTH, HEIGHT, radius)
            assertContentEquals(IntArray(WIDTH * HEIGHT), spread, "dot in a clear layer, radius $radius")
        }
    }
}

private fun blurredByDefinition(
    source: IntArray,
    radius: Int,
): IntArray {
    val rows = source.toList().chunked(WIDTH).map { meanOfWindows(it, radius) }
    val columns = List(WIDTH) { x -> meanOfWindows(rows.map { it[x] }, radius) }
    return IntArray(source.size) { columns[it % WIDTH][it / WIDTH] }
}

private fun meanOfWindows(
    line: List<Int>,
    radius: Int,
): List<Int> =
    line.indices.map { center ->
        val window = (center - radius..center + radius).map { line[it.coerceIn(line.indices)] }
        listOf(ARGB_ALPHA_SHIFT, ARGB_RED_SHIFT, ARGB_GREEN_SHIFT, 0).fold(0) { argb, shift ->
            argb or ((window.sumOf { (it ushr shift) and CHANNEL_MASK } / window.size) shl shift)
        }
    }
