package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.FilterInputSpec
import com.parsleyj.vektor.scene.projection.FilterNodeSpec
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.ShaderUniformScope
import com.parsleyj.vektor.render.internal.domain.EffectTriage
import com.parsleyj.vektor.render.internal.domain.canvasAxisScale
import com.parsleyj.vektor.render.internal.domain.isDisabledPassThrough
import com.parsleyj.vektor.render.internal.domain.sanitizeEffectScale
import com.parsleyj.vektor.render.internal.domain.shaderStepOrNull
import com.parsleyj.vektor.render.internal.domain.triageEffect
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.impl.use
import kotlin.math.sqrt
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.Rect as SkiaRect

/**
 * {@inheritDoc}
 *
 * Skiko path: opens a `saveLayer` with the graph's composed `ImageFilter`
 * chain (at full alpha), draws children, then restores — the filters are
 * applied at composite time. The element's group [opacity] is applied by a
 * separate ENCLOSING alpha-only layer, so it multiplies the FILTERED result
 * (SVG rendering model: filter, then clip/mask/group opacity; resvg-verified
 * by `filters/feComponentTransfer/type=table-on-alpha.svg`). Putting
 * `setAlphaf(opacity)` on the same layer paint as the `ImageFilter` is NOT
 * equivalent: Skia folds the paint alpha into the layer content BEFORE the
 * image filter runs, so alpha-sensitive primitives (a `feFuncA` table)
 * would read the multiplied alpha.
 *
 * **Graph lowering:** nodes lower front-to-back into memoized
 * Skia `ImageFilter`s; each node's resolved [FilterInputSpec]s become the
 * `input` parameters of the corresponding `makeXxx` factory (`null` = the
 * layer source, i.e. SourceGraphic). The last node's filter lands on the
 * layer paint.
 *
 * **Single-node fast paths (zero-regression guarantees, earlier parity):**
 * - [RenderEffectSpec.Flood] as the ONLY node paints the [bounds] rect
 *   directly with the flood colour and returns — no `saveLayer`, no
 *   `ImageFilter`. Inside a longer chain it becomes a colour-shader filter
 *   node instead.
 * - [RenderEffectSpec.Blur] with σ ≤ 0 and [RenderEffectSpec.Morphology] with
 *   any radius ≤ 0 lower to a PASS-THROUGH of their input (SVG disable
 *   semantics); a single-node graph then draws the children unfiltered.
 * - a [RenderEffectSpec.ConvolveMatrix] with `disabled` ANYWHERE in the graph
 *   suppresses the element entirely (SVG §15.13 in-error semantics — the
 *   filter as a whole is in error).
 * - [RenderEffectSpec.DropShadow] with σ ≤ 0 still draws an unblurred shadow
 *   (σ clamped to a small positive value to satisfy Skia).
 */
internal actual fun renderWithEffect(
    scope: DrawScope,
    pass: EffectPassContext,
    opacity: Float,
    drawNodes: DrawScope.(List<Renderable>) -> Unit,
    drawChildren: DrawScope.() -> Unit,
) {
    val bounds = pass.bounds
    val effect = pass.effect
    val skiaRect =
        SkiaRect.makeLTRB(
            l = bounds.x,
            t = bounds.y,
            r = bounds.x + bounds.width,
            b = bounds.y + bounds.height,
        )
    when (triageEffect(effect = effect)) {
        EffectTriage.Unfiltered -> {
            withGroupAlphaLayer(scope = scope, layerRect = skiaRect, opacity = opacity, block = drawChildren)
            return
        }

        // SVG §15.13: the whole filtered element is fully transparent — nothing is drawn.
        EffectTriage.Suppressed -> {
            return
        }

        EffectTriage.Filtered -> {
            Unit
        }
    }

    // Single-node feFlood fast path: a GENERATOR that paints
    // the bounds rect directly with the flood colour and returns, without a
    // saveLayer and without drawing the source.
    if (ShaderEffectRenderer.render(
            scope = scope,
            pass = pass,
            opacity = opacity,
            drawNodes = drawNodes,
            drawChildren = drawChildren,
        )
    ) {
        return
    }
    val soleNode = effect.nodes.singleOrNull()
    val soleOp = soleNode?.op
    if (soleOp is RenderEffectSpec.Flood) {
        // An authored primitive subregion (F3, SVG §15.7.3) bounds the flood;
        // otherwise it fills the whole filter region ([bounds]).
        drawFlood(scope = scope, flood = soleOp, floodBounds = soleNode.subregion ?: bounds, opacity = opacity)
        return
    }

    val composed = composedFilter(scope = scope, effect = effect, drawNodes = drawNodes, pass = pass)
    if (composed == null) {
        // The whole chain lowered to a pass-through (e.g. a single disabled
        // blur/morphology reading SourceGraphic): draw unfiltered, preserving
        // the earlier disable-guard behaviour — but still honour the
        // element's group opacity, which is this seam's responsibility.
        withGroupAlphaLayer(scope = scope, layerRect = skiaRect, opacity = opacity, block = drawChildren)
        return
    }

    val skCanvas = scope.drawContext.canvas.skiaCanvas
    // The group-alpha layer is UNBOUNDED (null bounds): a colour filter that
    // affects transparent black (e.g. a feFuncA table mapping 0 → 1, or a
    // gamma with an offset) paints the whole clip at the filter layer's
    // restore, well beyond [bounds] — a bounds hint on the enclosing layer
    // would crop that halo away (caught by feComponentTransfer/mixed-types).
    withGroupAlphaLayer(scope = scope, layerRect = null, opacity = opacity) {
        // The layer keeps its own reference: a filter can hold a bitmap as large as its region.
        SkiaPaint().use { filterPaint ->
            composed.use { filterPaint.imageFilter = it }
            skCanvas.saveLayer(bounds = skiaRect, paint = filterPaint)
        }
        try {
            scope.drawChildren()
        } finally {
            skCanvas.restore()
        }
    }
}

