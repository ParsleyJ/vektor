package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.Matrix
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import androidx.compose.ui.geometry.Rect as ComposeRect

/** Far outside any canvas, and small enough that a transform and a subtraction still give a finite number. */
private const val MAX_LAYER_EDGE: Float = 1e18f

/**
 * Convert this row-major 2×3 [Affine] to Compose's column-major 4×4
 * [Matrix], populating the upper-left 2×2, the X/Y translation, and
 * leaving the Z and W rows as identity.
 *
 * **Gotcha:** [Matrix.values] is laid out column-major — `values[1]`
 * is row 1 of column 0 — so [Affine.b] (the x→y term) lands at index 1
 * and [Affine.c] (the y→x term) at index 4. Transposing them flips
 * every rotation's direction; `AffineToComposeMatrixTest` pins the
 * agreement with [Affine.apply] on sample points.
 */
internal fun Affine.toComposeMatrix(): Matrix =
    Matrix().apply {
        val v = values
        v[0] = a
        v[1] = b
        v[4] = c
        v[5] = d
        v[12] = e // X/Y translation in the last column.
        v[13] = f
    }

/**
 * This core [Rect] as a Compose left/top/right/bottom [ComposeRect] for a layer. A layer with an
 * edge at infinity draws nothing, so an edge ends at [MAX_LAYER_EDGE]; one that isn't a number,
 * which infinity minus infinity gives, counts as far outside.
 */
internal fun Rect.toComposeRect(): ComposeRect =
    ComposeRect(
        left = layerEdge(edge = x, farOutside = -MAX_LAYER_EDGE),
        top = layerEdge(edge = y, farOutside = -MAX_LAYER_EDGE),
        right = layerEdge(edge = x + width, farOutside = MAX_LAYER_EDGE),
        bottom = layerEdge(edge = y + height, farOutside = MAX_LAYER_EDGE),
    )

private fun layerEdge(
    edge: Float,
    farOutside: Float,
): Float =
    if (edge.isNaN()) {
        farOutside
    } else {
        edge.coerceIn(minimumValue = -MAX_LAYER_EDGE, maximumValue = MAX_LAYER_EDGE)
    }
