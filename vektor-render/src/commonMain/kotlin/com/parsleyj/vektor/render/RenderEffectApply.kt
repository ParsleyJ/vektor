package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.RenderEffectSpec
import androidx.compose.ui.graphics.Paint as ComposePaint

/**
 * Apply a [RenderEffectSpec] to a Compose [ComposePaint] before it is passed
 * to `canvas.saveLayer`, so the layer's composited output has the effect
 * applied.
 *
 * `expect/actual` because the mechanism differs per platform:
 * - **Skiko:** sets `paint.asFrameworkPaint().imageFilter` to the corresponding
 *   Skia `ImageFilter` (see `RenderEffectApply.skiko.kt`).
 * - **Android:** no-op — Android's `RenderEffect` does not attach to a
 *   `Canvas.saveLayer` paint directly (requires `GraphicsLayer`); filter
 *   rendering on Android is a documented approximation target for this subset.
 */
internal expect fun ComposePaint.applyRenderEffect(spec: RenderEffectSpec)
