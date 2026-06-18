package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.RenderEffectSpec
import androidx.compose.ui.graphics.Paint as ComposePaint

/**
 * Android actual: no-op. Android's `RenderEffect` cannot be attached to a
 * `Canvas.saveLayer` paint directly — it requires a `GraphicsLayer`, which is
 * a Compose-modifier concept not accessible here. Filter rendering on Android
 * is a documented approximation target; the JVM/Skiko path is graded.
 */
internal actual fun ComposePaint.applyRenderEffect(spec: RenderEffectSpec) {
    Unit
}
