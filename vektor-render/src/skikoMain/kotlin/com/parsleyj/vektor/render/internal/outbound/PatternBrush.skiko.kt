package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.asSkiaBitmap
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

internal actual fun patternBrush(
    pattern: ResolvedPaint.Pattern,
    renderScale: Float,
    tileRenderer: TreeRenderer,
    textMeasurer: TextMeasurer?,
    fontResolver: FontResolver?,
): Brush {
    val geometry = patternTileGeometry(pattern.tileRect, pattern.transform, renderScale)
    val bitmap = geometry.renderTile(pattern.tile, renderScale, tileRenderer, textMeasurer, fontResolver)
    val skiaImage = Image.makeFromBitmap(bitmap.asSkiaBitmap())
    // Nearest sampling drops a row at the seams of a fractional tile. Linear sampling
    // moves the colour edges of a whole-pixel tile, because Float noise shifts the samples.
    val sampling =
        if (geometry.isOnWholePixels) {
            SamplingMode.DEFAULT
        } else {
            SamplingMode.LINEAR
        }
    val skiaShader =
        skiaImage.makeShader(
            FilterTileMode.REPEAT,
            FilterTileMode.REPEAT,
            sampling,
            geometry.localMatrix.toMatrix33(),
        )
    return object : ShaderBrush() {
        override fun createShader(size: Size): Shader = skiaShader.asComposeShader()
    }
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
