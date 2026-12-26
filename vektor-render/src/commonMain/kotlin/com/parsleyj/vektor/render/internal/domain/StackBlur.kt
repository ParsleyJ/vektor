package com.parsleyj.vektor.render.internal.domain

import kotlin.math.max
import kotlin.math.min

/**
 * Largest radius whose window sums fit an [Int]. A larger one is drawn as this one: the window is
 * then nearly all repeated edge pixels, and more of them no longer make a visible difference.
 */
private const val MAX_BLUR_RADIUS: Int = (Int.MAX_VALUE / CHANNEL_MASK - 1) / 2

/**
 * CPU fallback Gaussian-approximation blur applied in-place to an ARGB-packed
 * [IntArray] of dimensions [width] × [height].
 *
 * Pure: only reads and writes [pixels]. All four ARGB channels are blurred
 * independently; boundary pixels use border-replicate clamping. [radius] 0 is a
 * no-op. The time depends on the size of the layer and not on [radius], which a
 * file can make as large as it likes.
 *
 * **Gotcha:** a single [radius] is used for both axes — anisotropic blur is not
 * supported on this path. The call site collapses `radiusX`/`radiusY` to
 * `max(rx, ry)` before calling.
 */
internal fun stackBlurArgb(
    pixels: IntArray,
    width: Int,
    height: Int,
    radius: Int,
) {
    if (radius <= 0 || width <= 0 || height <= 0) {
        return
    }
    val boundedRadius = min(radius, MAX_BLUR_RADIUS)
    stackBlurArgbHorizontal(pixels, width, height, boundedRadius)
    stackBlurArgbVertical(pixels, width, height, boundedRadius)
}

private fun stackBlurArgbHorizontal(
    pixels: IntArray,
    width: Int,
    height: Int,
    radius: Int,
) {
    val diameter = 2 * radius + 1
    val rowBuf = IntArray(width)
    for (y in 0 until height) {
        val base = y * width
        for (i in 0 until width) {
            rowBuf[i] = pixels[base + i]
        }
        blurRow(rowBuf, width, radius, diameter)
        for (i in 0 until width) {
            pixels[base + i] = rowBuf[i]
        }
    }
}

private fun stackBlurArgbVertical(
    pixels: IntArray,
    width: Int,
    height: Int,
    radius: Int,
) {
    val diameter = 2 * radius + 1
    val colBuf = IntArray(height)
    for (x in 0 until width) {
        for (i in 0 until height) {
            colBuf[i] = pixels[i * width + x]
        }
        blurRow(colBuf, height, radius, diameter)
        for (i in 0 until height) {
            pixels[i * width + x] = colBuf[i]
        }
    }
}

/**
 * Single-pass stack box-blur on a packed ARGB row of length [len].
 *
 * Maintains a sliding window of [diameter] elements, clamping reads at
 * the edges. The four channels are summed independently, then divided by
 * [diameter] to produce the output pixel.
 */
private fun blurRow(
    row: IntArray,
    len: Int,
    radius: Int,
    diameter: Int,
) {
    // Sliding-window sums for each channel.
    var sumA = 0
    var sumR = 0
    var sumG = 0
    var sumB = 0

    // Prime the window [−radius, radius] around the first pixel. Where it reaches past the row
    // it repeats the edge pixel: those repeats are counted, not looped over.
    val lastInWindow = min(radius, len - 1)
    for (i in 0..lastInWindow) {
        var count = 1
        if (i == 0) {
            count += radius
        }
        if (i == len - 1) {
            count += radius - i
        }
        val px = row[i]
        sumA += count * ((px ushr ARGB_ALPHA_SHIFT) and CHANNEL_MASK)
        sumR += count * ((px ushr ARGB_RED_SHIFT) and CHANNEL_MASK)
        sumG += count * ((px ushr ARGB_GREEN_SHIFT) and CHANNEL_MASK)
        sumB += count * (px and CHANNEL_MASK)
    }

    val out = IntArray(len)
    for (i in 0 until len) {
        out[i] =
            ((sumA / diameter) shl ARGB_ALPHA_SHIFT) or
            ((sumR / diameter) shl ARGB_RED_SHIFT) or
            ((sumG / diameter) shl ARGB_GREEN_SHIFT) or
            (sumB / diameter)

        // Advance the window: subtract the leaving pixel, add the entering pixel.
        val leavingIdx = max(0, i - radius)
        val leavingPx = row[leavingIdx]
        sumA -= (leavingPx ushr ARGB_ALPHA_SHIFT) and CHANNEL_MASK
        sumR -= (leavingPx ushr ARGB_RED_SHIFT) and CHANNEL_MASK
        sumG -= (leavingPx ushr ARGB_GREEN_SHIFT) and CHANNEL_MASK
        sumB -= leavingPx and CHANNEL_MASK

        val enteringIdx = min(len - 1, i + radius + 1)
        val enteringPx = row[enteringIdx]
        sumA += (enteringPx ushr ARGB_ALPHA_SHIFT) and CHANNEL_MASK
        sumR += (enteringPx ushr ARGB_RED_SHIFT) and CHANNEL_MASK
        sumG += (enteringPx ushr ARGB_GREEN_SHIFT) and CHANNEL_MASK
        sumB += enteringPx and CHANNEL_MASK
    }

    for (i in 0 until len) {
        row[i] = out[i]
    }
}
