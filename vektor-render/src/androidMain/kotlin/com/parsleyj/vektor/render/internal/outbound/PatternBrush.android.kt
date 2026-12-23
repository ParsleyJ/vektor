package com.parsleyj.vektor.render.internal.outbound

import android.graphics.Matrix
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.render.TreeRenderer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/*
 * Android-backed pattern brush.
 *
 * Renders the resolved `pattern.tile` to an offscreen ImageBitmap and wraps
 * it in an android.graphics.BitmapShader with `TileMode.REPEAT` on both axes.
 * `setLocalMatrix` applies the effective local matrix (tile-start offset +
 * OBB/patternTransform encoding) so the shader maps canvas positions to bitmap
 * coordinates correctly.
 *
 * See `PatternBrush.skiko.kt` for a full explanation of the coordinate model
 * and the `localMatrix` derivation — the Android actual mirrors it exactly,
 * substituting [android.graphics.BitmapShader] for the Skia `ImageShader`.
 *
 * Text in the tile: [TreeRenderer.draw] (via [tileRenderer]) is called with `textMeasurer = null`.
 * Text nodes draw nothing in headless tile renders (known limitation;
 * `TODO(follow-up)` — supply a measurer for text-in-pattern support).
 */

/** Maximum tile-bitmap side length in pixels; guards against adversarial SVGs. */
private const val MAX_TILE_PX = 8192

internal actual fun patternBrush(
    pattern: ResolvedPaint.Pattern,
    renderScale: Float,
    tileRenderer: TreeRenderer,
): Brush {
    val tileRect = pattern.tileRect
    val transform = pattern.transform

    // Scaled by the caller's accumulated device-pixel factor so the tile
    // bitmap resolves at the actual on-screen pixel density, not just at
    // the pattern's own local transform (see [patternBrush] KDoc).
    val scaleX = sqrt(transform.a * transform.a + transform.b * transform.b) * renderScale
    val scaleY = sqrt(transform.c * transform.c + transform.d * transform.d) * renderScale

    // Capped to prevent an adversarial patternTransform/size from allocating an
    // unbounded tile bitmap (the shader still tiles correctly; an overscaled tile
    // just renders at cap resolution).
    val bitmapW = max(1, ceil(tileRect.width * scaleX).toInt()).coerceAtMost(MAX_TILE_PX)
    val bitmapH = max(1, ceil(tileRect.height * scaleY).toInt()).coerceAtMost(MAX_TILE_PX)

    // Children's CTMs are already aligned to the pre-renderScale bitmap
    // footprint (1:1 for userSpaceOnUse, or the OBB-bbox pixel footprint for
    // objectBoundingBox); scale by exactly renderScale — NOT
    // bitmapW/tileRect.width, which is a tiny OBB *fraction* in the
    // objectBoundingBox case, not the pixel footprint children are aligned
    // to — to grow them to fill the new bitmap. See PatternBrush.skiko.kt.
    val bitmap = ImageBitmap(bitmapW, bitmapH, ImageBitmapConfig.Argb8888)
    val canvas = Canvas(bitmap)
    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = Size(bitmapW.toFloat(), bitmapH.toFloat()),
    ) {
        scale(renderScale, renderScale, pivot = Offset.Zero) {
            tileRenderer.draw(this, pattern.tile, null, null, null, 1f)
        }
    }

    val twOverBW = tileRect.width / bitmapW.toFloat()
    val thOverBH = tileRect.height / bitmapH.toFloat()
    val localMatrix =
        transform *
            Affine.translate(tileRect.x, tileRect.y) *
            Affine.scale(twOverBW, thOverBH)

    val androidBitmap = bitmap.asAndroidBitmap()
    val bitmapShader =
        android.graphics.BitmapShader(
            androidBitmap,
            android.graphics.Shader.TileMode.REPEAT,
            android.graphics.Shader.TileMode.REPEAT,
        )
    bitmapShader.setLocalMatrix(localMatrix.toAndroidMatrix())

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
