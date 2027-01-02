package com.parsleyj.vektor.render.ssim

import kotlin.math.exp

/**
 * Structural Similarity Index (SSIM) between two single-channel luma images
 * laid out as row-major [FloatArray]s.
 *
 * Implements the Wang/Bovik/Sheikh/Simoncelli 2004 formulation with an 11×11
 * Gaussian window (σ=1.5), constants K1=0.01 and K2=0.03 over a dynamic
 * range L=1.0 (channels normalized 0..1). The local SSIM map is averaged
 * across all window centers whose 11×11 neighborhood fits inside the image.
 *
 * The theoretical SSIM range is [-1, 1]; for natural images it stays in
 * [0, 1] in practice. We return the result scaled to [0, 100] (100 =
 * pixelwise identical) and clamped to that range for downstream tooling
 * that expects positive percentage-like scores.
 *
 * @param lumaA luma channel of the first image (row-major).
 * @param lumaB luma channel of the second image (row-major, same size).
 * @param width image width in pixels.
 * @param height image height in pixels.
 * @return SSIM in `[0, 100]` (100 = identical).
 * @throws IllegalArgumentException if [lumaA] / [lumaB] do not match
 * `width * height`, or if [width] / [height] are smaller than the SSIM
 * window (11 pixels).
 */
internal fun ssim(
    lumaA: FloatArray,
    lumaB: FloatArray,
    width: Int,
    height: Int,
): Float {
    require(value = lumaA.size == width * height) {
        "lumaA size ${lumaA.size} != width*height ${width * height}"
    }
    require(value = lumaB.size == width * height) {
        "lumaB size ${lumaB.size} != width*height ${width * height}"
    }
    require(value = width >= WINDOW_SIZE && height >= WINDOW_SIZE) {
        "image dimensions ${width}x$height must be >= ${WINDOW_SIZE}x$WINDOW_SIZE"
    }

    val window = gaussianWindow
    var sumSsim = 0.0
    var count = 0

    for (cy in WINDOW_RADIUS until height - WINDOW_RADIUS) {
        for (cx in WINDOW_RADIUS until width - WINDOW_RADIUS) {
            var muX = 0f
            var muY = 0f
            forEachWindowPixel(
                cy = cy,
                cx = cx,
                width = width,
                window = window,
                lumaA = lumaA,
                lumaB = lumaB,
            ) { w, a, b ->
                muX += w * a
                muY += w * b
            }

            var sigmaX2 = 0f
            var sigmaY2 = 0f
            var sigmaXY = 0f
            forEachWindowPixel(
                cy = cy,
                cx = cx,
                width = width,
                window = window,
                lumaA = lumaA,
                lumaB = lumaB,
            ) { w, a, b ->
                val dx = a - muX
                val dy = b - muY
                sigmaX2 += w * dx * dx
                sigmaY2 += w * dy * dy
                sigmaXY += w * dx * dy
            }

            val numerator = (2f * muX * muY + C1) * (2f * sigmaXY + C2)
            val denominator = (muX * muX + muY * muY + C1) * (sigmaX2 + sigmaY2 + C2)
            sumSsim += (numerator / denominator).toDouble()
            count++
        }
    }

    val mean = (sumSsim / count).toFloat()
    return (mean * 100f).coerceIn(minimumValue = 0f, maximumValue = 100f)
}

/**
 * Visit every pixel of the 11×11 window centered at ([cy], [cx]),
 * invoking [body] with the Gaussian weight at that window position and
 * the corresponding luma samples from [lumaA] and [lumaB]. Both passes
 * over the window (μ accumulation and σ accumulation) share this walk.
 *
 * `inline` so the lambda call is a direct substitution at the use site —
 * no boxing of captured `Float` accumulators in the hot inner loop.
 */
private inline fun forEachWindowPixel(
    cy: Int,
    cx: Int,
    width: Int,
    window: FloatArray,
    lumaA: FloatArray,
    lumaB: FloatArray,
    body: (weight: Float, a: Float, b: Float) -> Unit,
) {
    for (wy in 0 until WINDOW_SIZE) {
        val rowOffset = (cy + wy - WINDOW_RADIUS) * width
        val winRowOffset = wy * WINDOW_SIZE
        for (wx in 0 until WINDOW_SIZE) {
            val pIdx = rowOffset + (cx + wx - WINDOW_RADIUS)
            body(window[winRowOffset + wx], lumaA[pIdx], lumaB[pIdx])
        }
    }
}

internal const val WINDOW_SIZE = 11
internal const val WINDOW_RADIUS = WINDOW_SIZE / 2
private const val SIGMA = 1.5f
private const val K1 = 0.01f
private const val K2 = 0.03f
private const val DYNAMIC_RANGE = 1.0f
private const val C1: Float = (K1 * DYNAMIC_RANGE) * (K1 * DYNAMIC_RANGE)
private const val C2: Float = (K2 * DYNAMIC_RANGE) * (K2 * DYNAMIC_RANGE)

private val gaussianWindow: FloatArray = buildGaussianWindow()

private fun buildGaussianWindow(): FloatArray {
    val window = FloatArray(size = WINDOW_SIZE * WINDOW_SIZE)
    var sum = 0f
    val twoSigmaSq = 2f * SIGMA * SIGMA
    for (y in 0 until WINDOW_SIZE) {
        val dy = (y - WINDOW_RADIUS).toFloat()
        for (x in 0 until WINDOW_SIZE) {
            val dx = (x - WINDOW_RADIUS).toFloat()
            val w = exp(x = -(dx * dx + dy * dy) / twoSigmaSq)
            window[y * WINDOW_SIZE + x] = w
            sum += w
        }
    }
    for (i in window.indices) {
        window[i] /= sum
    }
    return window
}
