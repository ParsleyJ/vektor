package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Longest edge, in device pixels, of an effect layer's backing bitmap or
 * `RenderNode`. Chosen to stay within typical GPU texture limits.
 */
internal const val EFFECT_LAYER_MAX_EDGE_PX: Int = 4096

/**
 * Largest area, in device pixels, of a temporary bitmap or effect layer: 8 Mpx, 32 MiB of
 * ARGB_8888, slightly more than a 4K screen. What needs more is drawn at a lower scale.
 *
 * It holds for the layers of masks and filters, the tiles of patterns and the elements
 * that `feImage` draws. Peak memory has a bound: a filter on the CPU holds two such bitmaps
 * and an `IntArray` of the same size at once, larger by the reach of its blur for a drop
 * shadow, and a mask up to three bitmaps.
 */
internal const val EFFECT_LAYER_MAX_PIXELS: Int = 8_388_608

/**
 * The coordinate geometry for recording and compositing an effect layer.
 *
 * When `renderWithEffect` is called, the current canvas is already in
 * container-local space (the caller has applied the CTM). Children draw at
 * their container-local coordinates, and [bounds] is expressed in that same
 * space — its origin `(bounds.x, bounds.y)` is generally NOT `(0, 0)`.
 *
 * The backing bitmap / RenderNode is allocated at device resolution: each
 * user unit covers [scaleX] × [scaleY] pixels, where the scale is the canvas
 * matrix's scale (see [effectLayerGeometry]). To capture children faithfully:
 * 1. **Recording:** scale the recording canvas by ([scaleX], [scaleY]) about the
 *    origin, then translate by `(recordDx, recordDy)` in user units, so a child
 *    at container-local `(cx, cy)` lands at bitmap-local
 *    `((cx - bounds.x) * scaleX, (cy - bounds.y) * scaleY)`.
 * 2. **Compositing:** draw the bitmap / node back translated by
 *    `(compositeDx, compositeDy)` in user units and then scaled by
 *    `(1 / scaleX, 1 / scaleY)`. The outer CTM cancels the inverse scale, so the
 *    layer lands at its layout position with a 1:1 pixel mapping. Apply this
 *    offset ONCE — do not also shift via `setPosition` AND the composite.
 *
 * Effect parameters given in user units (blur σ, shadow offsets, morphology
 * radii) are converted with [deviceX] and [deviceY], a blur's σ with [blurX] and [blurY].
 *
 * @property recordDx   X translate applied inside the recording scope (`-bounds.x`, user units).
 * @property recordDy   Y translate applied inside the recording scope (`-bounds.y`, user units).
 * @property compositeDx X offset for drawing the finished layer back (`+bounds.x`, user units).
 * @property compositeDy Y offset for drawing the finished layer back (`+bounds.y`, user units).
 * @property bitmapWidth  Pixel width of the backing bitmap / RenderNode (ceiling of `bounds.width * scaleX`, ≥ 1).
 * @property bitmapHeight Pixel height of the backing bitmap / RenderNode (ceiling of `bounds.height * scaleY`, ≥ 1).
 * @property scaleX Device pixels per user unit on the X axis, after the [EFFECT_LAYER_MAX_PIXELS] cap.
 * @property scaleY Device pixels per user unit on the Y axis, after the [EFFECT_LAYER_MAX_PIXELS] cap.
 * @property reductionX Part of the wanted scale that the cap leaves on the X axis; 1 for a layer within the limit.
 * @property reductionY Part of the wanted scale that the cap leaves on the Y axis; 1 for a layer within the limit.
 */
internal data class EffectLayerGeometry(
    val recordDx: Float,
    val recordDy: Float,
    val compositeDx: Float,
    val compositeDy: Float,
    val bitmapWidth: Int,
    val bitmapHeight: Int,
    val scaleX: Float,
    val scaleY: Float,
    val reductionX: Float = 1f,
    val reductionY: Float = 1f,
) {
    /** Whether the layer has fewer pixels than the canvas under it, so drawing it back enlarges it. */
    internal val isReduced: Boolean
        get() = reductionX < 1f || reductionY < 1f
}

