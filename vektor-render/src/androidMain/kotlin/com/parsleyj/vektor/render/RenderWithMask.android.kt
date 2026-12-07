package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.MaskType

/** Rec. 709 luma weights (SVG 1.1 section 16.6.3) that turn colour into the luminance mask alpha. */
private const val LUMA_RED_WEIGHT: Float = 0.2125f
private const val LUMA_GREEN_WEIGHT: Float = 0.7154f
private const val LUMA_BLUE_WEIGHT: Float = 0.0721f

/** Bitmap.copy mutability: Java's `copy(Config, Boolean)` takes no named arguments. */
private const val MUTABLE_COPY: Boolean = true

/**
 * {@inheritDoc}
 *
 * **Android implementation:** two ARGB8888 offscreen bitmaps produce the
 * per-pixel coverage blend via CPU pixel operations.
 *
 * 1. Record [drawMaskedContent] into a bitmap sized to [region].
 * 2. Record [drawMaskContent] into a second bitmap, then derive coverage:
 *    - [MaskType.LUMINANCE]: **two-pass** to achieve SVG §16.6.3-correct
 *      `luma(C) × alpha`:
 *      - Pass 1 — `ColorMatrixColorFilter` (A-out = 0.2125R + 0.7154G +
 *        0.0721B, all other channels zero) extracts `luma(C)` into the
 *        alpha channel of `lumaBitmap`. Android's filter operates on
 *        **non-premultiplied** color, so the original mask alpha is
 *        discarded here.
 *      - Pass 2 — DST_IN `lumaBitmap` with the original `maskBitmap`
 *        restores the alpha factor, giving per-pixel
 *        `alpha = luma(C) × original_mask_alpha`.
 *    - [MaskType.ALPHA]: single DST_IN pass; mask bitmap's alpha is used
 *      directly, no color filter.
 * 3. DST_IN the coverage bitmap against the masked-content bitmap, then
 *    composite the result into [scope] at the [region] origin.
 *
 * **Gotcha (performance):** all pixel operations are CPU-side. This is
 * slower than the Skiko `saveLayer` path. Hardware-accelerated mask
 * rendering via a `RenderNode` is a future improvement (issue #229).
 *
 * **Gotcha (gradient mask content):** same linearization caveat as the
 * Skiko path — gradient mask content rendered via `linearLightStops`
 * diverges from the resvg oracle at ~89–94 SSIM. See ADR-0014.
 */
internal actual fun renderWithMask(
    scope: DrawScope,
    region: Rect,
    maskType: MaskType,
    drawMaskContent: DrawScope.() -> Unit,
    drawMaskedContent: DrawScope.() -> Unit,
) {
    val geom = effectLayerGeometry(region)
    val w = geom.bitmapWidth
    val h = geom.bitmapHeight
    val recordDx = geom.recordDx
    val recordDy = geom.recordDy

    // Step 1: render masked content into an offscreen bitmap.
    val maskedBitmap = recordIntoOffscreenBitmap(scope, w, h, recordDx, recordDy) { drawMaskedContent() }

    // Step 2: render mask content into an offscreen bitmap.
    val maskBitmap = recordIntoOffscreenBitmap(scope, w, h, recordDx, recordDy) { drawMaskContent() }

    // Step 2b: derive mask coverage from the mask bitmap.
    val maskAndroidBitmap = maskBitmap.asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, MUTABLE_COPY)
    val dstInPaint =
        android.graphics.Paint().apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        }
    when (maskType) {
        MaskType.LUMINANCE -> {
            // Pass 1: apply luma matrix to extract luma(C) into the alpha channel.
            // ColorMatrix (4×5, row-major R/G/B/A rows × R/G/B/A/bias cols):
            //   R-out = 0, G-out = 0, B-out = 0,
            //   A-out = 0.2125R + 0.7154G + 0.0721B  (sRGB luma, SVG §16.6.3).
            // Note: ColorMatrixColorFilter operates on non-premultiplied color, so
            // the A-out row computes luma(C) but discards the original alpha.
            val lumaMatrix =
                android.graphics.ColorMatrix(
                    floatArrayOf(
                        0f,
                        0f,
                        0f,
                        0f,
                        0f, // R-out = 0
                        0f,
                        0f,
                        0f,
                        0f,
                        0f, // G-out = 0
                        0f,
                        0f,
                        0f,
                        0f,
                        0f, // B-out = 0
                        LUMA_RED_WEIGHT,
                        LUMA_GREEN_WEIGHT,
                        LUMA_BLUE_WEIGHT,
                        0f,
                        0f, // A-out = luma(C)
                    ),
                )
            val lumaFilterPaint =
                android.graphics.Paint().apply {
                    colorFilter = android.graphics.ColorMatrixColorFilter(lumaMatrix)
                }
            val lumaBitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val lumaCanvas = android.graphics.Canvas(lumaBitmap)
            lumaCanvas.drawBitmap(maskAndroidBitmap, 0f, 0f, lumaFilterPaint)
            // Pass 2: DST_IN lumaBitmap with the original maskBitmap to restore the alpha factor.
            // After this pass, lumaBitmap.alpha = luma(C) × original_mask_alpha — the
            // SVG §16.6.3-correct coverage.
            lumaCanvas.drawBitmap(maskAndroidBitmap, 0f, 0f, dstInPaint)
            // Step 3 (LUMINANCE): composite masked content with DST_IN against the coverage bitmap.
            val maskedAndroidBitmap = maskedBitmap.asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, MUTABLE_COPY)
            val resultCanvas = android.graphics.Canvas(maskedAndroidBitmap)
            resultCanvas.drawBitmap(lumaBitmap, 0f, 0f, dstInPaint)
            compositeAndroidBitmapAt(scope, region, maskedAndroidBitmap)
        }

        MaskType.ALPHA -> {
            // Step 3 (ALPHA): composite masked content with DST_IN against the raw mask alpha.
            val maskedAndroidBitmap = maskedBitmap.asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, MUTABLE_COPY)
            val resultCanvas = android.graphics.Canvas(maskedAndroidBitmap)
            resultCanvas.drawBitmap(maskAndroidBitmap, 0f, 0f, dstInPaint)
            compositeAndroidBitmapAt(scope, region, maskedAndroidBitmap)
        }
    }
}

/**
 * Record [draw] into a fresh [ImageBitmap] of [w] × [h] pixels, with a
 * `translate([recordDx], [recordDy])` applied so that content at local-space
 * origin maps to bitmap-pixel (0,0). Inherits [scope]'s density and layout
 * direction so text/px scaling is consistent with the host draw scope.
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun recordIntoOffscreenBitmap(
    scope: DrawScope,
    w: Int,
    h: Int,
    recordDx: Float,
    recordDy: Float,
    draw: DrawScope.() -> Unit,
): ImageBitmap {
    val bitmap = ImageBitmap(w, h, ImageBitmapConfig.Argb8888)
    CanvasDrawScope().draw(
        density = scope.drawContext.density,
        layoutDirection = scope.layoutDirection,
        canvas = Canvas(bitmap),
        size = Size(w.toFloat(), h.toFloat()),
    ) {
        translate(recordDx, recordDy) { draw() }
    }
    return bitmap
}

/**
 * Draw [bitmap] into [scope] translated to the [region] origin (bitmap-local
 * coordinates start at (0,0) but represent content at ([region].x, [region].y)).
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun compositeAndroidBitmapAt(
    scope: DrawScope,
    region: Rect,
    bitmap: android.graphics.Bitmap,
) {
    scope.drawContext.canvas.nativeCanvas
        .drawBitmap(bitmap, region.x, region.y, null)
}
