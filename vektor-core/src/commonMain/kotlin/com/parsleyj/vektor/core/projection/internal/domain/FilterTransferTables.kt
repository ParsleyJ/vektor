package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.model.ColorMatrixType
import com.parsleyj.vektor.document.model.TransferFunction
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// Colour tables (split from FilterProjection.kt): the SVG 15.10
// feColorMatrix expansions and the SVG 15.11 feComponentTransfer LUTs
// consumed by primitiveToSpec.

// ---- SVG spec §15.10 coefficient tables for feColorMatrix hueRotate ----------
// Values taken verbatim from the SVG 1.1 spec §15.10 matrix formula.
// cell[row][col] = c0[col] + cos(θ)·c1[row][col] + sin(θ)·c2[row][col]

/** Luminance-constant offset, shared by all three RGB rows (from SVG §15.10). */
private val hueRotateC0 = floatArrayOf(0.213f, 0.715f, 0.072f)

/**
 * Cosine-scaled coefficients for the 3×3 RGB hue-rotation block (SVG §15.10).
 * Row R: [0.787, -0.715, -0.072]; Row G: [-0.213, 0.285, -0.072]; Row B: [-0.213, -0.715, 0.928].
 */
private val hueRotateC1 =
    arrayOf(
        floatArrayOf(0.787f, -0.715f, -0.072f),
        floatArrayOf(-0.213f, 0.285f, -0.072f),
        floatArrayOf(-0.213f, -0.715f, 0.928f),
    )

/**
 * Sine-scaled coefficients for the 3×3 RGB hue-rotation block (SVG §15.10).
 * Row R: [-0.213, -0.715, 0.928]; Row G: [0.143, 0.140, -0.283]; Row B: [-0.787, 0.715, 0.072].
 */
private val hueRotateC2 =
    arrayOf(
        floatArrayOf(-0.213f, -0.715f, 0.928f),
        floatArrayOf(0.143f, 0.140f, -0.283f),
        floatArrayOf(-0.787f, 0.715f, 0.072f),
    )

/**
 * Lower a [ColorMatrixType] to the expanded 20-float RGBA matrix carried by
 * [RenderEffectSpec.ColorMatrix], ready for direct renderer application.
 *
 * Output is always 20 elements, row-major (R/G/B/A output rows × R/G/B/A
 * input weights + bias column). Mapping:
 * - [ColorMatrixType.Matrix] — passed through unchanged (parser has already
 *   substituted identity for malformed `values`).
 * - [ColorMatrixType.Saturate] — expanded via the SVG spec §15.10 saturate
 *   formula; coefficients are the same luminance constants as [hueRotateC0].
 * - [ColorMatrixType.HueRotate] — expanded from [hueRotateC0]/[hueRotateC1]/
 *   [hueRotateC2] (values verbatim from SVG spec §15.10).
 * - [ColorMatrixType.LuminanceToAlpha] — the fixed matrix whose A row is
 *   [0.2125, 0.7154, 0.0721, 0, 0] (ITU-R BT.709 luma weights, SVG §15.10);
 *   RGB rows are all-zero.
 */
internal fun colorMatrixFor(type: ColorMatrixType): ImmutableList<Float> =
    when (type) {
        is ColorMatrixType.Matrix -> type.values
        is ColorMatrixType.Saturate -> saturateMatrix(s = type.s)
        is ColorMatrixType.HueRotate -> hueRotateMatrix(degrees = type.degrees)
        ColorMatrixType.LuminanceToAlpha -> luminanceToAlphaMatrix
    }

private fun saturateMatrix(s: Float): ImmutableList<Float> =
    persistentListOf(
        // R row
        0.213f + 0.787f * s,
        0.715f - 0.715f * s,
        0.072f - 0.072f * s,
        0f,
        0f,
        // G row
        0.213f - 0.213f * s,
        0.715f + 0.285f * s,
        0.072f - 0.072f * s,
        0f,
        0f,
        // B row
        0.213f - 0.213f * s,
        0.715f - 0.715f * s,
        0.072f + 0.928f * s,
        0f,
        0f,
        // A row
        0f,
        0f,
        0f,
        1f,
        0f,
    )

private fun hueRotateMatrix(degrees: Float): ImmutableList<Float> {
    // Whole turns drop out first, so the product stays finite.
    val theta = degrees % 360f * PI.toFloat() / 180f
    val c = cos(x = theta)
    val s = sin(x = theta)
    // Build 3×3 RGB block: cell[row][col] = c0[col] + c·c1[row][col] + s·c2[row][col]
    val rgb =
        Array(size = 3) { row ->
            FloatArray(size = 3) { col -> hueRotateC0[col] + c * hueRotateC1[row][col] + s * hueRotateC2[row][col] }
        }
    return persistentListOf(
        // R row: Rr, Rg, Rb, Ra=0, Rbias=0
        rgb[0][0],
        rgb[0][1],
        rgb[0][2],
        0f,
        0f,
        // G row
        rgb[1][0],
        rgb[1][1],
        rgb[1][2],
        0f,
        0f,
        // B row
        rgb[2][0],
        rgb[2][1],
        rgb[2][2],
        0f,
        0f,
        // A row
        0f,
        0f,
        0f,
        1f,
        0f,
    )
}

