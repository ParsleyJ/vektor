package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.FilterInputSpec
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.FilterTileMode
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
    val soleOp = nodes.singleOrNull()?.op
    if (soleOp is RenderEffectSpec.Flood) {
        val skCanvas = scope.drawContext.canvas.skiaCanvas
        val c = soleOp.color
        val floodPaint =
            SkiaPaint().apply {
                color = Color.Resolved(c.r, c.g, c.b, c.a * opacity).toArgb()
            }
        val floodRect =
            SkiaRect.makeLTRB(
                l = bounds.x,
                t = bounds.y,
                r = bounds.x + bounds.width,
                b = bounds.y + bounds.height,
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
        val inputFilter = node.inputs.firstOrNull()?.let { lowerInput(it, memo) }
        memo[index] = skiaImageFilterFor(node.op, inputFilter)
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
    input: ImageFilter?,
): ImageFilter? =
    when (spec) {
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
                    crop = null,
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
                crop = null,
            )
        }

        is RenderEffectSpec.Flood -> {
            // Inside a chain (the single-node case is fast-pathed in
            // renderWithEffect), feFlood becomes a constant-colour shader node.
            // The shader fills the whole layer clip — the closest approximation
            // of the default filter region until explicit subregions land (F3).
            ImageFilter.makeShader(Shader.makeColor(spec.color.toArgb()), crop = null)
        }

        is RenderEffectSpec.ColorMatrix -> {
            // Apply the expanded 20-float RGBA matrix as a Skia color filter.
            // org.jetbrains.skia.ColorMatrix has no vararg constructor; build
            // it from the FloatArray (its primary constructor), not via spread.
            ImageFilter.makeColorFilter(
                ColorFilter.makeMatrix(ColorMatrix(spec.matrix.toFloatArray())),
                input,
                null,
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
                null,
            )
        }

        is RenderEffectSpec.Offset -> {
            // Pure translation: shift the input by (dx, dy).
            ImageFilter.makeOffset(spec.dx, spec.dy, input, null)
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
                    is MorphologyOperator.Erode -> ImageFilter.makeErode(spec.rx, spec.ry, input, null)
                    is MorphologyOperator.Dilate -> ImageFilter.makeDilate(spec.rx, spec.ry, input, null)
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
                crop = null,
            )
        }
    }

/**
 * Boundary conversion: pack a 256-entry 0..255 [RenderEffectSpec.ComponentTransfer]
 * LUT into the `ByteArray` that `ColorFilter.makeTableARGB` expects. The `Int`
 * LUT lives in core (value-comparable, platform-neutral); the `ByteArray` is a
 * Skia-only representation, so the conversion stays at this render boundary.
 */
private fun List<Int>.toByteLut(): ByteArray = ByteArray(256) { this[it].toByte() }
