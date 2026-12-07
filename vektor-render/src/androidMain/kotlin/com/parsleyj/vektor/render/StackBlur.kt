package com.parsleyj.vektor.render

import kotlin.math.max
import kotlin.math.min

/**
 * CPU fallback Gaussian-approximation blur applied in-place to an ARGB-packed
 * [IntArray] of dimensions [width] × [height].
 *
 * Pure: only reads and writes [pixels]. All four ARGB channels are blurred
 * independently; boundary pixels use border-replicate clamping. [radius] 0 is a
 * no-op.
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
    stackBlurArgbHorizontal(pixels, width, height, radius)
    stackBlurArgbVertical(pixels, width, height, radius)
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

    // Prime the window: fill it with clamped reads from [−radius, radius).
    for (k in -radius until radius + 1) {
        val px = row[k.coerceIn(0, len - 1)]
        sumA += (px ushr 24) and 0xFF
        sumR += (px ushr 16) and 0xFF
        sumG += (px ushr 8) and 0xFF
        sumB += px and 0xFF
    }

    val out = IntArray(len)
    for (i in 0 until len) {
        out[i] =
            ((sumA / diameter) shl 24) or
            ((sumR / diameter) shl 16) or
            ((sumG / diameter) shl 8) or
            (sumB / diameter)

        // Advance the window: subtract the leaving pixel, add the entering pixel.
        val leavingIdx = max(0, i - radius)
        val leavingPx = row[leavingIdx]
        sumA -= (leavingPx ushr 24) and 0xFF
        sumR -= (leavingPx ushr 16) and 0xFF
        sumG -= (leavingPx ushr 8) and 0xFF
        sumB -= leavingPx and 0xFF

        val enteringIdx = min(len - 1, i + radius + 1)
        val enteringPx = row[enteringIdx]
        sumA += (enteringPx ushr 24) and 0xFF
        sumR += (enteringPx ushr 16) and 0xFF
        sumG += (enteringPx ushr 8) and 0xFF
        sumB += enteringPx and 0xFF
    }

    for (i in 0 until len) {
        row[i] = out[i]
    }
}
