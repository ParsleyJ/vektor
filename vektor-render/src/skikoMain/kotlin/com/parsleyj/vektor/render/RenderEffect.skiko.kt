package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import com.parsleyj.vektor.core.RenderEffectSpec
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter

/**
 * Skia-backed render effects: graded path (see [renderEffectFor]).
 *
 * - [RenderEffectSpec.Blur] → Skia `ImageFilter.makeBlur(sigmaX, sigmaY,
 *   FilterTileMode.DECAL)` wrapped via `asComposeRenderEffect()`. The SVG
 *   `stdDeviation` IS the Gaussian σ; it is passed straight to Skia as sigma
 *   (1:1 mapping per the plan §4 / resvg/Skia treatment).
 * - [RenderEffectSpec.DropShadow] → Skia `ImageFilter.makeDropShadow(dx, dy,
 *   sigmaX, sigmaY, color)`. The color is the flood-color already
 *   pre-multiplied by flood-opacity (see [FilterProjection.primitiveToSpec]).
 *
 * Sealed exhaustive `when` — no `else`.
 */
internal actual fun renderEffectFor(spec: RenderEffectSpec): RenderEffect =
    when (spec) {
        is RenderEffectSpec.Blur -> {
            ImageFilter
                .makeBlur(
                    sigmaX = spec.radius,
                    sigmaY = spec.radius,
                    mode = FilterTileMode.DECAL,
                ).asComposeRenderEffect()
        }

        is RenderEffectSpec.DropShadow -> {
            ImageFilter
                .makeDropShadow(
                    dx = spec.dx,
                    dy = spec.dy,
                    sigmaX = spec.radius,
                    sigmaY = spec.radius,
                    color = spec.color.toArgb(),
                ).asComposeRenderEffect()
        }
    }
