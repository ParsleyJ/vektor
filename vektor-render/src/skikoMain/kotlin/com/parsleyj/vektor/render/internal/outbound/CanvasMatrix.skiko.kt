package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.core.geometry.Affine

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
