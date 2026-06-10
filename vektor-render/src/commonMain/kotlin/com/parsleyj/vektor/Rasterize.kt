package com.parsleyj.vektor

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
 * Off-screen rasterization entry point.
 *
 * Designed to be callable from a plain `main()` without spinning up
 * the Compose runtime — `:vektor-render` is the headless-JVM tier
 * boundary. Pure `suspend` so future implementations can offload
 * pipeline stages to background dispatchers without changing the
 * signature.
 *
 * Lives at the top of the `com.parsleyj.vektor` package alongside
 * `parse(...)` so the discovery surface for the two public entries
 * is one import path apart.
 *
 * Currently a stub body inherited from issue 03 — fills the bitmap
 * with [background]. Real rendering lands with issue 05 (off-screen
 * tracer-bullet circle).
 *
 * @param document the parsed SVG model produced by [parse].
 * @param size the output bitmap dimensions in physical pixels.
 * @param density density used when resolving length units that
 *   depend on dp (defaults to 1.0).
 * @param background the color the output is filled with before
 *   drawing (defaults to fully transparent).
 * @param padding inset applied around the rendered content,
 *   expressed in dp (defaults to no padding).
 * @return an [ImageBitmap] of `size.width × size.height` pixels.
 */
@Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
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
