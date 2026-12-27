package com.parsleyj.vektor.render.internal.outbound

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import com.parsleyj.vektor.render.internal.domain.canvasAxisScale
import kotlin.math.log2
import kotlin.math.roundToInt

private const val FILTER_BITMAP_COPY: Boolean = true
private const val MATRIX_VALUE_COUNT: Int = 9

internal actual class PictureSampling actual constructor(
    private val bitmap: ImageBitmap,
) {
    // Compose only sets Paint.isFilterBitmap. Bitmap.setHasMipMap is a metadata hint;
    // Android's software and hardware Canvas paths need not request mipmap sampling.
    private val smallerCopies: List<ImageBitmap> by lazy {
        buildList {
            var source: Bitmap = bitmap.asAndroidBitmap()
            while (source.width > 1 || source.height > 1) {
                source =
                    Bitmap.createScaledBitmap(
                        source,
                        (source.width / 2).coerceAtLeast(1),
                        (source.height / 2).coerceAtLeast(1),
                        FILTER_BITMAP_COPY,
                    )
                add(source.asImageBitmap())
            }
        }
    }

    internal actual fun draw(scope: DrawScope) {
        val matrix = Matrix()
        @Suppress("DEPRECATION")
        scope.drawContext.canvas.nativeCanvas
            .getMatrix(matrix)
        val values = FloatArray(MATRIX_VALUE_COUNT)
        matrix.getValues(values)
        val scaleX = canvasAxisScale(values[Matrix.MSCALE_X], values[Matrix.MSKEW_Y])
        val scaleY = canvasAxisScale(values[Matrix.MSKEW_X], values[Matrix.MSCALE_Y])
        val deviceScale = maxOf(scaleX, scaleY)
        if (deviceScale > 0f && deviceScale <= MIPMAP_SCALE_LIMIT && (bitmap.width > 1 || bitmap.height > 1)) {
            val level = (-log2(deviceScale)).roundToInt()
            val copy = smallerCopies[(level - 1).coerceAtMost(smallerCopies.lastIndex)]
            scope.scale(bitmap.width.toFloat() / copy.width, bitmap.height.toFloat() / copy.height, pivot = Offset.Zero) {
                drawImage(copy, filterQuality = FilterQuality.Low)
            }
        } else {
            scope.drawImage(bitmap, filterQuality = FilterQuality.Low)
        }
    }
}
