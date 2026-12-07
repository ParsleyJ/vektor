package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.projection.Renderable
import org.jetbrains.skia.Image
import kotlin.math.ceil

// feImage fragment rasterization (#293, split from RenderWithEffect.skiko.kt):
// the offscreen a projected `href="#id"` fragment draws into before it
// becomes a generator image for the filter graph.

/** Rasterizes feImage fragment content into a Skia [Image], or `null` for degenerate regions. */
internal fun interface FragmentRasterizer {
    /** Rasterize [content] over [region] (user space), translated by ([dx], [dy]), or `null`. */
    public fun rasterize(
        content: List<Renderable>,
        region: Rect,
        dx: Float,
        dy: Float,
    ): Image?
}

/** Offscreen cap so a runaway region cannot allocate an unbounded bitmap. */
private const val MAX_FRAGMENT_DIM = 4096

/**
 * Rasterize feImage fragment [content] (issue #214) into an offscreen image
 * covering [region] at [deviceScale] pixels per user unit: the projected
 * nodes draw through [drawNodes] with the region's origin translated to the
 * bitmap origin. Returns `null` for degenerate regions.
 */
internal fun rasterizeFragment(
    content: List<Renderable>,
    region: Rect,
    dx: Float,
    dy: Float,
    deviceScale: Float,
    drawNodes: DrawScope.(List<Renderable>) -> Unit,
): Image? {
    val w = ceil(region.width * deviceScale).toInt().coerceAtMost(MAX_FRAGMENT_DIM)
    val h = ceil(region.height * deviceScale).toInt().coerceAtMost(MAX_FRAGMENT_DIM)
    if (w <= 0 || h <= 0) {
        return null
    }
    val bitmap = ImageBitmap(w, h)
    val canvas = Canvas(bitmap)
    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size =
            androidx.compose.ui.geometry
                .Size(w.toFloat(), h.toFloat()),
    ) {
        withTransform(
            transformBlock = {
                scale(deviceScale, deviceScale, pivot = Offset.Zero)
                translate(dx - region.x, dy - region.y)
            },
        ) {
            drawNodes(content)
        }
    }
    // The offscreen is deviceScale x the user-space region: hand back an image
    // whose src rect the caller maps onto the region, undoing the scale.
    return Image.makeFromBitmap(bitmap.asSkiaBitmap())
}
