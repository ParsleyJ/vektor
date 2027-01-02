package com.parsleyj.vektor.render.internal.outbound

import android.graphics.Matrix
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import com.parsleyj.vektor.document.geometry.Affine

/** Number of floats in an `android.graphics.Matrix` (3x3, row-major). */
private const val MATRIX_VALUE_COUNT = 9

internal actual fun Canvas.deviceMatrix(): Affine {
    val matrix = Matrix()
    @Suppress("DEPRECATION")
    nativeCanvas.getMatrix(matrix)
    val values = FloatArray(size = MATRIX_VALUE_COUNT)
    matrix.getValues(values)
    return Affine(
        a = values[Matrix.MSCALE_X],
        b = values[Matrix.MSKEW_Y],
        c = values[Matrix.MSKEW_X],
        d = values[Matrix.MSCALE_Y],
        e = values[Matrix.MTRANS_X],
        f = values[Matrix.MTRANS_Y],
    )
}

internal actual fun effectLayersChangeCoordinates(): Boolean = true
