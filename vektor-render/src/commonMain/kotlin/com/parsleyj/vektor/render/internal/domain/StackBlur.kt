package com.parsleyj.vektor.render.internal.domain

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** So many box blurs in a row come close to a Gaussian. */
private const val BOX_PASSES: Int = 3

/** Largest radius of a box, small enough to be added to an index. */
private const val MAX_BOX_RADIUS: Int = Int.MAX_VALUE / 2

/** Added before a positive value is cut to an integer, to round it. */
private const val ROUNDING: Double = 0.5

private val CHANNEL_SHIFTS: List<Int> = listOf(ARGB_ALPHA_SHIFT, ARGB_RED_SHIFT, ARGB_GREEN_SHIFT, 0)

/**
 * A box that averages a pixel with its [radius] neighbours on each side and with a part, [edgeWeight], of the next
 * ones: without that part only a few sigmas could be had, which are far apart where they are small.
 */
private class Box(
    val radius: Int,
    val edgeWeight: Double,
) {
    val size: Double = 2.0 * radius + 1 + 2 * edgeWeight
}

/**
 * Blurs the packed pixels of a picture of [width] × [height] in place, with a Gaussian of [sigmaX] and
 * [sigmaY] pixels: three box blurs in each direction. The four channels are blurred on their own, so they can
 * have any order but must be premultiplied. Pixels outside the picture count as those at its edge.
 *
 * The time depends on the size of the picture and not on the sigmas, which a file can make as large as it likes.
 */
internal fun gaussianBlur(
    pixels: IntArray,
    width: Int,
    height: Int,
    sigmaX: Float,
    sigmaY: Float,
) {
    val rowBox = boxFor(sigmaX)
    val row = IntArray(width)
    for (y in 0 until height) {
        pixels.copyInto(row, startIndex = y * width, endIndex = (y + 1) * width)
        repeat(BOX_PASSES) { blurRow(row, rowBox) }
        row.copyInto(pixels, destinationOffset = y * width)
    }
    val columnBox = boxFor(sigmaY)
    val column = IntArray(height)
    for (x in 0 until width) {
        for (y in 0 until height) {
            column[y] = pixels[y * width + x]
        }
        repeat(BOX_PASSES) { blurRow(column, columnBox) }
        for (y in 0 until height) {
            pixels[y * width + x] = column[y]
        }
    }
}

/**
 * The box that has the variance of a Gaussian of [sigma] after [BOX_PASSES] passes. A box of radius r and edge
 * weight w has the variance (r(r + 1)(2r + 1) / 3 + 2w(r + 1)²) / (2r + 1 + 2w); a third of sigma² is wanted.
 */
private fun boxFor(sigma: Float): Box {
    val total = sigma.toDouble() * sigma
    val radius = ((sqrt(2 * 2 * total + 1) - 1) / 2).toInt().coerceAtMost(MAX_BOX_RADIUS)
    val next = radius + 1.0
    val edgeWeight = (2.0 * radius + 1) * (total - radius * next) / (2 * (BOX_PASSES * next * next - total))
    return Box(radius, edgeWeight.coerceIn(0.0, 1.0))
}

/** One pass of [box] over the packed pixels of [row]. */
private fun blurRow(
    row: IntArray,
    box: Box,
) {
    val last = row.size - 1
    val out = IntArray(row.size)
    for (shift in CHANNEL_SHIFTS) {
        // The window around the first pixel. Where it reaches past the row it repeats the edge pixel:
        // those repeats are counted, not looped over.
        var sum = box.radius.toDouble() * row.channel(0, shift) + max(0, box.radius - last).toDouble() * row.channel(last, shift)
        for (i in 0..min(box.radius, last)) {
            sum += row.channel(i, shift)
        }
        for (i in 0..last) {
            val entering = row.channel(min(last, i + box.radius + 1), shift)
            val edges = row.channel(max(0, i - box.radius - 1), shift) + entering
            out[i] = out[i] or (((sum + box.edgeWeight * edges) / box.size + ROUNDING).toInt() shl shift)
            sum += entering - row.channel(max(0, i - box.radius), shift)
        }
    }
    out.copyInto(row)
}

private fun IntArray.channel(
    index: Int,
    shift: Int,
): Int = (this[index] ushr shift) and CHANNEL_MASK
