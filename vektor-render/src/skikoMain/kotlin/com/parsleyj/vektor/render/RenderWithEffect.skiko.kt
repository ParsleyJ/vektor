package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.Rect as SkiaRect

/**
 * {@inheritDoc}
 *
 * Skiko path: opens a `saveLayer` with the [effect] baked into an
 * `ImageFilter` and [opacity] set on the layer paint, draws children, then
 * restores — the filter is applied at composite time.
 *
 * **Gotcha:** most [RenderEffectSpec] variants filter the recorded children
 * via a Skia `ImageFilter`. [RenderEffectSpec.Flood] is the exception: it is a
 * GENERATOR that paints the [bounds] rect directly with the flood colour and
 * returns, without opening a `saveLayer` and without calling [drawChildren].
 *
 * **Gotcha:** [RenderEffectSpec.Blur] with σ ≤ 0 disables the effect entirely
 * (the element renders without filtering), per SVG spec. For
 * [RenderEffectSpec.DropShadow] with σ ≤ 0, the shadow is still drawn but
 * unblurred (sigma is clamped to a small positive value to satisfy Skia).
 */
internal actual fun renderWithEffect(
    scope: DrawScope,
    bounds: Rect,
    effect: RenderEffectSpec,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    // Dispatch on the sealed type exhaustively (no `else`) so adding a new
    // subtype breaks here at compile time.
    //
    // SVG spec: feGaussianBlur with σ ≤ 0 disables the filter entirely — the
    // element renders without effect. Guard before handing to Skia, which
    // rejects σ ≤ 0 with a native nullptr crash.
    when (effect) {
        is RenderEffectSpec.Blur -> {
            if (effect.radius <= 0f) {
                scope.drawChildren()
                return
            }
        }

        is RenderEffectSpec.DropShadow -> {
            // σ ≤ 0 clamped in skiaImageFilterFor; no early-out here.
        }

        is RenderEffectSpec.Flood -> {
            // GENERATOR (feFlood, issue #202): fill the bounds rect with the flood
            // colour and DO NOT draw the source — feFlood ignores its input and
            // produces a constant-colour rectangle. The element's group-compositing
            // `opacity` folds into the final alpha (effect.color already carries
            // flood-opacity pre-multiplied; multiply the element opacity on top).
            // This branch does the full work and returns; it never reaches the
            // saveLayer/imageFilter path below (so Flood never hits skiaImageFilterFor).
            val skCanvas = scope.drawContext.canvas.skiaCanvas
            val c = effect.color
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

        is RenderEffectSpec.ColorMatrix -> {
            // Per-pixel colour op; no σ, no disable case.
        }

        is RenderEffectSpec.ComponentTransfer -> {
            // Per-pixel, per-channel op; no σ, no disable case.
        }

        is RenderEffectSpec.Offset -> {
            // Pure translation; no σ, no disable case.
        }

        is RenderEffectSpec.Morphology -> {
            // SVG spec §15.21: a non-positive radius disables the filter — the
            // element renders unchanged. Guard before handing to Skia, which
            // rejects radius ≤ 0 (mirrors the Blur σ ≤ 0 early-out above).
            if (effect.rx <= 0f || effect.ry <= 0f) {
                scope.drawChildren()
                return
            }
        }

        is RenderEffectSpec.ConvolveMatrix -> {
            // SVG spec §15.18: an in-error feConvolveMatrix makes the entire
            // filtered element fully transparent (RGBA 0,0,0,0). Distinct from
            // Blur/Morphology's "disabled = pass-through input" semantics: those
            // disable the *effect* while still rendering the element; an in-error
            // ConvolveMatrix is a filter *error*, so the element is suppressed
            // entirely (nothing is drawn → transparent black region).
            if (effect.disabled) {
                return
            }
        }
    }

    val skCanvas = scope.drawContext.canvas.skiaCanvas
    val skiaPaint =
        SkiaPaint().apply {
            setAlphaf(opacity)
            imageFilter = skiaImageFilterFor(effect)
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

private fun skiaImageFilterFor(spec: RenderEffectSpec): ImageFilter =
    when (spec) {
        is RenderEffectSpec.Blur -> {
            ImageFilter.makeBlur(
                sigmaX = spec.radius,
                sigmaY = spec.radius,
                mode = FilterTileMode.DECAL,
            )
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
            )
        }

        is RenderEffectSpec.Flood -> {
            // Unreachable: feFlood is a GENERATOR that paints the bounds rect
            // directly in renderWithEffect and returns before the saveLayer/
            // imageFilter path. This arm exists only to keep the `when`
            // exhaustive with no `else` — a new RenderEffectSpec subtype will
            // break here at compile time.
            error("feFlood is painted directly in renderWithEffect and never reaches skiaImageFilterFor")
        }

        is RenderEffectSpec.ColorMatrix -> {
            // Apply the expanded 20-float RGBA matrix as a Skia color filter.
            // org.jetbrains.skia.ColorMatrix has no vararg constructor; build
            // it from the FloatArray (its primary constructor), not via spread.
            ImageFilter.makeColorFilter(
                ColorFilter.makeMatrix(ColorMatrix(spec.matrix.toFloatArray())),
                null,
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
                null,
                null,
            )
        }

        is RenderEffectSpec.Offset -> {
            // Pure translation: shift the source by (dx, dy). No input filter,
            // no crop rect.
            ImageFilter.makeOffset(spec.dx, spec.dy, null, null)
        }

        is RenderEffectSpec.Morphology -> {
            // Geometric erode/dilate by the kernel radius. No input filter, no
            // crop rect. Branch the operator exhaustively (no `else`).
            when (spec.operator) {
                is MorphologyOperator.Erode -> ImageFilter.makeErode(spec.rx, spec.ry, null, null)
                is MorphologyOperator.Dilate -> ImageFilter.makeDilate(spec.rx, spec.ry, null, null)
            }
        }

        is RenderEffectSpec.ConvolveMatrix -> {
            // Spatial convolution by the kernel.
            // gain = 1 / divisor (Skia's gain is the post-convolution normalisation
            // factor — the reciprocal of SVG's divisor).
            // convolveAlpha = !preserveAlpha: Skia's convolveAlpha=true means the
            // kernel IS applied to alpha; SVG's preserveAlpha=true means it is NOT.
            // NOTE (known limitation): Skia applies the bias on the premultiplied surface;
            // SVG §15.18 defines it on unpremultiplied values → non-zero bias
            // diverges from resvg (see RenderEffectSpec limitations).
            // No input filter, no crop rect. Branch edgeMode exhaustively (no `else`).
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
                input = null,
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
