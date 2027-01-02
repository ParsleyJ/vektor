package com.parsleyj.vektor.render.internal.domain

import kotlin.math.min
import kotlin.math.sqrt

/** So many box blurs in a row come close to a Gaussian. */
private const val BOX_PASSES: Int = 3

/** Largest sigma, in pixels, that is drawn as asked. A larger one counts as this one, as in Skia. */
internal const val MAX_BLUR_SIGMA: Float = 532f

/** So many columns are read and written together: pixels side by side share a cache line, those of one column don't. */
private const val COLUMNS_TOGETHER: Int = 16

/** Bits of a channel below its whole levels, kept from one pass to the next. */
private const val FRACTION_BITS: Int = 4

/** The weights of a box are whole numbers that add up to at most `1 shl WEIGHT_BITS`; a channel times that fits 32 bits. */
private const val WEIGHT_BITS: Int = 20

/** A pixel in a [Long] has four channels of 16 bits. A half level is added to each before its fraction is cut. */
private const val CHANNEL_BITS: Int = 16
private const val WHOLE_LEVELS: Long = 0x00FF_00FF_00FF_00FFL
private const val HALF_LEVELS: Long = 0x0008_0008_0008_0008L

/** The sums take two channels at a time, every other one, and so have 32 bits for each. */
private const val TWO_CHANNELS: Long = 0x0000_FFFF_0000_FFFFL
private const val TWO_RESULTS: Long = 0x0000_0FFF_0000_0FFFL
private const val TWO_HALVES: Long = 0x0008_0000_0008_0000L

private const val UNSIGNED_INT: Long = 0xFFFF_FFFFL
private const val FIRST_PAIR: Int = 0xFFFF

/**
 * Blurs the packed pixels of a picture of [width] × [height] in place, with a Gaussian of [sigmaX] and
 * [sigmaY] pixels: three box blurs in each direction. The four channels are blurred on their own, so they can
 * have any order but must be premultiplied. Pixels outside the picture are transparent, so its edges fade.
 *
 * A sigma that is zero, negative or not a number leaves its direction alone. The time grows with the size of the
 * picture. A sigma adds about four times itself to each line, up to that of [MAX_BLUR_SIGMA].
 */
internal fun gaussianBlur(
    pixels: IntArray,
    width: Int,
    height: Int,
    sigmaX: Float,
    sigmaY: Float,
) {
    if (sigmaX > 0f) {
        val rows = LineBlur(length = width, sigma = sigmaX)
        for (y in 0 until height) {
            rows.blur(pixels = pixels, start = y * width)
        }
    }
    if (sigmaY > 0f) {
        blurColumns(pixels = pixels, width = width, height = height, lines = LineBlur(length = height, sigma = sigmaY))
    }
}

/** How many pixels away from a pixel [gaussianBlur] still spreads it. */
internal fun blurReach(sigma: Float): Int =
    if (sigma > 0f) {
        BOX_PASSES * (boxFor(sigma = sigma).radius + 1)
    } else {
        0
    }

private fun blurColumns(
    pixels: IntArray,
    width: Int,
    height: Int,
    lines: LineBlur,
) {
    val columns = IntArray(size = COLUMNS_TOGETHER * height)
    for (left in 0 until width step COLUMNS_TOGETHER) {
        val count = min(a = COLUMNS_TOGETHER, b = width - left)
        for (y in 0 until height) {
            for (i in 0 until count) {
                columns[i * height + y] = pixels[y * width + left + i]
            }
        }
        for (i in 0 until count) {
            lines.blur(pixels = columns, start = i * height)
        }
        for (y in 0 until height) {
            for (i in 0 until count) {
                pixels[y * width + left + i] = columns[i * height + y]
            }
        }
    }
}

/**
 * A box that averages a pixel with its [radius] neighbours on each side and with a part of the next ones: without
 * that part only a few sigmas could be had, which are far apart where they are small. [inner] is the weight of a
 * pixel, [edge] that of the two outermost ones.
 */
private class Box(
    val radius: Int,
    val inner: Long,
    val edge: Long,
)

/**
 * The box that has the variance of a Gaussian of [sigma] after [BOX_PASSES] passes. A box of radius r and edge
 * weight w has the variance (r(r + 1)(2r + 1) / 3 + 2w(r + 1)²) / (2r + 1 + 2w); a third of sigma² is wanted.
 */
