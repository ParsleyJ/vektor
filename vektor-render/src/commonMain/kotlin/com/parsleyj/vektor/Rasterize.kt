package com.parsleyj.vektor

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.renderTree
import com.parsleyj.vektor.internal.encodePng
import com.parsleyj.vektor.render.SvgRenderer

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
 * Runs the full projection pipeline (`document.renderTree()`) into a
 * [CanvasDrawScope] backed by an offscreen [ImageBitmap], then hands
 * the projected tree to [SvgRenderer.draw].
 *
 * @param document the parsed SVG model produced by [parse].
 * @param size the output bitmap dimensions in physical pixels.
 * @param density density used when resolving length units that
 *   depend on dp (defaults to 1.0). Forwarded into [CanvasDrawScope]
 *   but currently unobservable — viewBox-fit (where density would
 *   matter) is the identity stub.
 * @param background the color the output is filled with before
 *   drawing (defaults to fully transparent).
 * @param padding inset applied around the rendered content,
 *   expressed in dp (defaults to no padding). Signature-locked but
 *   currently a no-op — padding semantics are defined in concert
 *   with viewBox-fit and land in that slice.
 * @return an [ImageBitmap] of `size.width × size.height` pixels.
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
    val canvas = Canvas(bitmap)
    canvas.drawRect(
        left = 0f,
        top = 0f,
        right = size.width.toFloat(),
        bottom = size.height.toFloat(),
        paint = Paint().apply { color = background },
    )
    val tree = document.renderTree()
    val drawSize = Size(size.width.toFloat(), size.height.toFloat())
    CanvasDrawScope().draw(
        density = density,
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = drawSize,
    ) {
        SvgRenderer.draw(this, tree)
    }
    return bitmap
}

/**
 * Rasterize [document] (see [rasterize] for parameter semantics) and
 * encode the resulting bitmap as a PNG byte stream.
 *
 * The encoder is platform-specific: Skiko (`Image.encodeToData`) on
 * every Skiko-backed target, `Bitmap.compress(PNG)` on Android.
 *
 * Convenience for callers (CI, snapshot tests, file-emitting tools)
 * that want bytes instead of an `ImageBitmap`. Equivalent to
 * `encodePng(rasterize(...))` and pays one render-pipeline pass plus
 * one PNG encode per call.
 */
suspend fun rasterizeToPng(
    document: SvgDocument,
    size: IntSize,
    density: Density = Density(1f),
    background: Color = Color.Transparent,
    padding: PaddingValues = PaddingValues(0.dp),
): ByteArray = encodePng(rasterize(document, size, density, background, padding))
