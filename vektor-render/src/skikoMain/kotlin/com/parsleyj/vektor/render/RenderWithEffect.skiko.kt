package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.CompositeOperator
import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.DisplacementChannel
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.FilterInputSpec
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.style.BlendMode
import org.jetbrains.skia.ColorChannel
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.IRect
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Shader
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.Rect as SkiaRect

/**
 * {@inheritDoc}
 *
 * Skiko path: opens a `saveLayer` with the graph's composed `ImageFilter`
 * chain and [opacity] set on the layer paint, draws children, then restores —
 * the filters are applied at composite time.
 *
 * **Graph lowering (issue #196):** nodes lower front-to-back into memoized
 * Skia `ImageFilter`s; each node's resolved [FilterInputSpec]s become the
 * `input` parameters of the corresponding `makeXxx` factory (`null` = the
 * layer source, i.e. SourceGraphic). The last node's filter lands on the
 * layer paint.
 *
 * **Single-node fast paths (zero-regression guarantees, pre-#196 parity):**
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
    drawChildren: DrawScope.() -> Unit,
) {
    val nodes = effect.nodes
    if (nodes.isEmpty()) {
        scope.drawChildren()
        return
    }

    // SVG §15.18: an in-error feConvolveMatrix anywhere in the filter makes the
    // whole filtered element fully transparent — nothing is drawn.
    if (nodes.any { (it.op as? RenderEffectSpec.ConvolveMatrix)?.disabled == true }) {
        return
    }

    // Single-node feFlood fast path (pre-#196 parity): a GENERATOR that paints
    // the bounds rect directly with the flood colour and returns, without a
    // saveLayer and without drawing the source.
    val soleNode = nodes.singleOrNull()
    val soleOp = soleNode?.op
    if (soleOp is RenderEffectSpec.Flood) {
        val skCanvas = scope.drawContext.canvas.skiaCanvas
        val c = soleOp.color
        val floodPaint =
            SkiaPaint().apply {
                color = Color.Resolved(c.r, c.g, c.b, c.a * opacity).toArgb()
            }
        // An authored primitive subregion (F3, SVG §15.7.5) bounds the flood;
        // otherwise it fills the whole filter region ([bounds]).
        val floodBounds = soleNode.subregion ?: bounds
        val floodRect =
            SkiaRect.makeLTRB(
                l = floodBounds.x,
                t = floodBounds.y,
                r = floodBounds.x + floodBounds.width,
                b = floodBounds.y + floodBounds.height,
            )
        skCanvas.drawRect(floodRect, floodPaint)
        return
    }

    // Lower the graph: memoize each node's composed ImageFilter, front-to-back.
    // `null` means "the layer source" (SourceGraphic) — Skia's convention for
    // an absent input — so a disabled node whose input is SourceGraphic memoizes
    // to null and downstream consumers naturally read the source.
    val memo = arrayOfNulls<ImageFilter?>(nodes.size)
    for ((index, node) in nodes.withIndex()) {
        val inputFilters = node.inputs.map { lowerInput(it, memo) }
        // feTile (issue #215) needs its INPUT node's resolved subregion as the
        // source tile; every other op takes its own subregion as a crop.
        val tileSrc =
            if (node.op is RenderEffectSpec.Tile) {
                val producer = node.inputs.firstOrNull() as? FilterInputSpec.Node
                producer?.let { nodes[it.index].subregion } ?: effect.region ?: bounds
            } else {
                null
            }
        memo[index] = skiaImageFilterFor(node.op, inputFilters, node.subregion, tileSrc, effect.region ?: bounds)
    }
    val composed = memo[nodes.size - 1]

    if (composed == null) {
        // The whole chain lowered to a pass-through (e.g. a single disabled
        // blur/morphology reading SourceGraphic): draw unfiltered, preserving
        // the pre-#196 disable-guard behaviour exactly.
        scope.drawChildren()
        return
    }

    val skCanvas = scope.drawContext.canvas.skiaCanvas
    val skiaPaint =
        SkiaPaint().apply {
            setAlphaf(opacity)
            imageFilter = composed
        }
    val skiaRect =
        SkiaRect.makeLTRB(
            l = bounds.x,
            t = bounds.y,
            r = bounds.x + bounds.width,
            b = bounds.y + bounds.height,
        )
    skCanvas.saveLayer(skiaRect, skiaPaint)
    try {
        scope.drawChildren()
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

/**
 * Lower one graph node's op to a Skia `ImageFilter`, consuming [input] (`null`
 * = the layer source). Returns [input] itself (a PASS-THROUGH) for the SVG
 * disable cases: blur with σ ≤ 0 and morphology with any radius ≤ 0.
 */
