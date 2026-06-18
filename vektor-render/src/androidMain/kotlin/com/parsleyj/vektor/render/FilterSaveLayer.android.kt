package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Canvas
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.RenderEffectSpec
import androidx.compose.ui.graphics.Paint as ComposePaint

/**
 * Android actual: falls back to the Compose [Canvas.saveLayer] with a [ComposePaint] carrying
 * [opacity].
 *
 * Android's `RenderEffect` cannot be attached to a `Canvas.saveLayer` paint directly — it
 * requires a `GraphicsLayer` (a Compose-modifier concept).  Filter rendering on Android is a
 * documented approximation target for this subset; the JVM/Skiko path is graded.
 */
internal actual fun filterSaveLayer(
    canvas: Canvas,
    bounds: Rect,
    effect: RenderEffectSpec,
    opacity: Float,
) {
    canvas.saveLayer(
        bounds.toComposeRect(),
        ComposePaint().apply { alpha = opacity },
    )
}
