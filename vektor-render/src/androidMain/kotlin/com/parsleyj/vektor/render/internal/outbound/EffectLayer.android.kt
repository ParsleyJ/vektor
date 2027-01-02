package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.render.internal.domain.EffectLayerGeometry
import com.parsleyj.vektor.render.internal.domain.ShadowGeometry
import com.parsleyj.vektor.render.internal.domain.canvasAxisScale
import com.parsleyj.vektor.render.internal.domain.effectLayerGeometry
import com.parsleyj.vektor.render.internal.domain.grownByEffect
import com.parsleyj.vektor.render.internal.domain.sanitizeEffectScale
import kotlin.math.abs
import kotlin.math.max

/** A clip that reaches so far has met the end of `Int`, so its real edge isn't known. */
private const val LARGEST_CLIP_EDGE: Int = 1 shl 30

/**
 * Layer geometry for [bounds] at the device scale of [scope]'s current canvas
 * matrix, so the backing bitmap or `RenderNode` is allocated at device
 * resolution rather than one pixel per user unit. A layer over the limit is cut to what the
 * canvas can show (see [effectLayerGeometry]); a blur of [sigmaX] × [sigmaY] and its [shadow],
 * in user units, get the pixels around that part that they read.
 *
 * **Gotcha:** a hardware canvas only knows the size of the `RenderNode` it records. A node that
 * doesn't clip shows what is drawn outside too, but nothing of a layer that was cut.
 *
 * Shared by the effect and mask tiers. A file-level `internal fun`, not a
 * member, so both `.android.kt` files use the same derivation.
 */
internal fun deviceEffectLayerGeometry(
    scope: DrawScope,
    bounds: Rect,
    sigmaX: Float = 0f,
    sigmaY: Float = 0f,
    shadow: ShadowGeometry? = null,
): EffectLayerGeometry {
    val canvas = scope.drawContext.canvas.nativeCanvas
    val matrix = scope.drawContext.canvas.deviceMatrix()
    val scaleX = sanitizeEffectScale(scale = canvasAxisScale(a = matrix.a, b = matrix.b))
    val scaleY = sanitizeEffectScale(scale = canvasAxisScale(a = matrix.c, b = matrix.d))
    val needed =
        visiblePixels(canvas = canvas, scaleX = scaleX, scaleY = scaleY)?.grownByEffect(
            sigmaX = sigmaX * scaleX,
            sigmaY = sigmaY * scaleY,
            shadowDx = (shadow?.dx ?: 0f) * scaleX,
            shadowDy = (shadow?.dy ?: 0f) * scaleY,
        )
    return effectLayerGeometry(
        bounds = bounds,
        scaleX = scaleX,
        scaleY = scaleY,
        visible =
            needed?.let {
                Rect(
                    x = it.x / scaleX,
                    y = it.y / scaleY,
                    width = it.width / scaleX,
                    height =
                        it.height / scaleY,
                )
            },
    )
}

/**
 * The part of [canvas] that can be seen, with a pixel around it, in pixels of [scaleX] × [scaleY] per user unit;
 * `null` where it isn't known. The clip comes in whole numbers, so it is asked for in pixels: a user unit can be
 * as large as the canvas.
 */
private fun visiblePixels(
    canvas: android.graphics.Canvas,
    scaleX: Float,
    scaleY: Float,
): Rect? {
    val clip = android.graphics.Rect()
    canvas.save()
    canvas.scale(1f / scaleX, 1f / scaleY)
    canvas.getClipBounds(clip)
    canvas.restore()
    val farthest =
        max(
            a = max(a = abs(n = clip.left), b = abs(n = clip.right)),
            b = max(a = abs(n = clip.top), b = abs(n = clip.bottom)),
        )
    return if (farthest in 0..LARGEST_CLIP_EDGE) {
        Rect(
            x = clip.left.toFloat(),
            y = clip.top.toFloat(),
            width = clip.width().toFloat(),
            height = clip.height().toFloat(),
        )
    } else {
        null
    }
}

/**
 * Records [drawContent] into [target], sized to [geom]'s device-pixel extent.
 *
 * The recording is scaled by the device scale about the origin, then translated
 * by the user-unit record offset, so the children land at their device-resolution
 * bitmap-local position (see [EffectLayerGeometry]).
 */
internal fun drawEffectLayerContent(
    scope: DrawScope,
    geom: EffectLayerGeometry,
    target: Canvas,
    drawContent: DrawScope.() -> Unit,
) {
    CanvasDrawScope().draw(
        density = scope.drawContext.density,
        layoutDirection = scope.layoutDirection,
        canvas = target,
        size = Size(width = geom.bitmapWidth.toFloat(), height = geom.bitmapHeight.toFloat()),
    ) {
        scale(scaleX = geom.scaleX, scaleY = geom.scaleY, pivot = Offset.Zero) {
            translate(left = geom.recordDx, top = geom.recordDy) {
                drawContent()
            }
        }
    }
}

/**
 * Runs [draw] with the origin of the finished layer at its layout position in [scope]'s canvas:
 * translated by the user-unit composite offset, then scaled by the inverse device scale so that
 * the device-resolution layer maps 1:1 to device pixels.
 */
internal inline fun drawEffectLayer(
    scope: DrawScope,
    geom: EffectLayerGeometry,
    draw: (android.graphics.Canvas) -> Unit,
) {
    val canvas = scope.drawContext.canvas.nativeCanvas
    canvas.save()
    canvas.translate(geom.compositeDx, geom.compositeDy)
    canvas.scale(1f / geom.scaleX, 1f / geom.scaleY)
    draw(canvas)
    canvas.restore()
}
