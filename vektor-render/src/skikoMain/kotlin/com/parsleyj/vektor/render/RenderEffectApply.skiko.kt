package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.skiaPaint
import com.parsleyj.vektor.core.RenderEffectSpec
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import androidx.compose.ui.graphics.Paint as ComposePaint

/**
 * Skiko actual: install the Skia [ImageFilter] corresponding to [spec] on the
 * layer [ComposePaint] by writing to `skiaPaint.imageFilter` (the underlying
 * [org.jetbrains.skia.Paint] instance backing this [ComposePaint]).
 *
 * Sealed exhaustive `when` — no `else`.
 */
internal actual fun ComposePaint.applyRenderEffect(spec: RenderEffectSpec) {
    skiaPaint.imageFilter = skiaImageFilterFor(spec)
}

/**
 * Build a Skia [ImageFilter] from a [RenderEffectSpec].
 * - [RenderEffectSpec.Blur] → `ImageFilter.makeBlur(σ, σ, DECAL)`.
 * - [RenderEffectSpec.DropShadow] → `ImageFilter.makeDropShadow(dx, dy, σ, σ, argb)`.
 */
private fun skiaImageFilterFor(spec: RenderEffectSpec): ImageFilter =
    when (spec) {
        is RenderEffectSpec.Blur -> {
            ImageFilter.makeBlur(
                sigmaX = spec.radius,
                sigmaY = spec.radius,
                mode = FilterTileMode.DECAL,
            )
        }

        is RenderEffectSpec.DropShadow -> {
            ImageFilter.makeDropShadow(
                dx = spec.dx,
                dy = spec.dy,
                sigmaX = spec.radius,
                sigmaY = spec.radius,
                color = spec.color.toArgb(),
            )
        }
    }
