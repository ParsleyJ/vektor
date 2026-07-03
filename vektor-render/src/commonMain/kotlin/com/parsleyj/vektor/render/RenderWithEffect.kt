package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.Renderable

/**
 * Render [drawChildren] through an offscreen effect layer applying the filter
 * graph [effect] (issue #196) and composite the result back at [opacity].
 *
 * The seam is `expect/actual` because the two platforms apply filters by
 * fundamentally different mechanisms:
 * - **Skiko** (JVM/iOS/web): a Skia native `saveLayer` carrying both opacity
 *   and a composed `ImageFilter` chain lowered from [effect]'s nodes; children
 *   draw inside the layer and the filters apply on `restore`.
 * - **Android**: filtered children must be RECORDED into a
 *   `android.graphics.RenderNode` before the effect can be attached — a
 *   `saveLayer`-only seam cannot satisfy that requirement. On API < 31 or a
 *   software canvas a CPU offscreen-bitmap fallback is used instead. Android
 *   applies only the graph's FINAL node (documented degraded output; the
 *   Skiko backends are the resvg-graded reference).
 *
 * **Gotcha:** the caller must supply all children as [drawChildren] rather than
 * drawing them before/after this call. The Android path needs to RECORD them
 * into a `RenderNode`, which requires the draw block to be invoked inside the
 * recording session — a layer-open-only seam cannot support that.
 *
 * [bounds] is already outset by the graph's aggregated spread (projection
 * pre-outsets it), so the effect halo has room without being clipped by the
 * parent layer.
 *
 * [drawNodes] draws a list of projected [Renderable]s through the caller's
 * normal node dispatch — the seam `feImage` fragment nodes (issue #214) use
 * to rasterize their projected content into an offscreen image.
 */
internal expect fun renderWithEffect(
    scope: DrawScope,
    bounds: Rect,
    effect: FilterGraphSpec,
    opacity: Float,
    drawNodes: DrawScope.(List<Renderable>) -> Unit,
    drawChildren: DrawScope.() -> Unit,
)