private fun skiaImageFilterFor(
    spec: RenderEffectSpec,
    inputs: List<ImageFilter?>,
    subregion: Rect?,
    tileSrc: Rect?,
    region: Rect,
): ImageFilter? {
    // Every current single-input op reads the first resolved input; the
    // multi-input arms below index further entries. An absent entry means
    // the layer source (Skia's null-input convention).
    val input = inputs.firstOrNull()
    // The primitive subregion (F3, SVG §15.7.5) becomes the factory's crop
    // rect: Skia crops both the op's sampling and its output to it.
    val crop = subregion?.toIRect()
    return when (spec) {
        is RenderEffectSpec.Blur -> {
            // SVG spec: feGaussianBlur with σ ≤ 0 disables the filter — pass
            // the input through unchanged. Guard before handing to Skia, which
            // rejects σ ≤ 0 with a native nullptr crash.
            if (spec.radius <= 0f) {
                input
            } else {
                ImageFilter.makeBlur(
                    sigmaX = spec.radius,
                    sigmaY = spec.radius,
                    mode = FilterTileMode.DECAL,
                    input = input,
                    crop = crop,
                )
            }
        }

        is RenderEffectSpec.DropShadow -> {
            // Clamp sigma to a small positive value: Skia rejects σ ≤ 0 but
            // feDropShadow with stdDeviation=0 should still render an unblurred shadow.
            val sigma = spec.radius.coerceAtLeast(0.001f)
            ImageFilter.makeDropShadow(
                dx = spec.dx,
                dy = spec.dy,
                sigmaX = sigma,
                sigmaY = sigma,
                color = spec.color.toArgb(),
                input = input,
                crop = crop,
            )
        }

        is RenderEffectSpec.Flood -> {
            // Inside a chain (the single-node case is fast-pathed in
            // renderWithEffect), feFlood becomes a constant-colour shader node.
            // The primitive subregion (F3) bounds the flood; without one the
            // shader fills the whole layer clip (the filter region).
            ImageFilter.makeShader(Shader.makeColor(spec.color.toArgb()), crop = crop)
        }

        is RenderEffectSpec.ColorMatrix -> {
            // Apply the expanded 20-float RGBA matrix as a Skia color filter.
            // org.jetbrains.skia.ColorMatrix has no vararg constructor; build
            // it from the FloatArray (its primary constructor), not via spread.
            ImageFilter.makeColorFilter(
                ColorFilter.makeMatrix(ColorMatrix(spec.matrix.toFloatArray())),
                input,
                crop,
            )
        }

        is RenderEffectSpec.ComponentTransfer -> {
            // Apply the four per-channel 256-entry LUTs as a Skia table color
            // filter. NOTE the makeTableARGB argument order is A, R, G, B.
            ImageFilter.makeColorFilter(
                ColorFilter.makeTableARGB(
                    spec.tableA.toByteLut(),
                    spec.tableR.toByteLut(),
                    spec.tableG.toByteLut(),
                    spec.tableB.toByteLut(),
                ),
                input,
                crop,
            )
        }

        is RenderEffectSpec.Offset -> {
            // Pure translation: shift the input by (dx, dy).
            ImageFilter.makeOffset(spec.dx, spec.dy, input, crop)
        }

        is RenderEffectSpec.Morphology -> {
            // SVG spec §15.21: a non-positive radius disables the filter — pass
            // the input through unchanged (mirrors the Blur σ ≤ 0 guard).
            if (spec.rx <= 0f || spec.ry <= 0f) {
                input
            } else {
                // Geometric erode/dilate by the kernel radius. Branch the
                // operator exhaustively (no `else`).
                when (spec.operator) {
                    is MorphologyOperator.Erode -> ImageFilter.makeErode(spec.rx, spec.ry, input, crop)
                    is MorphologyOperator.Dilate -> ImageFilter.makeDilate(spec.rx, spec.ry, input, crop)
                }
            }
        }

        is RenderEffectSpec.ConvolveMatrix -> {
            // Spatial convolution by the kernel. The `disabled` (in-error) case
            // never reaches here — renderWithEffect suppresses the whole
            // element first (SVG §15.18 in-error semantics).
            // gain = 1 / divisor (Skia's gain is the post-convolution normalisation
            // factor — the reciprocal of SVG's divisor).
            // convolveAlpha = !preserveAlpha: Skia's convolveAlpha=true means the
            // kernel IS applied to alpha; SVG's preserveAlpha=true means it is NOT.
            // NOTE (known limitation): Skia applies the bias on the premultiplied surface;
            // SVG §15.18 defines it on unpremultiplied values → non-zero bias
            // diverges from resvg (see RenderEffectSpec limitations).
            // Branch edgeMode exhaustively (no `else`).
            ImageFilter.makeMatrixConvolution(
                kernelW = spec.orderX,
                kernelH = spec.orderY,
                kernel = spec.kernel.toFloatArray(),
                gain = 1f / spec.divisor,
                bias = spec.bias,
                offsetX = spec.targetX,
                offsetY = spec.targetY,
                tileMode =
                    when (spec.edgeMode) {
                        is ConvolveEdgeMode.Duplicate -> FilterTileMode.CLAMP
                        is ConvolveEdgeMode.Wrap -> FilterTileMode.REPEAT
                        is ConvolveEdgeMode.None -> FilterTileMode.DECAL
                    },
                convolveAlpha = !spec.preserveAlpha,
                input = input,
                crop = crop,
            )
        }

        is RenderEffectSpec.Blend -> {
            // feBlend (issue #207): blend in (fg) over in2 (bg) with the CSS
            // blend mode. Skia's makeBlend draws fg onto bg with the mode.
            ImageFilter.makeBlend(
                blendMode = skiaBlendModeFor(spec.mode),
                bg = inputs.getOrNull(1),
                fg = input,
                crop = crop,
            )
        }

        is RenderEffectSpec.Composite -> {
            // feComposite (issue #208): Porter-Duff via makeBlend; arithmetic
            // via makeArithmetic. Skia's arithmetic formula
            // k1·fg·bg + k2·fg + k3·bg + k4 matches SVG §15.13 with fg = in
            // (i1) and bg = in2 (i2); enforcePMColor applies the spec's
            // premultiplied [0, 1] clamp.
            when (spec.operator) {
                CompositeOperator.Arithmetic -> {
                    ImageFilter.makeArithmetic(
                        k1 = spec.k1,
                        k2 = spec.k2,
                        k3 = spec.k3,
                        k4 = spec.k4,
                        enforcePMColor = true,
                        bg = inputs.getOrNull(1),
                        fg = input,
                        crop = crop,
                    )
                }

                CompositeOperator.Over,
                CompositeOperator.In,
                CompositeOperator.Out,
                CompositeOperator.Atop,
                CompositeOperator.Xor,
                -> {
                    ImageFilter.makeBlend(
                        blendMode = skiaPorterDuffFor(spec.operator),
                        bg = inputs.getOrNull(1),
                        fg = input,
                        crop = crop,
                    )
                }
            }
        }

        RenderEffectSpec.Merge -> {
            // feMerge (issue #209): stack all inputs bottom-to-top with over.
            // Skia draws the array in order — first entry first — which is
            // exactly SVG's first-feMergeNode-at-the-bottom document order.
            ImageFilter.makeMerge(inputs.toTypedArray(), crop)
        }

        is RenderEffectSpec.DisplacementMap -> {
            // feDisplacementMap (issue #211): displacement = in2 drives the
            // per-pixel offset of color = in.
            ImageFilter.makeDisplacementMap(
                x = skiaColorChannelFor(spec.xChannelSelector),
                y = skiaColorChannelFor(spec.yChannelSelector),
                scale = spec.scale,
                displacement = inputs.getOrNull(1),
                color = input,
                crop = crop,
            )
        }

        RenderEffectSpec.Tile -> {
            // feTile (issue #215): tile the input's subregion (src) across this
            // node's own subregion (dst), each falling back to the filter region.
            val src = tileSrc ?: region
            val dst = subregion ?: region
            ImageFilter.makeTile(
                src = SkiaRect.makeXYWH(src.x, src.y, src.width, src.height),
                dst = SkiaRect.makeXYWH(dst.x, dst.y, dst.width, dst.height),
                input = input,
            )
        }
    }
}

