package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.Matrix
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import androidx.compose.ui.geometry.Rect as ComposeRect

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

/** Convert this core [Rect] (x/y/width/height) to a Compose left/top/right/bottom [ComposeRect]. */
internal fun Rect.toComposeRect(): ComposeRect = ComposeRect(x, y, x + width, y + height)
