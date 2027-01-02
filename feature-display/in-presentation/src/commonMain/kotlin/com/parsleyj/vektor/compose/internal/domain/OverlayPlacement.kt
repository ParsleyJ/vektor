package com.parsleyj.vektor.compose.internal.domain

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.PI
import kotlin.math.roundToInt

/** Degrees in a half turn, used to convert a rotation in radians to degrees. */
private const val HALF_TURN_DEGREES: Float = 180f

/**
 * The `graphicsLayer` terms that place a [bounds]-sized box under the
 * absolute [ctm].
 *
 * The box's local origin is the node-local [bounds] top-left, so the
 * placement decomposes `ctm · translate(bounds)`: same linear part as
 * [ctm], but its translation is `ctm · boundsTopLeft` — exactly where the
 * box origin lands. Skew is dropped: the discrete graphicsLayer terms
 * carry translation, scale and rotation only.
 */
internal fun overlayPlacement(
    bounds: Rect,
    ctm: Affine,
): OverlayPlacement {
    val placed = ctm * Affine.translate(tx = bounds.x, ty = bounds.y)
    val d = placed.decompose()
    return OverlayPlacement(
        widthPx = bounds.width.roundToInt().coerceAtLeast(minimumValue = 0),
        heightPx = bounds.height.roundToInt().coerceAtLeast(minimumValue = 0),
        translationX = d.translate.x,
        translationY = d.translate.y,
        scaleX = d.scaleX,
        scaleY = d.scaleY,
        rotationDegrees = d.rotation * HALF_TURN_DEGREES / PI.toFloat(),
    )
}

/** Resolved graphicsLayer terms for one overlay node; see [overlayPlacement]. */
@com.parsleyj.vektor.document.InternalVektorApi
public data class OverlayPlacement(
    val widthPx: Int,
    val heightPx: Int,
    val translationX: Float,
    val translationY: Float,
    val scaleX: Float,
    val scaleY: Float,
    val rotationDegrees: Float,
)
