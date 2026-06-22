package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.projection.RenderEffectSpec

/**
 * Render [drawChildren] through an offscreen effect layer and composite the
 * result back at [opacity].
 *
 * The seam is `expect/actual` because the two platforms apply filters by
 * fundamentally different mechanisms:
 * - **Skiko** (JVM/iOS/web): a Skia native `saveLayer` carrying both opacity
 *   and an `ImageFilter` derived from [effect]; children draw inside the layer
 *   and the filter is applied on `restore`.
 * - **Android**: filtered children must be RECORDED into a
 *   `android.graphics.RenderNode` before the effect can be attached — a
 *   `saveLayer`-only seam cannot satisfy that requirement. On API < 31 or a
 *   software canvas a CPU offscreen-bitmap fallback is used instead.
 *
 * **Gotcha:** the caller must supply all children as [drawChildren] rather than
 * drawing them before/after this call. The Android path needs to RECORD them
 * into a `RenderNode`, which requires the draw block to be invoked inside the
 * recording session — a layer-open-only seam cannot support that.
 *
 * [bounds] is already outset by the effect's spread (projection pre-outsets it),
 * so the effect halo has room without being clipped by the parent layer.
 */
internal expect fun renderWithEffect(
    scope: DrawScope,
    bounds: Rect,
    effect: RenderEffectSpec,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
)
