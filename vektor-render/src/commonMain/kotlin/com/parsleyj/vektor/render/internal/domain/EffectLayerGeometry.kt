package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.geometry.Rect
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
 * Largest area, in device pixels, of an effect layer's backing store
 * (8 Mpx, 32 MiB of ARGB_8888 per bitmap). The offscreen tiers hold up to four
 * such bitmaps at once, so this bounds peak memory.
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
 * radii) are converted with [deviceX], [deviceY] or [deviceIsotropic].
 *
 * @property recordDx   X translate applied inside the recording scope (`-bounds.x`, user units).
 * @property recordDy   Y translate applied inside the recording scope (`-bounds.y`, user units).
 * @property compositeDx X offset for drawing the finished layer back (`+bounds.x`, user units).
 * @property compositeDy Y offset for drawing the finished layer back (`+bounds.y`, user units).
 * @property bitmapWidth  Pixel width of the backing bitmap / RenderNode (ceiling of `bounds.width * scaleX`, ≥ 1).
 * @property bitmapHeight Pixel height of the backing bitmap / RenderNode (ceiling of `bounds.height * scaleY`, ≥ 1).
 * @property scaleX Device pixels per user unit on the X axis, after the [EFFECT_LAYER_MAX_PIXELS] cap.
 * @property scaleY Device pixels per user unit on the Y axis, after the [EFFECT_LAYER_MAX_PIXELS] cap.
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
)

/**
 * Compute the [EffectLayerGeometry] for an effect layer covering [bounds], drawn
 * at [scaleX] × [scaleY] device pixels per user unit (the canvas matrix scale).
 *
 * The requested scale is clamped by [effectLayerScaleCap]; a non-finite or
 * non-positive scale is treated as 1. At scale 1 the result is the same as before
 * device-resolution layers existed.
 *
 * Pure: no platform types, safe to call from commonTest.
 */
internal fun effectLayerGeometry(
    bounds: Rect,
    scaleX: Float = 1f,
    scaleY: Float = 1f,
): EffectLayerGeometry {
    val cap = effectLayerScaleCap(bounds)
    val sx = min(sanitizeEffectScale(scaleX), cap)
    val sy = min(sanitizeEffectScale(scaleY), cap)
    return EffectLayerGeometry(
        recordDx = -bounds.x,
        recordDy = -bounds.y,
        compositeDx = bounds.x,
        compositeDy = bounds.y,
        bitmapWidth = max(1, ceil(bounds.width * sx).toInt()),
        bitmapHeight = max(1, ceil(bounds.height * sy).toInt()),
        scaleX = sx,
        scaleY = sy,
    )
}

/**
 * Largest uniform device scale for a layer covering [bounds] that keeps its
 * backing store within [EFFECT_LAYER_MAX_EDGE_PX] and [EFFECT_LAYER_MAX_PIXELS].
 *
 * Never below 1: a layer that is already larger than the cap at scale 1 keeps
 * its scale-1 size, so the cap only limits upscaling.
 *
 * Pure: no platform types, safe to call from commonTest.
 */
internal fun effectLayerScaleCap(bounds: Rect): Float {
    val width = max(bounds.width, 1f)
    val height = max(bounds.height, 1f)
    val edgeCap = EFFECT_LAYER_MAX_EDGE_PX / max(width, height)
    val areaCap = sqrt(EFFECT_LAYER_MAX_PIXELS / (width * height))
    return max(1f, min(edgeCap, areaCap))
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
): Float = sqrt(a * a + b * b)

/** Converts a horizontal user-unit length (blur σ, offset dx, morphology rx) to device pixels. */
internal fun EffectLayerGeometry.deviceX(userLength: Float): Float = userLength * scaleX

/** Converts a vertical user-unit length (blur σ, offset dy, morphology ry) to device pixels. */
internal fun EffectLayerGeometry.deviceY(userLength: Float): Float = userLength * scaleY

/**
 * Converts a user-unit length that has no axis (a mask-filter radius) to device
 * pixels, using the geometric mean of the two axis scales.
 */
internal fun EffectLayerGeometry.deviceIsotropic(userLength: Float): Float = userLength * sqrt(scaleX * scaleY)

/** A requested scale that is not finite and positive falls back to 1. */
private fun sanitizeEffectScale(scale: Float): Float =
    when {
        scale.isFinite() && scale > 0f -> scale
        else -> 1f
    }
