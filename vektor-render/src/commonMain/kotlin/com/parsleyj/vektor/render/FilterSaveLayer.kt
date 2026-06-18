package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Canvas
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.RenderEffectSpec

/**
 * Open an offscreen layer covering [bounds] with [effect] applied when the layer is
 * composited back (on [Canvas.restore]).
 *
 * `expect/actual` because the mechanism for attaching an image-filter to a `saveLayer`
 * differs per platform:
 * - **Skiko**: accesses the native [org.jetbrains.skia.Canvas] directly via the public
 *   `skiaCanvas` extension and calls `saveLayer` with a native [org.jetbrains.skia.Paint]
 *   carrying the image-filter.  The Compose bridge's `SkiaBackedCanvas.saveLayer` path
 *   goes through `asSkiaPaintWithAppliedAlphaMultiplier()` which is correct, but using the
 *   native canvas avoids any potential intermediate mutation of the Skia paint.
 * - **Android**: falls back to the Compose `canvas.saveLayer` with a `ComposePaint`
 *   (filter rendering on Android is a documented approximation target for this subset).
 *
 * Callers are responsible for calling [Canvas.restore] after their draw block.
 */
internal expect fun filterSaveLayer(
    canvas: Canvas,
    bounds: Rect,
    effect: RenderEffectSpec,
    opacity: Float,
)
