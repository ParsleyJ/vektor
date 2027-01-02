package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.render.internal.domain.androidDroppedFilterPrimitives

/** The effect registry, issue reporter and animation time for a draw. */
internal class EffectInputs(
    internal val effects: ShaderEffects,
    internal val onIssue: (SvgIssue) -> Unit,
    internal val timeSeconds: Float,
    internal val masked: Boolean = false,
)

/**
 * The context one effect-layer render draws from: each platform actual of [renderWithEffect]
 * builds it from the seam's values and hands it to its helpers, so their parameter lists
 * stay short.
 *
 * @property bounds the element's effect-layer bounds, already outset by the graph's spread.
 * @property effect the filter graph to draw.
 * @property inputs the registry, issue reporter and time for this draw.
 * @property documentBounds the element's bounds in document space, which shader uniforms read.
 * @property backdrop the reader's backdrop snapshot, or `null` when there is none.
 */
internal class EffectPassContext(
    internal val bounds: Rect,
    internal val effect: FilterGraphSpec,
    internal val inputs: EffectInputs,
    internal val documentBounds: Rect,
    internal val backdrop: BackdropBinding?,
) {
    internal val effects: ShaderEffects get() = inputs.effects
    internal val onIssue: (SvgIssue) -> Unit get() = inputs.onIssue
    internal val timeSeconds: Float get() = inputs.timeSeconds
}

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
 * The pass bounds are already outset by the graph's aggregated spread (projection
 * pre-outsets it), so the effect halo has room without being clipped by the
 * parent layer.
 *
 * [drawNodes] draws a list of projected [Renderable]s through the caller's
 * normal node dispatch — the seam `feImage` fragment nodes use
 * to rasterize their projected content into an offscreen image.
 *
 * The pass backdrop is the reader's snapshot (ADR-0037, Decision 4) when this
 * effect graph carries a shader step that declares a `backdrop` input and a
 * backdrop root encloses the element; `null` otherwise. The Skiko actual binds
 * it as the program's `backdrop` child; platforms without a recorder never
 * receive one. The session owns the binding — implementations must not close it.
 */
internal expect fun renderWithEffect(
    scope: DrawScope,
    pass: EffectPassContext,
    opacity: Float,
    drawNodes: DrawScope.(List<Renderable>) -> Unit,
    drawChildren: DrawScope.() -> Unit,
)
