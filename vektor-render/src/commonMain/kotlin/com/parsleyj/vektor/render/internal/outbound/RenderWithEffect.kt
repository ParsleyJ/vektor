package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.ShaderEffects
import com.parsleyj.vektor.render.shaderEffectsOf
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.render.internal.domain.androidDroppedFilterPrimitives

/**
 * Render [drawChildren] through an offscreen effect layer applying the filter
 * graph [effect] and composite the result back at [opacity].
 *
 * **Opacity ordering (contract):** [opacity] is the element's
 * group opacity and multiplies the FILTERED RESULT — SVG's rendering model
 * orders filter, then clip/mask/group opacity, and resvg agrees
 * (`filters/feComponentTransfer/type=table-on-alpha.svg`). Implementations
 * must NOT fold [opacity] into the filter's input: alpha-sensitive
 * primitives (a `feFuncA` table) would read the multiplied alpha. This
 * includes the unfiltered pass-through paths (empty/disabled graphs), which
 * still owe the caller the group-alpha composite.
 *
 * **Which primitive works where:** `docs/filters.md` is the per-primitive ×
 * per-platform status table (exact / degraded-how / no-op) plus the two
 * whole-graph Android gaps. Keep it in step with the `when` arms of the two
 * actuals and with [androidDroppedFilterPrimitives], the decision table the
 * runtime reports degradation from, so a reader
 * should never have to diff two source sets to learn what Android drops.
 *
 * The seam is `expect/actual` because the two platforms apply filters by
 * fundamentally different mechanisms:
 * - **Skiko** (JVM/iOS/web): a Skia native `saveLayer` carrying a composed
 *   `ImageFilter` chain lowered from [effect]'s nodes; children draw inside
 *   the layer and the filters apply on `restore`, then an enclosing
 *   alpha-only layer applies [opacity] to the filtered result.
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
 * normal node dispatch — the seam `feImage` fragment nodes use
 * to rasterize their projected content into an offscreen image.
 */
internal expect fun renderWithEffect(
    scope: DrawScope,
    bounds: Rect,
    effect: FilterGraphSpec,
    opacity: Float,
    drawNodes: DrawScope.(List<Renderable>) -> Unit,
    effects: ShaderEffects = shaderEffectsOf(),
    onIssue: (SvgIssue) -> Unit = {},
    documentBounds: Rect = bounds,
    drawChildren: DrawScope.() -> Unit,
)
