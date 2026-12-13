package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.MaskType
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.Rect as SkiaRect

/**
 * {@inheritDoc}
 *
 * **Skiko implementation:** two nested `saveLayer` calls produce the
 * per-pixel coverage blend in GPU-accelerated sRGB:
 * 1. Outer `saveLayer(regionRect)` — captures masked content; the layer
 *    rect also acts as a soft clip (no explicit `clipRect` needed).
 * 2. [drawMaskedContent] is drawn into the outer layer.
 * 3. Inner `saveLayer(regionRect, DST_IN paint)` — captures mask coverage.
 *    For [MaskType.LUMINANCE]: `ColorFilter.luma` is applied on the inner
 *    layer paint; for [MaskType.ALPHA]: no color filter.
 * 4. [drawMaskContent] is drawn into the inner layer.
 * 5. Restoring the inner layer composites coverage into the outer layer
 *    via `BlendMode.DST_IN` (outer α × coverage).
 * 6. Restoring the outer layer places the composited result in scope.
 *
 * **Gotcha (LUMINANCE):** `ColorFilter.luma` operates on **premultiplied**
 * sRGB, producing `alpha = luma(C·A) = luma(C)·A`. This gives the
 * SVG §16.6.3-correct coverage (`luma × alpha`) in a single pass. A raw
 * `feColorMatrix` A-out row operating on unpremultiplied color would lose
 * the alpha factor and diverge from the spec for partially-transparent
 * mask content.
 *
 * **Gotcha (gradient mask content):** mask content rendered via
 * `linearLightStops` (required by the paint-server tranche) is linearized
 * before luminance is evaluated; solid and image mask content matches the
 * resvg oracle exactly. See ADR-0014.
 */
internal actual fun renderWithMask(
    scope: DrawScope,
    region: Rect,
    maskType: MaskType,
    drawMaskContent: DrawScope.() -> Unit,
    drawMaskedContent: DrawScope.() -> Unit,
) {
    val skCanvas = scope.drawContext.canvas.skiaCanvas
    val skiaRegion =
        SkiaRect.makeLTRB(
            l = region.x,
            t = region.y,
            r = region.x + region.width,
            b = region.y + region.height,
        )

    // Outer layer: captures the masked content bounded to [region].
    val hostPaint = SkiaPaint()
    skCanvas.saveLayer(skiaRegion, hostPaint)
    try {
        scope.drawMaskedContent()

        // Inner layer: captures the mask coverage and composites it into the
        // outer layer via DST_IN (outer × mask-alpha).
        val maskColorFilter =
            when (maskType) {
                MaskType.LUMINANCE -> {
                    // ColorFilter.luma operates on premultiplied color, yielding
                    // alpha = luma(C·A) = luma(C)·A — the SVG §16.6.3-correct
                    // luminance coverage (luma × alpha).
                    ColorFilter.luma
                }

                MaskType.ALPHA -> {
                    null
                }
            }
        val maskLayerPaint =
            SkiaPaint().apply {
                colorFilter = maskColorFilter
                blendMode = BlendMode.DST_IN
            }
        skCanvas.saveLayer(skiaRegion, maskLayerPaint)
        try {
            scope.drawMaskContent()
        } finally {
            skCanvas.restore()
        }
    } finally {
        skCanvas.restore()
    }
}
