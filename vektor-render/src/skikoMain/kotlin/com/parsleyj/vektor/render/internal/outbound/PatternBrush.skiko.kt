package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.render.TreeRenderer
import com.parsleyj.vektor.render.internal.domain.patternTileGeometry
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.impl.use

internal actual fun patternBrush(
    pattern: ResolvedPaint.Pattern,
    renderScale: Float,
    tileRenderer: TreeRenderer,
    textMeasurer: TextMeasurer?,
    fontResolver: FontResolver?,
): TileBrush {
    val geometry = patternTileGeometry(pattern.tileRect, pattern.transform, renderScale)
    val bitmap = geometry.renderTile(pattern.tile, renderScale, tileRenderer, textMeasurer, fontResolver)
    // Immutable: the image shares the pixels instead of copying them.
    val skiaImage = bitmap.asSkiaBitmap().setImmutable().use { Image.makeFromBitmap(it) }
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
                FilterTileMode.REPEAT,
                FilterTileMode.REPEAT,
                sampling,
                geometry.localMatrix.toMatrix33(),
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

/**
 * Row-major 3×3 from the affine `[a c e; b d f; 0 0 1]`.
 *
 * **Gotcha:** [Affine] stores columns `(a b)`, `(c d)`, `(e f)`;
 * Matrix33's vararg is row-major — the interleave below is deliberate.
 *
 * Mirrors the identical private helper in `GradientBrush.skiko.kt`; kept
 * separate so each file is self-contained.
 * TODO(follow-up): consolidate into a shared internal extension.
 */
private fun Affine.toMatrix33(): Matrix33 = Matrix33(a, c, e, b, d, f, 0f, 0f, 1f)
