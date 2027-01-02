package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

private const val MAX_TILE_PX = 8192

/** Shorter side of the longest tile over the area limit: with [MAX_TILE_PX] it makes [EFFECT_LAYER_MAX_PIXELS]. */
private const val MIN_REDUCED_TILE_PX = EFFECT_LAYER_MAX_PIXELS / MAX_TILE_PX

/** Float noise allowed around a whole number of pixels, in pixels. */
private const val PIXEL_NOISE = 0.01f

/**
 * How one pattern tile maps onto its bitmap, and the bitmap onto the painted shape.
 *
 * @property localMatrix bitmap pixels to the painted shape's user space.
 * @property isOnWholePixels whether each bitmap pixel covers exactly one device
 *   pixel. Smoothing such a tile would only move its colour edges by Float noise.
 *   Both the effective device transform and actual canvas placement must be aligned.
 * @property isReduced whether a side or area limit leaves the bitmap with fewer pixels than the canvas shows.
 */
internal data class PatternTileGeometry(
    val bitmapWidth: Int,
    val bitmapHeight: Int,
    val contentScaleX: Float,
    val contentScaleY: Float,
    val localMatrix: Affine,
    val isOnWholePixels: Boolean,
    val isReduced: Boolean,
)

/**
 * The projected children span the transformed edge lengths before device scaling.
 * For bounding-box units [tileRect] contains fractions; the column lengths of
 * [transform] already include the host dimensions. Fit each edge to the actual
 * pixel count, including rounding, the per-side cap and the area limit. The shader maps that
 * whole bitmap back to the original tile, keeping its repeat period unchanged.
 */
internal fun patternTileGeometry(
    tileRect: Rect,
    transform: Affine,
    deviceTransform: Affine,
    canvasTransform: Affine = deviceTransform,
): PatternTileGeometry {
    val width = tileRect.width * hypot(x = transform.a, y = transform.b)
    val height = tileRect.height * hypot(x = transform.c, y = transform.d)
    val deviceTile = deviceTransform * transform
    val deviceWidth = tileRect.width * hypot(x = deviceTile.a, y = deviceTile.b)
    val deviceHeight = tileRect.height * hypot(x = deviceTile.c, y = deviceTile.d)
    // One more pixel for Float noise would blur a tile that needs no smoothing.
    var bitmapWidth = ceil(x = deviceWidth - PIXEL_NOISE).toInt().coerceIn(minimumValue = 1, maximumValue = MAX_TILE_PX)
    var bitmapHeight =
        ceil(
            x = deviceHeight - PIXEL_NOISE,
        ).toInt().coerceIn(minimumValue = 1, maximumValue = MAX_TILE_PX)
    val exceedsArea = bitmapWidth * bitmapHeight > EFFECT_LAYER_MAX_PIXELS
    val isReduced = deviceWidth > MAX_TILE_PX || deviceHeight > MAX_TILE_PX || exceedsArea
    if (exceedsArea) {
        val evenWidth = sqrt(x = EFFECT_LAYER_MAX_PIXELS.toDouble() * deviceWidth / deviceHeight).toInt()
        bitmapWidth = evenWidth.coerceIn(minimumValue = MIN_REDUCED_TILE_PX, maximumValue = MAX_TILE_PX)
        bitmapHeight = EFFECT_LAYER_MAX_PIXELS / bitmapWidth
    }
    val localMatrix =
        transform *
            Affine.translate(tx = tileRect.x, ty = tileRect.y) *
            Affine.scale(sx = tileRect.width / bitmapWidth, sy = tileRect.height / bitmapHeight)
    return PatternTileGeometry(
        bitmapWidth = bitmapWidth,
        bitmapHeight = bitmapHeight,
        contentScaleX = bitmapWidth / width,
        contentScaleY = bitmapHeight / height,
        localMatrix = localMatrix,
        isOnWholePixels =
            (deviceTransform * localMatrix).isWholePixelMap(width = bitmapWidth, height = bitmapHeight) &&
                (canvasTransform * localMatrix).hasPixelAlignedPlacement(width = bitmapWidth, height = bitmapHeight),
        isReduced = isReduced,
    )
}

/** A layer can use different axes and placement from those used to size its tile bitmap. */
private fun Affine.hasPixelAlignedPlacement(
    width: Int,
    height: Int,
): Boolean {
    val xScale = hypot(x = a, y = b)
    val yScale = hypot(x = c, y = d)
    if (xScale == 0f || yScale == 0f) {
        return false
    }
    return Affine(
        a = a / xScale,
        b = b / xScale,
        c = c / yScale,
        d = d / yScale,
        e = e,
        f = f,
    ).isWholePixelMap(width = width, height = height)
}

/**
 * Whether a [width] x [height] bitmap keeps its size and lands on whole pixels,
 * possibly mirrored or turned by a quarter. The errors count over the whole
 * bitmap: half a pixel is little per pixel of a wide tile, but shifts its seams.
 */
private fun Affine.isWholePixelMap(
    width: Int,
    height: Int,
): Boolean {
    val offset = abs(x = e - round(x = e)) + abs(x = f - round(x = f))
    val upright = (abs(x = abs(x = a) - 1f) + abs(x = b)) * width + (abs(x = c) + abs(x = abs(x = d) - 1f)) * height
    val turned = (abs(x = a) + abs(x = abs(x = b) - 1f)) * width + (abs(x = abs(x = c) - 1f) + abs(x = d)) * height
    return offset + min(a = upright, b = turned) <= PIXEL_NOISE
}