/**
 * Compute the [EffectLayerGeometry] for an effect layer covering [bounds], drawn
 * at [scaleX] × [scaleY] device pixels per user unit (the canvas matrix scale).
 * A non-finite or non-positive scale is treated as 1.
 *
 * A layer over the limit ([effectLayerScaleCap]) covers only the part of [bounds] in [visible]:
 * what it has to show, in user units, with what its effect reads around it ([grownByEffect]);
 * `null` when it isn't known. If that part is still over the limit, its scale goes down to the
 * cap. A layer within the limit stays whole, because a smaller bitmap would change the
 * smoothed edges of the curves that it cuts.
 *
 * Pure: no platform types, safe to call from commonTest.
 */
internal fun effectLayerGeometry(
    bounds: Rect,
    scaleX: Float = 1f,
    scaleY: Float = 1f,
    visible: Rect? = null,
): EffectLayerGeometry {
    val wantedX = sanitizeEffectScale(scale = scaleX)
    val wantedY = sanitizeEffectScale(scale = scaleY)
    val area =
        if (visible == null || max(a = wantedX, b = wantedY) <= effectLayerScaleCap(bounds = bounds)) {
            bounds
        } else {
            bounds.partIn(other = visible)
        }
    val cap = effectLayerScaleCap(bounds = area)
    val sx = min(a = wantedX, b = cap)
    val sy = min(a = wantedY, b = cap)
    return EffectLayerGeometry(
        recordDx = -area.x,
        recordDy = -area.y,
        compositeDx = area.x,
        compositeDy = area.y,
        bitmapWidth = max(a = 1, b = ceil(x = area.width * sx).toInt()),
        bitmapHeight = max(a = 1, b = ceil(x = area.height * sy).toInt()),
        scaleX = sx,
        scaleY = sy,
        reductionX = sx / wantedX,
        reductionY = sy / wantedY,
    )
}

/**
 * Largest uniform device scale for a layer covering [bounds] that keeps its
 * backing store within [EFFECT_LAYER_MAX_EDGE_PX] and [EFFECT_LAYER_MAX_PIXELS].
 * Below 1 for a layer that is larger than that at one pixel per user unit.
 *
 * Pure: no platform types, safe to call from commonTest.
 */
internal fun effectLayerScaleCap(bounds: Rect): Float {
    val width = max(a = bounds.width, b = 0f)
    val height = max(a = bounds.height, b = 0f)
    val edgeCap = EFFECT_LAYER_MAX_EDGE_PX / max(a = width, b = height)
    // In Double: the product of two large sides is infinite in Float.
    val areaCap = sqrt(x = EFFECT_LAYER_MAX_PIXELS / (width.toDouble() * height)).toFloat()
    return min(a = edgeCap, b = areaCap)
}

/**
 * Length, in device pixels, of the image of a unit vector under a canvas matrix,
 * given its column ([a], [b]): for the X axis `(MSCALE_X, MSKEW_Y)`, for the Y axis
 * `(MSKEW_X, MSCALE_Y)`.
 *
 * Pure: no platform types, safe to call from commonTest.
 */
internal fun canvasAxisScale(
    a: Float,
    b: Float,
): Float = sqrt(x = a * a + b * b)

/** Converts a horizontal user-unit length (blur σ, offset dx, morphology rx) to device pixels. */
internal fun EffectLayerGeometry.deviceX(userLength: Float): Float = userLength * scaleX

/** Converts a vertical user-unit length (blur σ, offset dy, morphology ry) to device pixels. */
internal fun EffectLayerGeometry.deviceY(userLength: Float): Float = userLength * scaleY

/**
 * Converts a horizontal blur σ to pixels of the layer. One above [MAX_BLUR_SIGMA] counts as that many
 * pixels of the canvas, also in a layer with fewer.
 */
internal fun EffectLayerGeometry.blurX(sigma: Float): Float =
    limitedSigma(sigma = deviceX(userLength = sigma), reduction = reductionX)

/** Converts a vertical blur σ to pixels of the layer, as [blurX] does. */
internal fun EffectLayerGeometry.blurY(sigma: Float): Float =
    limitedSigma(sigma = deviceY(userLength = sigma), reduction = reductionY)

private fun limitedSigma(
    sigma: Float,
    reduction: Float,
): Float = min(a = sigma, b = MAX_BLUR_SIGMA * reduction)

/** A requested scale that is not finite and positive falls back to 1. */
internal fun sanitizeEffectScale(scale: Float): Float =
    when {
        scale.isFinite() && scale > 0f -> scale
        else -> 1f
    }
