package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.FilterInputSpec
import com.parsleyj.vektor.core.projection.FilterNodeSpec
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.ShaderEffects
import com.parsleyj.vektor.render.ShaderUniformScope
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.render.internal.domain.EffectTriage
import com.parsleyj.vektor.render.internal.domain.canvasAxisScale
import com.parsleyj.vektor.render.internal.domain.isDisabledPassThrough
import com.parsleyj.vektor.render.internal.domain.sanitizeEffectScale
import com.parsleyj.vektor.render.internal.domain.shaderStepOrNull
import com.parsleyj.vektor.render.internal.domain.triageEffect
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.impl.use
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.Rect as SkiaRect
import kotlin.math.sqrt

private const val SHADER_BOX: String = "vkBox"
private const val SHADER_PIXEL_RATIO: String = "vkPixelRatio"
private const val SHADER_CONTENT: String = "content"

/** The program child name a backdrop snapshot binds to (ADR-0037, Decision 2). */
private const val SHADER_BACKDROP: String = "backdrop"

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
 *   suppresses the element entirely (SVG §15.18 in-error semantics — the
 *   filter as a whole is in error).
 * - [RenderEffectSpec.DropShadow] with σ ≤ 0 still draws an unblurred shadow
 *   (σ clamped to a small positive value to satisfy Skia).
 */
