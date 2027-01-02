package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.RenderEffectSpec

/** What every platform does with a filter graph before it lowers a single primitive. */
internal sealed class EffectTriage {
    /** The graph has no primitives: the children draw without a filter. */
    internal data object Unfiltered : EffectTriage()

    /** An in-error primitive puts the whole filter in error: nothing is drawn (SVG §15.13). */
    internal data object Suppressed : EffectTriage()

    /** The graph has primitives to apply. */
    internal data object Filtered : EffectTriage()
}

/**
 * Triage [effect] the same way on every platform: an empty graph draws its
 * children unfiltered, and an in-error `feConvolveMatrix` ANYWHERE in the
 * graph makes the whole filtered element fully transparent (SVG §15.13).
 */
internal fun triageEffect(effect: FilterGraphSpec): EffectTriage {
    val nodes = effect.nodes
    return if (nodes.isEmpty()) {
        EffectTriage.Unfiltered
    } else if (nodes.any { isInError(op = it.op) }) {
        EffectTriage.Suppressed
    } else {
        EffectTriage.Filtered
    }
}

/**
 * Whether [op] counts as a pass-through of its input. For a filter primitive
 * that means it is disabled, so dropping it loses no output: a blur with
 * σ ≤ 0, or a morphology with any radius ≤ 0. A zero radius disables the
 * primitive per SVG 1.1; a negative one is an error in SVG 1.1, which VeKTor
 * also treats as pass-through. A shader step (`vk:effect`, ADR-0037) counts
 * as pass-through here to exclude it from Skiko's linear-RGB conversions;
 * shaders use sRGB. Android strips trailing shader steps before filter
 * planning and runs them separately.
 */
internal fun isDisabledPassThrough(op: RenderEffectSpec): Boolean =
    when (op) {
        is RenderEffectSpec.Blur -> op.radius <= 0f

        is RenderEffectSpec.Morphology -> op.rx <= 0f || op.ry <= 0f

        is RenderEffectSpec.Shader -> true

        is RenderEffectSpec.DropShadow,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ColorMatrix,
        is RenderEffectSpec.ComponentTransfer,
        is RenderEffectSpec.Offset,
        is RenderEffectSpec.ConvolveMatrix,
        is RenderEffectSpec.Blend,
        is RenderEffectSpec.Composite,
        RenderEffectSpec.Merge,
        is RenderEffectSpec.DisplacementMap,
        RenderEffectSpec.Tile,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        -> false
    }

private fun isInError(op: RenderEffectSpec): Boolean =
    when (op) {
        is RenderEffectSpec.ConvolveMatrix -> op.disabled

        is RenderEffectSpec.Blur,
        is RenderEffectSpec.Morphology,
        is RenderEffectSpec.Shader,
        is RenderEffectSpec.DropShadow,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ColorMatrix,
        is RenderEffectSpec.ComponentTransfer,
        is RenderEffectSpec.Offset,
        is RenderEffectSpec.Blend,
        is RenderEffectSpec.Composite,
        RenderEffectSpec.Merge,
        is RenderEffectSpec.DisplacementMap,
        RenderEffectSpec.Tile,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        -> false
    }
