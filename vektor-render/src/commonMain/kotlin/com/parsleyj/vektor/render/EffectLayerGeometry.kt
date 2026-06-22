package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.geometry.Rect
import kotlin.math.ceil
import kotlin.math.max

/**
 * The coordinate geometry for recording and compositing an effect layer.
 *
 * When `renderWithEffect` is called, the current canvas is already in
 * container-local space (the caller has applied the CTM). Children draw at
 * their container-local coordinates, and [bounds] is expressed in that same
 * space — its origin `(bounds.x, bounds.y)` is generally NOT `(0, 0)`.
 *
 * To capture children faithfully inside a fixed-size bitmap / RenderNode:
 * 1. **Before** calling `drawChildren()`, translate the recording canvas by
 *    `(recordDx, recordDy)` so that a child at container-local `(cx, cy)`
 *    lands at bitmap-local `(cx - bounds.x, cy - bounds.y)` — well within
 *    the `[0..bitmapWidth] × [0..bitmapHeight]` region.
 * 2. **After** recording, draw the bitmap / node back into the outer canvas
 *    at offset `(compositeDx, compositeDy)` to restore the container-local
 *    position exactly. Apply this offset ONCE — do not also shift via
 *    `setPosition` AND `compositeAt`.
 *
 * @property recordDx   X translate applied inside the recording scope (`-bounds.x`).
 * @property recordDy   Y translate applied inside the recording scope (`-bounds.y`).
 * @property compositeDx X offset for drawing the finished layer back (`+bounds.x`).
 * @property compositeDy Y offset for drawing the finished layer back (`+bounds.y`).
 * @property bitmapWidth  Pixel width of the backing bitmap / RenderNode (ceiling of `bounds.width`, ≥ 1).
 * @property bitmapHeight Pixel height of the backing bitmap / RenderNode (ceiling of `bounds.height`, ≥ 1).
 */
internal data class EffectLayerGeometry(
    val recordDx: Float,
    val recordDy: Float,
    val compositeDx: Float,
    val compositeDy: Float,
    val bitmapWidth: Int,
    val bitmapHeight: Int,
)

/**
 * Compute the [EffectLayerGeometry] for an effect layer covering [bounds].
 *
 * Pure: no platform types, safe to call from commonTest.
 */
internal fun effectLayerGeometry(bounds: Rect): EffectLayerGeometry =
    EffectLayerGeometry(
        recordDx = -bounds.x,
        recordDy = -bounds.y,
        compositeDx = bounds.x,
        compositeDy = bounds.y,
        bitmapWidth = max(1, ceil(bounds.width).toInt()),
        bitmapHeight = max(1, ceil(bounds.height).toInt()),
    )