private val luminanceToAlphaMatrix: ImmutableList<Float> =
    persistentListOf(
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0.2125f,
        0.7154f,
        0.0721f,
        0f,
        0f,
    )

/** The 256-entry identity LUT: `table[i] == i` (the channel passes through unchanged). */
private val identityLut: ImmutableList<Int> = (0..255).toList().toPersistentList()

/**
 * Lower a [TransferFunction] to its 256-entry 0..255 lookup table, carried by
 * [RenderEffectSpec.ComponentTransfer]. Table index `i` (the input channel
 * value) maps to output `table[i]`; the identity is the ramp `table[i] == i`.
 *
 * Mapping (SVG §15.11), evaluating each function over the normalised input
 * `C = i / 255` and quantising the result back to `0..255`:
 * - [TransferFunction.Identity] — the identity ramp.
 * - [TransferFunction.Table] — piecewise-linear interpolation across `values`.
 * - [TransferFunction.Discrete] — step function across `values`.
 * - [TransferFunction.Linear] — `slope·C + intercept`.
 * - [TransferFunction.Gamma] — `amplitude·C^exponent + offset`.
 */
internal fun lutFor(fn: TransferFunction): ImmutableList<Int> =
    when (fn) {
        TransferFunction.Identity -> identityLut

        is TransferFunction.Linear -> buildLut { c -> fn.slope * c + fn.intercept }

        is TransferFunction.Gamma ->
            buildLut { c ->
                fn.amplitude *
                    c.pow(x = fn.exponent).coerceAtMost(maximumValue = Float.MAX_VALUE) +
                    fn.offset
            }

        is TransferFunction.Table -> buildLutTable(values = fn.values)

        is TransferFunction.Discrete -> buildLutDiscrete(values = fn.values)
    }

/**
 * Build a 256-entry LUT by applying [compute] to each normalised input `C = i/255`,
 * clamping the result to [0, 1] and quantising to [0, 255].
 */
private fun buildLut(compute: (Float) -> Float): ImmutableList<Int> =
    (0..255)
        .map { i ->
            val c = i / 255f
            (compute(c).coerceIn(minimumValue = 0f, maximumValue = 1f) * 255f).roundToInt()
        }.toPersistentList()

/**
 * Build a 256-entry LUT for the SVG §15.11 `type=table` piecewise-linear rule.
 *
 * - n=0 → identity (C).
 * - n=1 → constant `values[0]`.
 * - n≥2 → piecewise-linear over n-1 segments of equal width across [0,1].
 *   For C=1, the output is pinned to `values[n-1]` (last value).
 */
private fun buildLutTable(values: ImmutableList<Float>): ImmutableList<Int> {
    val n = values.size
    if (n == 0) {
        return identityLut
    }
    if (n == 1) {
        val out = (values[0].coerceIn(minimumValue = 0f, maximumValue = 1f) * 255f).roundToInt()
        return (0..255).map { out }.toPersistentList()
    }
    return (0..255)
        .map { i ->
            val c = i / 255f
            val kf = c * (n - 1)
            val k = floor(x = kf).toInt().coerceIn(minimumValue = 0, maximumValue = n - 2)
            val t = kf - k
            // In Double: the difference of two large values overflows a Float.
            val cPrime = values[k] + t * (values[k + 1].toDouble() - values[k])
            (cPrime.coerceIn(minimumValue = 0.0, maximumValue = 1.0) * 255).roundToInt()
        }.toPersistentList()
}

/**
 * Build a 256-entry LUT for the SVG §15.11 `type=discrete` step rule.
 *
 * - n=0 → identity.
 * - n≥1 → `k = floor(C·n)` clamped to [0, n-1]; output = `values[k]`.
 */
private fun buildLutDiscrete(values: ImmutableList<Float>): ImmutableList<Int> {
    val n = values.size
    if (n == 0) {
        return identityLut
    }
    return (0..255)
        .map { i ->
            val c = i / 255f
            val k = floor(x = c * n).toInt().coerceIn(minimumValue = 0, maximumValue = n - 1)
            (values[k].coerceIn(minimumValue = 0f, maximumValue = 1f) * 255f).roundToInt()
        }.toPersistentList()
}
