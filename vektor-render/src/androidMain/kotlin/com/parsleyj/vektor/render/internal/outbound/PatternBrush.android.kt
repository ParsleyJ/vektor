package com.parsleyj.vektor.render.internal.outbound

import android.graphics.Matrix
import android.os.Build
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.render.internal.domain.patternTileGeometry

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
    val bitmapShader =
        android.graphics.BitmapShader(
            bitmap.asAndroidBitmap(),
            android.graphics.Shader.TileMode.REPEAT,
            android.graphics.Shader.TileMode.REPEAT,
        )
    bitmapShader.setLocalMatrix(geometry.localMatrix.toAndroidMatrix())
    // As in the Skia brush: linear sampling moves the colour edges of a tile on whole pixels. The default
    // follows the paint, which Compose sets to linear, and older versions have no other setting.
    if (geometry.isOnWholePixels && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        bitmapShader.filterMode = android.graphics.BitmapShader.FILTER_MODE_NEAREST
    }

    // On Android, androidx.compose.ui.graphics.Shader is a typealias for
    // android.graphics.Shader, so BitmapShader can be returned directly.
    return object : TileBrush() {
        override fun createShader(size: Size) = bitmapShader

        // A hardware canvas draws later and still needs the bitmap.
        override fun close() = Unit
    }
}

internal actual fun Canvas.release(): Unit = Unit

/** Row-major 3×3 from the affine `[a c e; b d f; 0 0 1]`. */
private fun Affine.toAndroidMatrix(): Matrix =
    Matrix().apply {
        setValues(floatArrayOf(a, c, e, b, d, f, 0f, 0f, 1f))
    }
