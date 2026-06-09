package com.parsleyj.vektor.render

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.core.SvgDocument

/**
 * The public entry point for off-screen SVG rendering.
 *
 * [rasterize] is the headless off-screen path: it produces an [ImageBitmap]
 * of a given size, usable from a plain `main()` without spinning up the
 * Compose runtime.
 *
 * Currently a stub body that returns a [background]-filled bitmap of the
 * requested size — no SVG content is rendered yet. The signature is the
 * long-term contract; only the body is provisional.
 */
object Vektor {
    /**
     * Render [document] off-screen into an [ImageBitmap] of [size] pixels.
     *
     * Designed to be callable from a non-Composable `main()` — no
     * `compose-runtime` initialization, no UI thread requirement. Pure
     * suspend so future implementations can offload pipeline stages to
     * background dispatchers without changing the signature.
     *
     * @param document the parsed SVG model produced by the parser.
     * @param size the output bitmap dimensions in physical pixels.
     * @param density density used when resolving length units that depend
     * on dp (defaults to 1.0).
     * @param background the color the output is filled with before drawing
     * (defaults to fully transparent).
     * @param padding inset applied around the rendered content, expressed
     * in dp (defaults to no padding).
     * @return an [ImageBitmap] with [IntSize.width] × [IntSize.height]
     * pixels.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun rasterize(
        document: SvgDocument,
        size: IntSize,
        density: Density = Density(1f),
        background: Color = Color.Transparent,
        padding: PaddingValues = PaddingValues(0.dp),
    ): ImageBitmap {
        val bitmap = ImageBitmap(
            width = size.width,
            height = size.height,
            config = ImageBitmapConfig.Argb8888,
        )
        Canvas(bitmap).drawRect(
            left = 0f,
            top = 0f,
            right = size.width.toFloat(),
            bottom = size.height.toFloat(),
            paint = Paint().apply { color = background },
        )
        return bitmap
    }
}
