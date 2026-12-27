package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.TreeRenderer
import com.parsleyj.vektor.render.internal.domain.PatternTileGeometry
import kotlin.math.min
import kotlin.math.sqrt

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
 * [renderScale] is the accumulated device scale at the painted shape, including
 * the root fit and ancestor transforms. It selects the bitmap resolution.
 * [tileRenderer] draws the projected children into that bitmap once, their text
 * with [textMeasurer] and [fontResolver] as in the rest of the tree. The shader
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
    renderScale: Float,
    tileRenderer: TreeRenderer,
    textMeasurer: TextMeasurer?,
    fontResolver: FontResolver?,
): TileBrush

/** A brush over the bitmap of a tile. Closing it gives the bitmap back where the platform allows. */
internal abstract class TileBrush :
    ShaderBrush(),
    AutoCloseable

/** Lets go of the bitmap this canvas draws into, where the canvas holds native memory. */
internal expect fun Canvas.release()

/**
 * Draw [children] into a bitmap that holds exactly one tile. [renderScale] is
 * the device scale at the painted shape.
 */
internal fun PatternTileGeometry.renderTile(
    children: List<Renderable>,
    renderScale: Float,
    tileRenderer: TreeRenderer,
    textMeasurer: TextMeasurer?,
    fontResolver: FontResolver?,
): ImageBitmap {
    val bitmap = ImageBitmap(bitmapWidth, bitmapHeight, ImageBitmapConfig.Argb8888)
    val canvas = Canvas(bitmap)
    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = Size(bitmapWidth.toFloat(), bitmapHeight.toFloat()),
    ) {
        scale(contentScaleX, contentScaleY, pivot = Offset.Zero) {
            // Nested patterns need the scale already applied outside their tree.
            val nestedScale = min(sqrt(contentScaleX * contentScaleY), MAX_ENLARGEMENT * renderScale)
            tileRenderer.draw(this, children, textMeasurer, fontResolver, null, nestedScale)
        }
    }
    canvas.release()
    return bitmap
}
