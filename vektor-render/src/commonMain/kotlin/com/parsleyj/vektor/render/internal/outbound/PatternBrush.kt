package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.render.internal.domain.PatternTileGeometry
import kotlin.math.hypot
import kotlin.math.min

/**
 * How far a tile's content can exceed the device scale before nested tiles stop
 * following it. Rounding up to whole pixels enlarges a tile of one pixel or more
 * by less than this. A smaller tile grows without limit, and the bitmaps of the
 * patterns inside it must not.
 */
private const val MAX_ENLARGEMENT = 2f

/**
 * Build a tiling [Brush] from a resolved `<pattern>`.
 *
 * [deviceTransform] maps the painted shape to device pixels and selects the bitmap resolution.
 * [canvasTransform] supplies the actual drawing axes for choosing a sampling mode.
 * [drawTile] draws the projected children once with a nested sampling adjustment. The shader
 * places it using the tile origin and [ResolvedPaint.Pattern.transform], which
 * includes the bounding-box mapping for `patternUnits="objectBoundingBox"`.
 *
 * The common Compose `Brush` API exposes neither a repeating image shader
 * nor shader local matrices, so each platform provides its own actual:
 *
 * - **Skiko targets** (desktop/JVM, iOS, web): Skia `ImageShader` with
 *   `FilterTileMode.REPEAT` on both axes.
 * - **Android**: `BitmapShader` with `TileMode.REPEAT`.
 *
 * The caller closes the brush after its last draw.
 */
internal expect fun patternBrush(
    pattern: ResolvedPaint.Pattern,
    deviceTransform: Affine,
    canvasTransform: Affine = deviceTransform,
    drawTile: DrawScope.(Affine) -> Unit,
): TileBrush

/** A brush over the bitmap of a tile. Closing it gives the bitmap back where the platform allows. */
internal abstract class TileBrush :
    ShaderBrush(),
    AutoCloseable

/** Lets go of the bitmap this canvas draws into, where the canvas holds native memory. */
internal expect fun Canvas.release()

/**
 * Draw [pattern] into a bitmap that holds exactly one tile.
 */
internal fun PatternTileGeometry.renderTile(
    pattern: ResolvedPaint.Pattern,
    deviceTransform: Affine,
    drawTile: DrawScope.(Affine) -> Unit,
): ImageBitmap {
    val bitmap = ImageBitmap(width = bitmapWidth, height = bitmapHeight, config = ImageBitmapConfig.Argb8888)
    val canvas = Canvas(image = bitmap)
    CanvasDrawScope().draw(
        density = Density(density = 1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = Size(width = bitmapWidth.toFloat(), height = bitmapHeight.toFloat()),
    ) {
        scale(scaleX = contentScaleX, scaleY = contentScaleY, pivot = Offset.Zero) {
            val deviceTile = deviceTransform * pattern.transform
            val deviceX =
                hypot(x = deviceTile.a, y = deviceTile.b) / hypot(x = pattern.transform.a, y = pattern.transform.b)
            val deviceY =
                hypot(x = deviceTile.c, y = deviceTile.d) / hypot(x = pattern.transform.c, y = pattern.transform.d)
            // Bound rounding enlargement on each tile axis, without reducing the other axis.
            val adjustment =
                Affine.scale(
                    sx = min(a = 1f, b = MAX_ENLARGEMENT * deviceX / contentScaleX),
                    sy = min(a = 1f, b = MAX_ENLARGEMENT * deviceY / contentScaleY),
                )
            drawTile(adjustment)
        }
    }
    canvas.release()
    return bitmap
}
