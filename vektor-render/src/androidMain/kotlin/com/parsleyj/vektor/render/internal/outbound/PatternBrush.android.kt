package com.parsleyj.vektor.render.internal.outbound

import android.graphics.Matrix
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.render.TreeRenderer
import com.parsleyj.vektor.render.internal.domain.patternTileGeometry

internal actual fun patternBrush(
    pattern: ResolvedPaint.Pattern,
    renderScale: Float,
    tileRenderer: TreeRenderer,
): Brush {
    val geometry = patternTileGeometry(pattern.tileRect, pattern.transform, renderScale)
    val bitmap = geometry.renderTile(pattern.tile, renderScale, tileRenderer)
    val bitmapShader =
        android.graphics.BitmapShader(
            bitmap.asAndroidBitmap(),
            android.graphics.Shader.TileMode.REPEAT,
            android.graphics.Shader.TileMode.REPEAT,
        )
    bitmapShader.setLocalMatrix(geometry.localMatrix.toAndroidMatrix())

    // On Android, androidx.compose.ui.graphics.Shader is a typealias for
    // android.graphics.Shader, so BitmapShader can be returned directly.
    return object : ShaderBrush() {
        override fun createShader(size: Size) = bitmapShader
    }
}

/** Row-major 3×3 from the affine `[a c e; b d f; 0 0 1]`. */
private fun Affine.toAndroidMatrix(): Matrix =
    Matrix().apply {
        setValues(floatArrayOf(a, c, e, b, d, f, 0f, 0f, 1f))
    }