/** Round a user-space rect outward to the integer crop rect Skia's factories take. */
private fun Rect.toIRect(): IRect =
    IRect.makeLTRB(
        kotlin.math.floor(x).toInt(),
        kotlin.math.floor(y).toInt(),
        kotlin.math.ceil(x + width).toInt(),
        kotlin.math.ceil(y + height).toInt(),
    )

/** Map the shared core [BlendMode] to Skia's blend-mode enum for feBlend. */
private fun skiaBlendModeFor(mode: BlendMode): org.jetbrains.skia.BlendMode =
    when (mode) {
        BlendMode.Normal -> org.jetbrains.skia.BlendMode.SRC_OVER
        BlendMode.Multiply -> org.jetbrains.skia.BlendMode.MULTIPLY
        BlendMode.Screen -> org.jetbrains.skia.BlendMode.SCREEN
        BlendMode.Overlay -> org.jetbrains.skia.BlendMode.OVERLAY
        BlendMode.Darken -> org.jetbrains.skia.BlendMode.DARKEN
        BlendMode.Lighten -> org.jetbrains.skia.BlendMode.LIGHTEN
        BlendMode.ColorDodge -> org.jetbrains.skia.BlendMode.COLOR_DODGE
        BlendMode.ColorBurn -> org.jetbrains.skia.BlendMode.COLOR_BURN
        BlendMode.HardLight -> org.jetbrains.skia.BlendMode.HARD_LIGHT
        BlendMode.SoftLight -> org.jetbrains.skia.BlendMode.SOFT_LIGHT
        BlendMode.Difference -> org.jetbrains.skia.BlendMode.DIFFERENCE
        BlendMode.Exclusion -> org.jetbrains.skia.BlendMode.EXCLUSION
        BlendMode.Hue -> org.jetbrains.skia.BlendMode.HUE
        BlendMode.Saturation -> org.jetbrains.skia.BlendMode.SATURATION
        BlendMode.Color -> org.jetbrains.skia.BlendMode.COLOR
        BlendMode.Luminosity -> org.jetbrains.skia.BlendMode.LUMINOSITY
    }

