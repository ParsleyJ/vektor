package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.document.geometry.Affine
import org.jetbrains.skia.Matrix33

// Places in Skia's 3x3 matrix, which is stored row by row.
private const val SCALE_X = 0
private const val SKEW_X = 1
private const val MOVE_X = 2
private const val SKEW_Y = 3
private const val SCALE_Y = 4
private const val MOVE_Y = 5

internal actual fun Canvas.deviceMatrix(): Affine {
    val values = skiaCanvas.localToDeviceAsMatrix33.mat
    return Affine(
        a = values[SCALE_X],
        b = values[SKEW_Y],
        c = values[SKEW_X],
        d = values[SCALE_Y],
        e = values[MOVE_X],
        f = values[MOVE_Y],
    )
}

internal actual fun effectLayersChangeCoordinates(): Boolean = false

/** Row-major 3×3 from the affine `[a c e; b d f; 0 0 1]` ([Affine] stores columns, Matrix33's vararg is row-major). */
internal fun Affine.toMatrix33(): Matrix33 =
    Matrix33(m00 = a, m01 = c, m02 = e, m10 = b, m11 = d, m12 = f, m20 = 0f, m21 = 0f, m22 = 1f)
