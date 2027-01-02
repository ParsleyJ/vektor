package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.render.internal.domain.CHANNEL_MAX
import com.parsleyj.vektor.render.internal.domain.SRGB_ENCODE_THRESHOLD
import com.parsleyj.vektor.render.internal.domain.SRGB_GAMMA
import com.parsleyj.vektor.render.internal.domain.SRGB_LINEAR_SLOPE
import com.parsleyj.vektor.render.internal.domain.SRGB_LINEAR_THRESHOLD
import com.parsleyj.vektor.render.internal.domain.SRGB_OFFSET
import com.parsleyj.vektor.render.internal.domain.SRGB_SCALE
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ImageFilter
import kotlin.math.pow
import kotlin.math.roundToInt

/** Entries in a colour lookup table: one per 8-bit channel value. */
internal const val LUT_SIZE: Int = 256

/** Largest 8-bit channel value as an Int, the upper clamp of a quantised channel. */
private const val MAX_BYTE_VALUE: Int = 255

// linearRGB working space: which
// ops evaluate in the working space and the sRGB<->linear
// transfer LUTs that bracket them.

/** Ops that MIX colour values and therefore evaluate in the working space (F5). */
internal fun opMixesColor(op: RenderEffectSpec): Boolean =
    when (op) {
        is RenderEffectSpec.Blur,
        is RenderEffectSpec.DropShadow,
        is RenderEffectSpec.ColorMatrix,
        is RenderEffectSpec.ComponentTransfer,
        is RenderEffectSpec.ConvolveMatrix,
        is RenderEffectSpec.Blend,
        is RenderEffectSpec.Composite,
        RenderEffectSpec.Merge,
        is RenderEffectSpec.DisplacementMap,
        -> true

        // Morphology is per-channel min/max — monotone transfers commute with
        // it, so linear and sRGB evaluation agree; skip the LUT round-trip.
        // Offset/Tile move pixels without mixing. Flood/feImage emit sRGB
        // content that downstream linear nodes linearize at their inputs.
        // The shader step is a pass-through for now and takes no working
        // space (ADR-0037: color-interpolation-filters does not apply to it).
        is RenderEffectSpec.Morphology,
        is RenderEffectSpec.Offset,
        RenderEffectSpec.Tile,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
        is RenderEffectSpec.Shader,
        -> false
    }

/** Working-space GENERATORS: their computed values ARE working-space values (F5). */
internal fun opGeneratesWorkingSpace(op: RenderEffectSpec): Boolean =
    when (op) {
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
        -> true

        else -> false
    }

/** Wrap [input] (`null` = SourceGraphic) with the sRGB→linear transfer LUT. */
internal fun linearizeFilter(input: ImageFilter?): ImageFilter =
    ImageFilter.makeColorFilter(f = SRGB_TO_LINEAR_FILTER, input = input, crop = null)

/** Wrap [filter] with the linear→sRGB encode LUT. */
internal fun encodeFilter(filter: ImageFilter): ImageFilter =
    ImageFilter.makeColorFilter(f = LINEAR_TO_SRGB_FILTER, input = filter, crop = null)

/**
 * [op] with its own colour, which the file gives in sRGB, as a linearRGB value. The other
 * operations have no colour, or give it on in sRGB like a flood.
 */
internal fun withLinearColor(op: RenderEffectSpec): RenderEffectSpec =
    when (op) {
        is RenderEffectSpec.DropShadow -> op.copy(color = linearColor(color = op.color))

        is RenderEffectSpec.DiffuseLighting -> op.copy(lightingColor = linearColor(color = op.lightingColor))

        is RenderEffectSpec.SpecularLighting -> op.copy(lightingColor = linearColor(color = op.lightingColor))

        is RenderEffectSpec.Blur,
        is RenderEffectSpec.ColorMatrix,
        is RenderEffectSpec.ComponentTransfer,
        is RenderEffectSpec.ConvolveMatrix,
        is RenderEffectSpec.Blend,
        is RenderEffectSpec.Composite,
        RenderEffectSpec.Merge,
        is RenderEffectSpec.DisplacementMap,
        is RenderEffectSpec.Morphology,
        is RenderEffectSpec.Offset,
        RenderEffectSpec.Tile,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.Shader,
        -> op
    }

private fun linearColor(color: Color.Resolved): Color.Resolved =
    color.copy(
        r = srgbToLinear(encoded = color.r),
        g = srgbToLinear(encoded = color.g),
        b = srgbToLinear(encoded = color.b),
    )

/** The exact sRGB EOTF (γ 2.4 piecewise). */
private fun srgbToLinear(encoded: Float): Float =
    if (encoded <= SRGB_LINEAR_THRESHOLD) {
        encoded / SRGB_LINEAR_SLOPE
    } else {
        ((encoded + SRGB_OFFSET) / SRGB_SCALE).pow(x = SRGB_GAMMA)
    }

/** The sRGB EOTF, quantised to a 256-entry byte LUT. */
private val SRGB_TO_LINEAR_LUT: ByteArray =
    ByteArray(size = LUT_SIZE) { v ->
        (
            srgbToLinear(
                encoded = v / CHANNEL_MAX,
            ) * CHANNEL_MAX
        ).roundToInt().coerceIn(minimumValue = 0, maximumValue = MAX_BYTE_VALUE).toByte()
    }

/** The inverse sRGB OETF, quantised to a 256-entry byte LUT. */
private val LINEAR_TO_SRGB_LUT: ByteArray =
    ByteArray(size = LUT_SIZE) { v ->
        val c = v / CHANNEL_MAX
        val enc =
            if (c <= SRGB_ENCODE_THRESHOLD) {
                c * SRGB_LINEAR_SLOPE
            } else {
                SRGB_SCALE * c.pow(x = 1f / SRGB_GAMMA) - SRGB_OFFSET
            }
        (enc * CHANNEL_MAX).roundToInt().coerceIn(minimumValue = 0, maximumValue = MAX_BYTE_VALUE).toByte()
    }

/** Identity LUT for the alpha channel (transfers apply to RGB only). */
private val IDENTITY_LUT: ByteArray = ByteArray(size = LUT_SIZE) { it.toByte() }

private val SRGB_TO_LINEAR_FILTER: ColorFilter =
    ColorFilter.makeTableARGB(a = IDENTITY_LUT, r = SRGB_TO_LINEAR_LUT, g = SRGB_TO_LINEAR_LUT, b = SRGB_TO_LINEAR_LUT)

private val LINEAR_TO_SRGB_FILTER: ColorFilter =
    ColorFilter.makeTableARGB(a = IDENTITY_LUT, r = LINEAR_TO_SRGB_LUT, g = LINEAR_TO_SRGB_LUT, b = LINEAR_TO_SRGB_LUT)
