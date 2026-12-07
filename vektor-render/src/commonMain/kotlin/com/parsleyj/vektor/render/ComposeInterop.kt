package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Matrix
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import androidx.compose.ui.geometry.Rect as ComposeRect

/** Entries per column of a Compose [Matrix], which is 4×4 and stored column-major. */
private const val COLUMN_SIZE: Int = 4

/** Column that holds the X/Y translation of a 2×3 affine matrix. */
private const val TRANSLATION_COLUMN: Int = 3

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
        v[COLUMN_SIZE] = c
        v[COLUMN_SIZE + 1] = d
        v[TRANSLATION_COLUMN * COLUMN_SIZE] = e
        v[TRANSLATION_COLUMN * COLUMN_SIZE + 1] = f
    }

/** Convert this core [Rect] (x/y/width/height) to a Compose left/top/right/bottom [ComposeRect]. */
internal fun Rect.toComposeRect(): ComposeRect = ComposeRect(x, y, x + width, y + height)