internal actual fun renderWithEffect(
    scope: DrawScope,
    bounds: Rect,
    effect: FilterGraphSpec,
    opacity: Float,
    drawNodes: DrawScope.(List<Renderable>) -> Unit,
    effects: ShaderEffects,
    onIssue: (SvgIssue) -> Unit,
    documentBounds: Rect,
    backdrop: BackdropBinding?,
    drawChildren: DrawScope.() -> Unit,
) {
    val skiaRect =
        SkiaRect.makeLTRB(
            l = bounds.x,
            t = bounds.y,
            r = bounds.x + bounds.width,
            b = bounds.y + bounds.height,
        )
    when (triageEffect(effect)) {
        EffectTriage.Unfiltered -> {
            withGroupAlphaLayer(scope, skiaRect, opacity, drawChildren)
            return
        }

        // SVG §15.18: the whole filtered element is fully transparent — nothing is drawn.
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
    val soleNode = effect.nodes.singleOrNull()
    val soleOp = soleNode?.op
    if (soleOp is RenderEffectSpec.Flood) {
        // An authored primitive subregion (F3, SVG §15.7.5) bounds the flood;
        // otherwise it fills the whole filter region ([bounds]).
        drawFlood(scope, soleOp, soleNode.subregion ?: bounds, opacity)
        return
    }

    val pass = EffectPassContext(bounds, effects, onIssue, documentBounds, backdrop)
    val composed = composedFilter(scope, effect, drawNodes, pass)
    if (composed == null) {
        // The whole chain lowered to a pass-through (e.g. a single disabled
        // blur/morphology reading SourceGraphic): draw unfiltered, preserving
        // the earlier disable-guard behaviour — but still honour the
        // element's group opacity, which is this seam's responsibility.
        withGroupAlphaLayer(scope, skiaRect, opacity, drawChildren)
        return
    }

    val skCanvas = scope.drawContext.canvas.skiaCanvas
    // The group-alpha layer is UNBOUNDED (null bounds): a colour filter that
    // affects transparent black (e.g. a feFuncA table mapping 0 → 1, or a
    // gamma with an offset) paints the whole clip at the filter layer's
    // restore, well beyond [bounds] — a bounds hint on the enclosing layer
    // would crop that halo away (caught by feComponentTransfer/mixed-types).
    withGroupAlphaLayer(scope, layerRect = null, opacity) {
        // The layer keeps its own reference: a filter can hold a bitmap as large as its region.
        SkiaPaint().use { filterPaint ->
            composed.use { filterPaint.imageFilter = it }
            skCanvas.saveLayer(skiaRect, filterPaint)
        }
        try {
            scope.drawChildren()
        } finally {
            skCanvas.restore()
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
            color = Color.Resolved(c.r, c.g, c.b, c.a * opacity).toArgb()
        }
    val floodRect =
        SkiaRect.makeLTRB(
            l = floodBounds.x,
            t = floodBounds.y,
            r = floodBounds.x + floodBounds.width,
            b = floodBounds.y + floodBounds.height,
        )
    skCanvas.drawRect(floodRect, floodPaint)
}

/** Whether [node] computes in linearRGB: it does nothing when it is disabled, and then stays out of the conversions. */
private fun worksInLinearRgb(
    node: FilterNodeSpec,
    effect: FilterGraphSpec,
): Boolean = (node.linearRgb ?: effect.linearRgb) && !isDisabledPassThrough(node.op)

/**
 * [effect] as one filter, or `null` when it changes nothing. A function of its own, so that what it needs
 * is off the stack while the children are drawn: groups with filters may be nested deeply.
 */
private fun composedFilter(
    scope: DrawScope,
    effect: FilterGraphSpec,
    drawNodes: DrawScope.(List<Renderable>) -> Unit,
    pass: EffectPassContext,
): ImageFilter? {
    val nodes = effect.nodes
    // Lower the graph: memoize each node's composed ImageFilter, front-to-back.
    // `null` means "the layer source" (SourceGraphic) — Skia's convention for
    // an absent input — so a disabled node whose input is SourceGraphic memoizes
    // to null and downstream consumers naturally read the source.
    val localToDevice = scope.drawContext.canvas.skiaCanvas.localToDeviceAsMatrix33
    val deviceScale = deviceScaleOf(localToDevice)
    val fragmentRasterizer =
        FragmentRasterizer { content, region, dx, dy ->
            rasterizeFragment(content, region, dx, dy, deviceScale, drawNodes)
        }
    val memo = arrayOfNulls<ImageFilter?>(nodes.size)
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
        val isLinear = worksInLinearRgb(node, effect)
        val mixes = isLinear && opMixesColor(node.op)
        val generates = isLinear && opGeneratesWorkingSpace(node.op)
        val rawInputs = node.inputs.map { lowerInput(it, memo) }
        val inputFilters =
            if (mixes) {
                rawInputs.map { linearizeFilter(it) }
            } else {
                rawInputs
            }
        val op =
            if (isLinear) {
                withLinearColor(node.op)
            } else {
                node.op
            }
        val region = effect.region ?: pass.bounds
        val shader = op.shaderStepOrNull()
        val lowered =
            if (shader != null) {
                shaderFilter(shader, inputFilters.firstOrNull(), localToDevice, pass)
            } else {
                skiaImageFilterFor(
                    op,
                    inputFilters,
                    node.subregion,
                    tileSource(node, nodes, region),
                    region,
                    fragmentRasterizer,
                    localToDevice,
                )
            }
        if (mixes) {
            closeFilters(inputFilters)
        }
        memo[index] =
            if ((mixes || generates) && lowered != null) {
                lowered.use { encodeFilter(it) }
            } else {
                lowered
            }
    }
    val composed = memo[nodes.size - 1]
    // A node that changes nothing shares the filter of its input.
    closeFilters(memo.toSet() - composed)
    return composed
}

private fun shaderFilter(
    op: RenderEffectSpec.Shader,
    input: ImageFilter?,
    localToDevice: Matrix33,
    pass: EffectPassContext,
): ImageFilter? {
    val effect = pass.effects.entries[op.effect]
    if (effect == null) {
        pass.onIssue(SvgIssue(Severity.Warning, "unknown shader effect '${op.effect}'", null))
        return input
    }
    val runtimeEffect =
        try {
            synchronized(shaderCacheLock) {
                shaderCache.getOrPut(effect.program) { RuntimeEffect.makeForShader(effect.program) }
            }
        } catch (failure: RuntimeException) {
            pass.onIssue(SvgIssue(Severity.Warning, "shader compile error: ${failure.message}", null))
            return input
        }
    return RuntimeShaderBuilder(runtimeEffect).use { builder ->
        builder.uniform(SHADER_BOX, pass.bounds.x, pass.bounds.y, pass.bounds.width, pass.bounds.height)
        val matrix = localToDevice.mat
        val xScale = canvasAxisScale(matrix[0], matrix[SKEW_Y_INDEX])
        val yScale = canvasAxisScale(matrix[1], matrix[SCALE_Y_INDEX])
        builder.uniform(SHADER_PIXEL_RATIO, sqrt(xScale * yScale))
        effect.uniforms(SkikoUniformScope(pass.documentBounds, builder))
        // The backdrop child binds only when the program declares it AND a
        // root's snapshot reached this reader; otherwise it stays unbound and
        // evaluates as transparent, exactly as before backdrop roots landed.
        val backdropFilter = pass.backdrop?.filter
        try {
            if (backdropFilter != null && declaresBackdrop(effect.program)) {
                ImageFilter.makeRuntimeShader(builder, arrayOf(SHADER_CONTENT, SHADER_BACKDROP), arrayOf(input, backdropFilter))
            } else {
                ImageFilter.makeRuntimeShader(builder, SHADER_CONTENT, input)
            }
        } catch (failure: RuntimeException) {
            pass.onIssue(SvgIssue(Severity.Warning, "shader effect cannot bind its inputs: ${failure.message}", null))
            input
        }
    }
}

private val shaderCacheLock = SynchronizedObject()
private val shaderCache = mutableMapOf<String, RuntimeEffect>()

private class SkikoUniformScope(
    override val bounds: Rect,
    private val builder: RuntimeShaderBuilder,
) : ShaderUniformScope {
    override fun uniform(name: String, value: Float) = builder.uniform(name, value)
    override fun uniform(name: String, x: Float, y: Float) = builder.uniform(name, x, y)
    override fun uniform(name: String, x: Float, y: Float, z: Float) = builder.uniform(name, x, y, z)
    override fun uniform(name: String, x: Float, y: Float, z: Float, w: Float) = builder.uniform(name, x, y, z, w)
    override fun uniform(name: String, value: Int) = builder.uniform(name, value)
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
        maxOf(canvasAxisScale(matrix[0], matrix[SKEW_Y_INDEX]), canvasAxisScale(matrix[1], matrix[SCALE_Y_INDEX])),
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
    skCanvas.saveLayer(layerRect, SkiaPaint().apply { setAlphaf(opacity) })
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
        // black-at-source-coverage, per SVG §15.7.3.
        FilterInputSpec.SourceAlpha -> {
            ImageFilter.makeColorFilter(ColorFilter.makeMatrix(ColorMatrix(SOURCE_ALPHA_MATRIX)), null, null)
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
