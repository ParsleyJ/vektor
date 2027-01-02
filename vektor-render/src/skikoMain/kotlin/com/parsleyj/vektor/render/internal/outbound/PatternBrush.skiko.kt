package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.render.internal.domain.patternTileGeometry
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.impl.use

internal actual fun patternBrush(
    pattern: ResolvedPaint.Pattern,
    deviceTransform: Affine,
    canvasTransform: Affine,
    drawTile: DrawScope.(Affine) -> Unit,
): TileBrush {
    val geometry =
        patternTileGeometry(
            tileRect = pattern.tileRect,
            transform = pattern.transform,
            deviceTransform = deviceTransform,
            canvasTransform = canvasTransform,
        )
    val bitmap = geometry.renderTile(pattern = pattern, deviceTransform = deviceTransform, drawTile = drawTile)
    // Immutable: the image shares the pixels instead of copying them.
    val skiaImage = bitmap.asSkiaBitmap().setImmutable().use { Image.makeFromBitmap(bitmap = it) }
    // Nearest sampling drops a row at the seams of a fractional tile. Linear sampling
    // moves the colour edges of a whole-pixel tile, because Float noise shifts the samples.
    val sampling =
        if (geometry.isOnWholePixels) {
            SamplingMode.DEFAULT
        } else {
            SamplingMode.LINEAR
        }
    val skiaShader =
        skiaImage.use {
            it.makeShader(
                tmx = FilterTileMode.REPEAT,
                tmy = FilterTileMode.REPEAT,
                sampling = sampling,
                localMatrix = geometry.localMatrix.toMatrix33(),
            )
        }
    return object : TileBrush() {
        override fun createShader(size: Size): Shader = skiaShader.asComposeShader()

        // What was drawn or recorded with the shader keeps its own reference.
        override fun close() {
            skiaShader.close()
        }
    }
}

internal actual fun Canvas.release() {
    skiaCanvas.close()
}
