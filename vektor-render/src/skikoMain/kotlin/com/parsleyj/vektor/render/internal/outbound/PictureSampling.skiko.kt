package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.render.internal.domain.canvasAxisScale
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.IRect
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader
import org.jetbrains.skia.impl.use
import kotlin.math.ceil
import kotlin.math.floor

private val mipmapSampling = FilterMipmap(filterMode = FilterMode.LINEAR, mipmapMode = MipmapMode.NEAREST)

/**
 * How much more a picture may be reduced along one side than along the other to be drawn from a smaller copy.
 * Skia chooses the copy for the side that is reduced more, so the other one loses detail and its edges get soft.
 */
private const val MIPMAP_STRETCH_LIMIT = 1.5f

internal const val SKEW_Y_INDEX: Int = 3
internal const val SCALE_Y_INDEX: Int = 4

internal actual class PictureSampling actual constructor(
    private val bitmap: ImageBitmap,
) {
    // Keep a stable Skia image identity so Skia can reuse the levels it builds lazily.
    private val image: Image by lazy { Image.makeFromBitmap(bitmap = bitmap.asSkiaBitmap()) }
    private val shader: Shader by lazy { makeMipmapShader(tileMode = FilterTileMode.CLAMP) }

    internal actual fun draw(scope: DrawScope) {
        val canvas = scope.drawContext.canvas.skiaCanvas
        if (usesPictureMipmaps(localToDevice = canvas.localToDeviceAsMatrix33)) {
            Paint().use { paint ->
                paint.shader = shader
                canvas.drawRect(r = Rect.makeWH(w = bitmap.width.toFloat(), h = bitmap.height.toFloat()), paint = paint)
            }
        } else {
            scope.drawImage(image = bitmap, filterQuality = FilterQuality.Low)
        }
    }

    internal fun filter(
        localToDevice: Matrix33,
        dst: Rect,
    ): ImageFilter {
        val scaleX = dst.width / bitmap.width
        val scaleY = dst.height / bitmap.height
        if (usesPictureMipmaps(localToDevice = localToDevice, scaleX = scaleX, scaleY = scaleY)) {
            // makeImage's filter pipeline does not preserve mipmap sampling.
            // DECAL keeps the area outside the fitted picture transparent.
            val placement = Matrix33.makeTranslate(dx = dst.left, dy = dst.top).makePreScale(sx = scaleX, sy = scaleY)
            val crop =
                IRect.makeLTRB(
                    l = floor(x = dst.left).toInt(),
                    t = floor(x = dst.top).toInt(),
                    r = ceil(x = dst.right).toInt(),
                    b = ceil(x = dst.bottom).toInt(),
                )
            return makeMipmapShader(tileMode = FilterTileMode.DECAL, placement = placement).use { shader ->
                ImageFilter.makeShader(shader = shader, crop = crop)
            }
        }
        return ImageFilter.makeImage(
            image = image,
            src = Rect.makeWH(w = bitmap.width.toFloat(), h = bitmap.height.toFloat()),
            dst = dst,
            mode = SamplingMode.LINEAR,
        )
    }

    private fun makeMipmapShader(
        tileMode: FilterTileMode,
        placement: Matrix33 = Matrix33.IDENTITY,
    ): Shader = image.makeShader(tmx = tileMode, tmy = tileMode, sampling = mipmapSampling, localMatrix = placement)
}

/** Use the transformed lengths of both pixel axes, including any placement before the canvas transform. */
private fun usesPictureMipmaps(
    localToDevice: Matrix33,
    scaleX: Float = 1f,
    scaleY: Float = 1f,
): Boolean {
    val matrix = localToDevice.mat
    val deviceX = canvasAxisScale(a = matrix[0], b = matrix[SKEW_Y_INDEX]) * scaleX
    val deviceY = canvasAxisScale(a = matrix[1], b = matrix[SCALE_Y_INDEX]) * scaleY
    val larger = maxOf(a = deviceX, b = deviceY)
    return larger <= MIPMAP_SCALE_LIMIT && larger <= MIPMAP_STRETCH_LIMIT * minOf(a = deviceX, b = deviceY)
}
