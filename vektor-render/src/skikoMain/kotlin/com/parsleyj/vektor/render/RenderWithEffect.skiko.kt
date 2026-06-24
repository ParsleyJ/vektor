package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.Rect as SkiaRect

/**
 * {@inheritDoc}
 *
 * Skiko path: opens a `saveLayer` with the [effect] baked into an
 * `ImageFilter` and [opacity] set on the layer paint, draws children, then
 * restores — the filter is applied at composite time.
 *
 * **Gotcha:** [RenderEffectSpec.Blur] with σ ≤ 0 disables the effect entirely
 * (the element renders without filtering), per SVG spec. For
 * [RenderEffectSpec.DropShadow] with σ ≤ 0, the shadow is still drawn but
 * unblurred (sigma is clamped to a small positive value to satisfy Skia).
 */
internal actual fun renderWithEffect(
    scope: DrawScope,
    bounds: Rect,
    effect: RenderEffectSpec,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    // Dispatch on the sealed type exhaustively (no `else`) so adding a new
    // subtype breaks here at compile time.
    //
    // SVG spec: feGaussianBlur with σ ≤ 0 disables the filter entirely — the
    // element renders without effect.  Guard before handing to Skia, which
    // rejects σ ≤ 0 with a native nullptr crash.
    // For feDropShadow with σ ≤ 0 the shadow is still drawn unblurred (handled
    // by clamping inside skiaImageFilterFor).
    when (effect) {
        is RenderEffectSpec.Blur -> {
            if (effect.radius <= 0f) {
                scope.drawChildren()
                return
            }
        }

        is RenderEffectSpec.DropShadow -> {}

        // no σ ≤ 0 guard needed; clamped in skiaImageFilterFor
        is RenderEffectSpec.ColorMatrix -> {} // per-pixel colour op; no disable case
    }

    val skCanvas = scope.drawContext.canvas.skiaCanvas
    val skiaPaint =
        SkiaPaint().apply {
            setAlphaf(opacity)
            imageFilter = skiaImageFilterFor(effect)
        }
    val skiaRect =
        SkiaRect.makeLTRB(
            l = bounds.x,
            t = bounds.y,
            r = bounds.x + bounds.width,
            b = bounds.y + bounds.height,
        )
    skCanvas.saveLayer(skiaRect, skiaPaint)
    try {
        scope.drawChildren()
    } finally {
        skCanvas.restore()
    }
}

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
            // Clamp sigma to a small positive value: Skia rejects σ ≤ 0 but
            // feDropShadow with stdDeviation=0 should still render an unblurred shadow.
            val sigma = spec.radius.coerceAtLeast(0.001f)
            ImageFilter.makeDropShadow(
                dx = spec.dx,
                dy = spec.dy,
                sigmaX = sigma,
                sigmaY = sigma,
                color = spec.color.toArgb(),
            )
        }

        is RenderEffectSpec.ColorMatrix -> {
            // Apply the expanded 20-float RGBA matrix as a Skia color filter.
            // org.jetbrains.skia.ColorMatrix has no vararg constructor; build
            // it from the FloatArray (its primary constructor), not via spread.
            ImageFilter.makeColorFilter(
                ColorFilter.makeMatrix(ColorMatrix(spec.matrix.toFloatArray())),
                null,
                null,
            )
        }
    }
