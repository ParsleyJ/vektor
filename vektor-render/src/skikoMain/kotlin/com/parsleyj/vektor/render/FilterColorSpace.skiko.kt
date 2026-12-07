package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.projection.RenderEffectSpec
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ImageFilter
import kotlin.math.pow
import kotlin.math.roundToInt

// linearRGB working space (#293, split from RenderWithEffect.skiko.kt): which
// ops evaluate in the working space (issue #196 F5) and the sRGB<->linear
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
        is RenderEffectSpec.Morphology,
        is RenderEffectSpec.Offset,
        RenderEffectSpec.Tile,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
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
internal fun linearizeFilter(input: ImageFilter?): ImageFilter = ImageFilter.makeColorFilter(SRGB_TO_LINEAR_FILTER, input, null)

/** Wrap [filter] with the linear→sRGB encode LUT. */
internal fun encodeFilter(filter: ImageFilter): ImageFilter = ImageFilter.makeColorFilter(LINEAR_TO_SRGB_FILTER, filter, null)

/** The exact sRGB EOTF (γ 2.4 piecewise), quantised to a 256-entry byte LUT. */
private val SRGB_TO_LINEAR_LUT: ByteArray =
    ByteArray(256) { v ->
        val c = v / 255f
        val lin =
            if (c <= 0.04045f) {
                c / 12.92f
            } else {
                ((c + 0.055f) / 1.055f).pow(2.4f)
            }
        (lin * 255f).roundToInt().coerceIn(0, 255).toByte()
    }

/** The inverse sRGB OETF, quantised to a 256-entry byte LUT. */
private val LINEAR_TO_SRGB_LUT: ByteArray =
    ByteArray(256) { v ->
        val c = v / 255f
        val enc =
            if (c <= 0.0031308f) {
                c * 12.92f
            } else {
                1.055f * c.pow(1f / 2.4f) - 0.055f
            }
        (enc * 255f).roundToInt().coerceIn(0, 255).toByte()
    }

/** Identity LUT for the alpha channel (transfers apply to RGB only). */
private val IDENTITY_LUT: ByteArray = ByteArray(256) { it.toByte() }

private val SRGB_TO_LINEAR_FILTER: ColorFilter =
    ColorFilter.makeTableARGB(IDENTITY_LUT, SRGB_TO_LINEAR_LUT, SRGB_TO_LINEAR_LUT, SRGB_TO_LINEAR_LUT)

private val LINEAR_TO_SRGB_FILTER: ColorFilter =
    ColorFilter.makeTableARGB(IDENTITY_LUT, LINEAR_TO_SRGB_LUT, LINEAR_TO_SRGB_LUT, LINEAR_TO_SRGB_LUT)