private object ShaderEffectRenderer {
    fun render(
        scope: DrawScope,
        pass: EffectPassContext,
        opacity: Float,
        drawNodes: DrawScope.(List<Renderable>) -> Unit,
        drawChildren: DrawScope.() -> Unit,
    ): Boolean {
        val effect = pass.effect
        if (effect.nodes
                .singleOrNull()
                ?.op
                ?.shaderStepOrNull() != null
        ) {
            renderShaderAtDeviceScale(
                scope = scope,
                pass = pass,
                opacity = opacity,
                drawNodes = drawNodes,
                drawChildren = drawChildren,
            )
            return true
        }
        val lastNode = effect.nodes.last()
        if (lastNode.op.shaderStepOrNull() == null ||
            lastNode.inputs.singleOrNull() != FilterInputSpec.Node(index = effect.nodes.lastIndex - 1)
        ) {
            return false
        }
        val shaderGraph =
            effect.copy(
                nodes = persistentListOf(lastNode.copy(inputs = persistentListOf(FilterInputSpec.SourceGraphic))),
            )
        val filterGraph = effect.copy(nodes = effect.nodes.dropLast(n = 1).toPersistentList())
        val shaderPass =
            EffectPassContext(
                bounds = pass.bounds,
                effect = shaderGraph,
                inputs = pass.inputs,
                documentBounds = pass.documentBounds,
                backdrop = pass.backdrop,
            )
        val filterPass =
            EffectPassContext(
                bounds = pass.bounds,
                effect = filterGraph,
                inputs = pass.inputs,
                documentBounds = pass.documentBounds,
                backdrop = null,
            )
        renderShaderAtDeviceScale(scope = scope, pass = shaderPass, opacity = opacity, drawNodes = drawNodes) {
            renderWithEffect(
                scope = this,
                pass = filterPass,
                opacity = 1f,
                drawNodes = drawNodes,
                drawChildren = drawChildren,
            )
        }
        return true
    }

    private fun renderShaderAtDeviceScale(
        scope: DrawScope,
        pass: EffectPassContext,
        opacity: Float,
        drawNodes: DrawScope.(List<Renderable>) -> Unit,
        drawChildren: DrawScope.() -> Unit,
    ) {
        val canvas = scope.drawContext.canvas.skiaCanvas
        val matrix = canvas.localToDeviceAsMatrix33.mat
        val sx = sanitizeEffectScale(scale = canvasAxisScale(a = matrix[0], b = matrix[SKEW_Y_INDEX]))
        val sy = sanitizeEffectScale(scale = canvasAxisScale(a = matrix[1], b = matrix[SCALE_Y_INDEX]))
        val bounds = pass.bounds
        val scaled = Rect(x = bounds.x * sx, y = bounds.y * sy, width = bounds.width * sx, height = bounds.height * sy)
        val scaledPass =
            EffectPassContext(
                bounds = scaled,
                effect = pass.effect,
                inputs = pass.inputs,
                documentBounds = pass.documentBounds,
                backdrop = pass.backdrop,
            )
        canvas.save()
        try {
            canvas.scale(sx = 1f / sx, sy = 1f / sy)
            val filter =
                composedFilter(
                    scope = scope,
                    effect = pass.effect,
                    drawNodes = drawNodes,
                    pass = scaledPass,
                    shaderScaleX = sx,
                    shaderScaleY = sy,
                )
            if (filter == null) {
                canvas.scale(sx = sx, sy = sy)
                withGroupAlphaLayer(scope = scope, layerRect = null, opacity = opacity, block = drawChildren)
                return
            }
            withGroupAlphaLayer(scope = scope, layerRect = null, opacity = opacity) {
                SkiaPaint().use { paint ->
                    filter.use { paint.imageFilter = it }
                    canvas.saveLayer(
                        bounds = SkiaRect.makeLTRB(l = scaled.x, t = scaled.y, r = scaled.right, b = scaled.bottom),
                        paint = paint,
                    )
                }
                try {
                    canvas.scale(sx = sx, sy = sy)
                    scope.drawChildren()
                } finally {
                    canvas.restore()
                }
            }
        } finally {
            canvas.restore()
        }
    }
}

