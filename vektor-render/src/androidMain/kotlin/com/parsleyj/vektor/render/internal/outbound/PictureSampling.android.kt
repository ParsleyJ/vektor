package com.parsleyj.vektor.render.internal.outbound

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import com.parsleyj.vektor.render.internal.domain.canvasAxisScale
import kotlin.math.log2
import kotlin.math.roundToInt

private const val FILTER_BITMAP_COPY: Boolean = true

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
                        (source.width / 2).coerceAtLeast(minimumValue = 1),
                        (source.height / 2).coerceAtLeast(minimumValue = 1),
                        FILTER_BITMAP_COPY,
                    )
                add(element = source.asImageBitmap())
            }
        }
    }

    /**
     * **Gotcha:** the copy is chosen for the size at which the drawing is recorded. An app that enlarges
     * it later with a `graphicsLayer` scale, without drawing it again, enlarges the smaller copy.
     */
    internal actual fun draw(scope: DrawScope) {
        val matrix = scope.drawContext.canvas.deviceMatrix()
        val scaleX = canvasAxisScale(a = matrix.a, b = matrix.b)
        val scaleY = canvasAxisScale(a = matrix.c, b = matrix.d)
        val deviceScale = maxOf(a = scaleX, b = scaleY)
        if (deviceScale > 0f && deviceScale <= MIPMAP_SCALE_LIMIT && (bitmap.width > 1 || bitmap.height > 1)) {
            val level = (-log2(x = deviceScale)).roundToInt()
            val copy = smallerCopies[(level - 1).coerceAtMost(maximumValue = smallerCopies.lastIndex)]
            scope.scale(
                scaleX = bitmap.width.toFloat() / copy.width,
                scaleY = bitmap.height.toFloat() / copy.height,
                pivot = Offset.Zero,
            ) {
                drawImage(image = copy, filterQuality = FilterQuality.Low)
            }
        } else {
            scope.drawImage(image = bitmap, filterQuality = FilterQuality.Low)
        }
    }
}