/** Map a Porter-Duff [CompositeOperator] to Skia's blend-mode enum (feComposite). */
private fun skiaPorterDuffFor(operator: CompositeOperator): org.jetbrains.skia.BlendMode =
    when (operator) {
        CompositeOperator.Over -> org.jetbrains.skia.BlendMode.SRC_OVER
        CompositeOperator.In -> org.jetbrains.skia.BlendMode.SRC_IN
        CompositeOperator.Out -> org.jetbrains.skia.BlendMode.SRC_OUT
        CompositeOperator.Atop -> org.jetbrains.skia.BlendMode.SRC_ATOP
        CompositeOperator.Xor -> org.jetbrains.skia.BlendMode.XOR
        CompositeOperator.Arithmetic -> error("arithmetic lowers via makeArithmetic, not a blend mode")
    }

/** Map a [DisplacementChannel] to Skia's [ColorChannel] (feDisplacementMap). */
private fun skiaColorChannelFor(channel: DisplacementChannel): ColorChannel =
    when (channel) {
        DisplacementChannel.R -> ColorChannel.R
        DisplacementChannel.G -> ColorChannel.G
        DisplacementChannel.B -> ColorChannel.B
        DisplacementChannel.A -> ColorChannel.A
    }

/**
 * Boundary conversion: pack a 256-entry 0..255 [RenderEffectSpec.ComponentTransfer]
 * LUT into the `ByteArray` that `ColorFilter.makeTableARGB` expects. The `Int`
 * LUT lives in core (value-comparable, platform-neutral); the `ByteArray` is a
 * Skia-only representation, so the conversion stays at this render boundary.
 */
private fun List<Int>.toByteLut(): ByteArray = ByteArray(256) { this[it].toByte() }