private fun drawFlood(
    scope: DrawScope,
    flood: RenderEffectSpec.Flood,
    floodBounds: Rect,
    opacity: Float,
) {
    val skCanvas = scope.drawContext.canvas.skiaCanvas
    val c = flood.color
    // Element opacity multiplies the GENERATED flood directly — for a
    // uniform fill this is arithmetically identical to the post-filter
    // group-alpha layer the general path opens, without the layer cost.
    val floodPaint =
        SkiaPaint().apply {
            color = Color.Resolved(r = c.r, g = c.g, b = c.b, a = c.a * opacity).toArgb()
        }
    val floodRect =
        SkiaRect.makeLTRB(
            l = floodBounds.x,
            t = floodBounds.y,
            r = floodBounds.x + floodBounds.width,
            b = floodBounds.y + floodBounds.height,
        )
    skCanvas.drawRect(r = floodRect, paint = floodPaint)
}

/** Whether [node] computes in linearRGB: it does nothing when it is disabled, and then stays out of the conversions. */
private fun worksInLinearRgb(
    node: FilterNodeSpec,
    effect: FilterGraphSpec,
): Boolean = (node.linearRgb ?: effect.linearRgb) && !isDisabledPassThrough(op = node.op)

/**
 * [effect] as one filter, or `null` when it changes nothing. A function of its own, so that what it needs
 * is off the stack while the children are drawn: groups with filters may be nested deeply.
 */
private fun composedFilter(
    scope: DrawScope,
    effect: FilterGraphSpec,
    drawNodes: DrawScope.(List<Renderable>) -> Unit,
    pass: EffectPassContext,
    shaderScaleX: Float = 1f,
    shaderScaleY: Float = 1f,
): ImageFilter? {
    val nodes = effect.nodes
    // Lower the graph: memoize each node's composed ImageFilter, front-to-back.
    // `null` means "the layer source" (SourceGraphic) — Skia's convention for
    // an absent input — so a disabled node whose input is SourceGraphic memoizes
    // to null and downstream consumers naturally read the source.
    val localToDevice = scope.drawContext.canvas.skiaCanvas.localToDeviceAsMatrix33
    val deviceScale = deviceScaleOf(localToDevice = localToDevice)
    val fragmentRasterizer =
        FragmentRasterizer { content, region, dx, dy ->
            rasterizeFragment(
                content = content,
                region = region,
                dx = dx,
                dy = dy,
                deviceScale = deviceScale,
                drawNodes = drawNodes,
            )
        }
    val memo = arrayOfNulls<ImageFilter?>(size = nodes.size)
    for (indexed in nodes.withIndex()) {
        val index = indexed.index
        val node = indexed.value
        // linearRGB working space: colour-MIXING nodes
        // linearize their (sRGB-encoded) inputs and re-encode their output;
        // working-space GENERATORS (turbulence, lighting) produce linear
        // values directly and only encode. Pure-geometry ops and sRGB
        // content generators pass through untouched — later linear nodes
        // linearize them at their own inputs.
        // A DISABLED op (blur σ ≤ 0, morphology radius ≤ 0) is a pure
        // pass-through per SVG semantics: it must not pay the LUT round-trip
        // (and a whole-graph pass-through must stay null so the element
        // draws unfiltered, exactly as before).
        val isLinear = worksInLinearRgb(node = node, effect = effect)
        val mixes = isLinear && opMixesColor(op = node.op)
        val generates = isLinear && opGeneratesWorkingSpace(op = node.op)
        val rawInputs = node.inputs.map { lowerInput(input = it, memo = memo) }
        val inputFilters =
            if (mixes) {
                rawInputs.map { linearizeFilter(input = it) }
            } else {
                rawInputs
            }
        val op =
            if (isLinear) {
                withLinearColor(op = node.op)
            } else {
                node.op
            }
        val region = effect.region ?: pass.bounds
        val shader = op.shaderStepOrNull()
        val lowered =
            if (shader != null) {
                shaderFilter(
                    op = shader,
                    input = inputFilters.firstOrNull(),
                    localToDevice = localToDevice,
                    pass = pass,
                    shaderScale = ShaderLayerScale(x = shaderScaleX, y = shaderScaleY),
                )
            } else {
                skiaImageFilterFor(
                    spec = op,
                    inputs = inputFilters,
                    subregion = node.subregion,
                    tileSrc = tileSource(node = node, nodes = nodes, region = region),
                    region = region,
                    fragments = fragmentRasterizer,
                    localToDevice = localToDevice,
                )
            }
        if (mixes) {
            closeFilters(filters = inputFilters)
        }
        memo[index] =
            if ((mixes || generates) && lowered != null) {
                lowered.use { encodeFilter(filter = it) }
            } else {
                lowered
            }
    }
    val composed = memo[nodes.size - 1]
    // A node that changes nothing shares the filter of its input.
    closeFilters(filters = memo.toSet() - composed)
    return composed
}

