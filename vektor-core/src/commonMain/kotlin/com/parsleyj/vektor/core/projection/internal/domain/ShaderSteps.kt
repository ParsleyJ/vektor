package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.scene.projection.RenderEffectSpec

/**
 * [this] op as a shader step (`vk:effect`, ADR-0037), or `null` for every filter
 * primitive. An exhaustive `when` with no `else`, so a new [RenderEffectSpec]
 * subtype forces a decision here instead of silently counting as a filter primitive.
 *
 * Lives in the domain role package: a top-level `internal` declaration does not
 * belong in the public `projection` package (ADR-0035 layout gate).
 */
internal fun RenderEffectSpec.shaderStepOrNull(): RenderEffectSpec.Shader? =
    when (this) {
        is RenderEffectSpec.Shader -> this

        is RenderEffectSpec.Blur,
        is RenderEffectSpec.DropShadow,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ColorMatrix,
        is RenderEffectSpec.ComponentTransfer,
        is RenderEffectSpec.Offset,
        is RenderEffectSpec.Morphology,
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
        -> null
    }