private fun boxFor(sigma: Float): Box {
    val limited = min(a = sigma, b = MAX_BLUR_SIGMA).toDouble()
    val total = limited * limited
    val radius = ((sqrt(x = 2 * 2 * total + 1) - 1) / 2).toInt()
    val pixels = 2 * radius + 1
    val next = radius + 1.0
    val edgeWeight = pixels * (total - radius * next) / (2 * (BOX_PASSES * next * next - total))
    val sum = 1L shl WEIGHT_BITS
    val inner = (sum / (pixels + 2 * edgeWeight.coerceIn(minimumValue = 0.0, maximumValue = 1.0))).toLong()
    return Box(radius = radius, inner = inner, edge = (sum - pixels * inner) / 2)
}

/** Blurs lines of [length] pixels. */
private class LineBlur(
    private val length: Int,
    sigma: Float,
) {
    private val box: Box = boxFor(sigma = sigma)
    private val reach: Int = box.radius + 1

    /** Each line has clear pixels around it: what one pass puts past its ends comes back with the next one. */
    private val first: Int = 2 * reach
    private val line = LongArray(size = length + 2 * first)
    private val other = LongArray(size = line.size)

    fun blur(
        pixels: IntArray,
        start: Int,
    ) {
        line.fill(element = 0L)
        for (i in 0 until length) {
            line[first + i] = unpack(pixel = pixels[start + i])
        }
        average(from = line, to = other, start = reach, end = line.size - reach)
        average(from = other, to = line, start = reach, end = line.size - reach)
        average(from = line, to = other, start = first, end = first + length)
        for (i in 0 until length) {
            pixels[start + i] = pack(channels = other[first + i])
        }
    }

    /** One pass of [box], for the pixels of [to] from [start] until [end]. */
    private fun average(
        from: LongArray,
        to: LongArray,
        start: Int,
        end: Int,
    ) {
        val radius = box.radius
        val inner = box.inner
        val edge = box.edge
        var even = 0L
        var odd = 0L
        for (i in start - radius..start + radius) {
            even += from[i] and TWO_CHANNELS
            odd += from[i] ushr CHANNEL_BITS and TWO_CHANNELS
        }
        var evenBefore = from[start - radius - 1] and TWO_CHANNELS
        var oddBefore = from[start - radius - 1] ushr CHANNEL_BITS and TWO_CHANNELS
        for (i in start until end) {
            val entering = from[i + radius + 1]
            val leaving = from[i - radius]
            val evenEntering = entering and TWO_CHANNELS
            val oddEntering = entering ushr CHANNEL_BITS and TWO_CHANNELS
            val evenResult = even * inner + (evenBefore + evenEntering) * edge + TWO_HALVES
            val oddResult = odd * inner + (oddBefore + oddEntering) * edge + TWO_HALVES
            to[i] =
                (evenResult ushr WEIGHT_BITS and TWO_RESULTS) or
                ((oddResult ushr WEIGHT_BITS and TWO_RESULTS) shl CHANNEL_BITS)
            evenBefore = leaving and TWO_CHANNELS
            oddBefore = leaving ushr CHANNEL_BITS and TWO_CHANNELS
            even += evenEntering - evenBefore
            odd += oddEntering - oddBefore
        }
    }
}

/** The four bytes of [pixel], each in [CHANNEL_BITS] bits with a fraction of [FRACTION_BITS]. */
private fun unpack(pixel: Int): Long {
    val bytes = pixel.toLong() and UNSIGNED_INT
    val pairs = (bytes or (bytes shl CHANNEL_BITS)) and TWO_CHANNELS
    return ((pairs or (pairs shl Byte.SIZE_BITS)) and WHOLE_LEVELS) shl FRACTION_BITS
}

private fun pack(channels: Long): Int {
    val levels = ((channels + HALF_LEVELS) ushr FRACTION_BITS) and WHOLE_LEVELS
    val pairs = levels or (levels ushr Byte.SIZE_BITS)
    return ((pairs ushr Int.SIZE_BITS).toInt() shl CHANNEL_BITS) or (pairs.toInt() and FIRST_PAIR)
}