/** Drops this side's references: a filter made from [filters] keeps its own. */
private fun closeFilters(filters: Collection<ImageFilter?>) {
    filters.forEach { it?.close() }
}

/**
 * The larger of the two scales of the canvas: feImage fragments rasterize their projected content at it, so that
 * the offscreen stays crisp.
 */
private fun deviceScaleOf(localToDevice: Matrix33): Float {
    val matrix = localToDevice.mat
    return sanitizeEffectScale(
        scale =
            maxOf(
                a = canvasAxisScale(a = matrix[0], b = matrix[SKEW_Y_INDEX]),
                b = canvasAxisScale(a = matrix[1], b = matrix[SCALE_Y_INDEX]),
            ),
    )
}

/**
 * feTile needs its INPUT node's resolved subregion as the source tile, or the filter's [region];
 * `null` for every other op, which takes its own subregion as a crop.
 */
private fun tileSource(
    node: FilterNodeSpec,
    nodes: List<FilterNodeSpec>,
    region: Rect,
): Rect? {
    if (node.op !is RenderEffectSpec.Tile) {
        return null
    }
    val producer = node.inputs.firstOrNull() as? FilterInputSpec.Node
    return producer?.let { nodes[it.index].subregion } ?: region
}

/**
 * Run [block] inside an alpha-only `saveLayer` carrying [opacity] as GROUP
 * alpha — the SVG rendering-model position for element `opacity` on a
 * filtered element: it multiplies the FILTERED RESULT (resvg-verified), so
 * the enclosing alpha layer must resolve AFTER any filter layer opened
 * inside [block]. Per-draw alpha would double-composite overlapping child
 * draws, and alpha on the filter layer's own paint is folded into the layer
 * content BEFORE the `ImageFilter` runs — a separate
 * layer is the only ordering-safe placement. At full opacity [block] runs
 * directly, without the layer cost.
 *
 * [layerRect] is the layer-bounds hint; pass `null` (unbounded) when
 * [block] opens a filter layer whose `ImageFilter` output can exceed the
 * element bounds (affects-transparent-black colour filters fill the whole
 * clip) — a bounded group layer would crop it.
 */
private inline fun withGroupAlphaLayer(
    scope: DrawScope,
    layerRect: SkiaRect?,
    opacity: Float,
    block: DrawScope.() -> Unit,
) {
    if (opacity >= 1f) {
        scope.block()
        return
    }
    val skCanvas = scope.drawContext.canvas.skiaCanvas
    skCanvas.saveLayer(bounds = layerRect, paint = SkiaPaint().apply { setAlphaf(a = opacity) })
    try {
        scope.block()
    } finally {
        skCanvas.restore()
    }
}

/**
 * Lower a resolved [FilterInputSpec] to the Skia `input` parameter of a
 * filter factory. `null` = the layer source (SourceGraphic in Skia terms).
 */
private fun lowerInput(
    input: FilterInputSpec,
    memo: Array<ImageFilter?>,
): ImageFilter? =
    when (input) {
        FilterInputSpec.SourceGraphic -> {
            null
        }

        // SourceAlpha: RGB forced to 0, alpha preserved — a colour matrix over
        // the layer source. Skia colour matrices operate on unpremultiplied
        // RGBA, so zeroing the RGB rows and keeping the A row yields
        // black-at-source-coverage, per SVG §15.7.2.
        FilterInputSpec.SourceAlpha -> {
            ImageFilter.makeColorFilter(
                f = ColorFilter.makeMatrix(matrix = ColorMatrix(mat = SOURCE_ALPHA_MATRIX)),
                input = null,
                crop = null,
            )
        }

        is FilterInputSpec.Node -> {
            memo[input.index]
        }
    }

/** RGB rows zeroed, alpha preserved — the SourceAlpha lowering matrix. */
private val SOURCE_ALPHA_MATRIX =
    floatArrayOf(
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        1f,
        0f,
    )
