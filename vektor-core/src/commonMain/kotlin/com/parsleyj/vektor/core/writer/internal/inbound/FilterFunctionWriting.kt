package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.model.ColorMatrixType
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.TransferFunction
import com.parsleyj.vektor.document.paint.Color
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.math.round

private const val MATRIX_COLUMNS: Int = 5
private const val BLUR_FUNCTION: String = "blur"
private const val SHADOW_FUNCTION: String = "drop-shadow"
private const val SATURATE_FUNCTION: String = "saturate"
private const val HUE_ROTATE_FUNCTION: String = "hue-rotate"
private const val GRAYSCALE_FUNCTION: String = "grayscale"
private const val SEPIA_FUNCTION: String = "sepia"
private const val BRIGHTNESS_FUNCTION: String = "brightness"
private const val CONTRAST_FUNCTION: String = "contrast"
private const val INVERT_FUNCTION: String = "invert"
private const val OPACITY_FUNCTION: String = "opacity"
private const val PIXELS: String = "px"
private const val DEGREES: String = "deg"

/** An amount is read back from a matrix whose numbers are rounded, so its last digits mean nothing. */
private const val AMOUNT_STEPS: Float = 1_000_000f
private const val MATRIX_TOLERANCE: Float = 1e-5f

/** The CSS functions for [primitives], or null when one of them is no function's result (ADR-0007). */
internal fun filterFunctions(primitives: List<FilterPrimitive>): String? {
    val functions = primitives.map(transform = ::filterFunction)
    return if (null in functions) {
        null
    } else {
        functions.joinToString(separator = " ").ifEmpty { NONE_KEYWORD }
    }
}

private fun filterFunction(p: FilterPrimitive): String? {
    if (p.subregion != null || p.input != null || p.result != null) {
        return null
    }
    return when (p) {
        is FilterPrimitive.GaussianBlur -> {
            unsigned(v = p.stdDeviation)?.let { "$BLUR_FUNCTION($it$PIXELS)" }
        }

        is FilterPrimitive.DropShadow -> {
            shadow(p = p)
        }

        is FilterPrimitive.ColorMatrix -> {
            colorMatrix(type = p.type)
        }

        is FilterPrimitive.ComponentTransfer -> {
            transfer(p = p)
        }

        is FilterPrimitive.Flood,
        is FilterPrimitive.Offset,
        is FilterPrimitive.Morphology,
        is FilterPrimitive.ConvolveMatrix,
        is FilterPrimitive.Blend,
        is FilterPrimitive.Composite,
        is FilterPrimitive.Merge,
        is FilterPrimitive.DisplacementMap,
        is FilterPrimitive.Tile,
        is FilterPrimitive.DiffuseLighting,
        is FilterPrimitive.SpecularLighting,
        is FilterPrimitive.Turbulence,
        is FilterPrimitive.Image,
        -> {
            null
        }
    }
}

private fun unsigned(
    v: Float,
    most: Float = Float.POSITIVE_INFINITY,
): String? =
    if (v in 0f..most) {
        num(v = v)
    } else {
        null
    }

private fun shadow(p: FilterPrimitive.DropShadow): String? =
    unsigned(v = p.stdDeviation)?.let { blur ->
        withOpacity(
            color = p.floodColor,
            opacity = p.floodOpacity,
        )?.let { "$SHADOW_FUNCTION(${num(v = p.dx)}$PIXELS ${num(v = p.dy)}$PIXELS $blur$PIXELS ${color(c = it)})" }
    }

private fun withOpacity(
    color: Color,
    opacity: Float,
): Color? =
    when (color) {
        is Color.Resolved -> {
            color.copy(a = color.a * opacity)
        }

        is Color.CurrentColor -> {
            if (opacity == 1f) {
                color
            } else {
                null
            }
        }
    }

private fun colorMatrix(type: ColorMatrixType): String? =
    when (type) {
        is ColorMatrixType.Saturate -> {
            unsigned(v = type.s)?.let { "$SATURATE_FUNCTION($it)" }
        }

        is ColorMatrixType.HueRotate -> {
            "$HUE_ROTATE_FUNCTION(${num(v = type.degrees)}$DEGREES)"
        }

        is ColorMatrixType.Matrix -> {
            amountOf(full = GRAYSCALE, matrix = type.values)?.let { "$GRAYSCALE_FUNCTION(${num(v = it)})" }
                ?: amountOf(full = SEPIA, matrix = type.values)?.let { "$SEPIA_FUNCTION(${num(v = it)})" }
        }

        ColorMatrixType.LuminanceToAlpha -> {
            null
        }
    }

/** How much of [full] is in [matrix] and the identity for the rest, from 0 to 1; null when it is no such mix. */
private fun amountOf(
    full: List<Float>,
    matrix: List<Float>,
): Float? {
    if (matrix.size != full.size) {
        return null
    }
    val amount = round(x = (1f - matrix.first()) / (1f - full.first()) * AMOUNT_STEPS) / AMOUNT_STEPS
    val isMix =
        matrix.indices.all { index ->
            val identity =
                if (index % (MATRIX_COLUMNS + 1) == 0) {
                    1f
                } else {
                    0f
                }
            abs(x = matrix[index] - (identity + (full[index] - identity) * amount)) <= MATRIX_TOLERANCE
        }
    return if (isMix && amount in 0f..1f) {
        amount
    } else {
        null
    }
}

private fun transfer(p: FilterPrimitive.ComponentTransfer): String? =
    when (val colour = p.r) {
        is TransferFunction.Linear -> {
            when (p) {
                onColours(
                    f = TransferFunction.Linear(slope = colour.slope, intercept = 0f),
                ),
                ->
                    unsigned(v = colour.slope)?.let {
                        "$BRIGHTNESS_FUNCTION($it)"
                    }

                onColours(
                    f = TransferFunction.Linear(slope = colour.slope, intercept = (1f - colour.slope) / 2f),
                ),
                -> unsigned(v = colour.slope)?.let { "$CONTRAST_FUNCTION($it)" }

                else -> null
            }
        }

        is TransferFunction.Table -> {
            val amount = colour.values.firstOrNull() ?: 0f
            if (p == onColours(f = TransferFunction.Table(values = persistentListOf(amount, 1f - amount)))) {
                unsigned(v = amount, most = 1f)?.let { "$INVERT_FUNCTION($it)" }
            } else {
                null
            }
        }

        TransferFunction.Identity -> {
            opacity(p = p)
        }

        is TransferFunction.Discrete,
        is TransferFunction.Gamma,
        -> {
            null
        }
    }

/** `opacity()`, the only function that changes the alpha alone. */
private fun opacity(p: FilterPrimitive.ComponentTransfer): String? {
    val same = TransferFunction.Identity
    return when (val alpha = p.a) {
        is TransferFunction.Table -> {
            val amount = alpha.values.lastOrNull() ?: 0f
            if (p ==
                FilterPrimitive.ComponentTransfer(
                    r = same,
                    g = same,
                    b = same,
                    a = TransferFunction.Table(values = persistentListOf(0f, amount)),
                )
            ) {
                unsigned(v = amount, most = 1f)?.let { "$OPACITY_FUNCTION($it)" }
            } else {
                null
            }
        }

        TransferFunction.Identity,
        is TransferFunction.Discrete,
        is TransferFunction.Linear,
        is TransferFunction.Gamma,
        -> {
            null
        }
    }
}

private fun onColours(f: TransferFunction): FilterPrimitive.ComponentTransfer =
    FilterPrimitive.ComponentTransfer(r = f, g = f, b = f, a = TransferFunction.Identity)
