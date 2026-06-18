package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.RenderEffectSpec
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.Rect as SkiaRect

/**
 * Skiko actual: calls [org.jetbrains.skia.Canvas.saveLayer] directly on the native
 * Skia canvas obtained via the public [Canvas.skiaCanvas] extension, with a fresh
 * [SkiaPaint] carrying both alpha and the image-filter.
 *
 * Using the native canvas ensures the [SkiaPaint.imageFilter] is read by Skia on
 * `restore()` without going through any Compose-bridge mutation of the paint object.
 *
 * Sealed exhaustive `when` — no `else` in [skiaImageFilterFor].
 */
internal actual fun filterSaveLayer(
    canvas: Canvas,
    bounds: Rect,
    effect: RenderEffectSpec,
    opacity: Float,
) {
    val skCanvas = canvas.skiaCanvas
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
            ImageFilter.makeDropShadow(
                dx = spec.dx,
                dy = spec.dy,
                sigmaX = spec.radius,
                sigmaY = spec.radius,
                color = spec.color.toArgb(),
            )
        }
    }
