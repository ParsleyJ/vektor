package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.render.internal.domain.effectLayerGeometry
import org.jetbrains.skia.Image
import org.jetbrains.skia.impl.use

// feImage fragment rasterization:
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

/**
 * Rasterize feImage fragment [content] into an offscreen image
 * covering [region] at [deviceScale] pixels per user unit, or fewer when that is
 * over the limit on temporary bitmaps ([effectLayerGeometry]): the projected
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
    if (region.width <= 0f || region.height <= 0f) {
        return null
    }
    val geom = effectLayerGeometry(bounds = region, scaleX = deviceScale, scaleY = deviceScale)
    val bitmap = ImageBitmap(width = geom.bitmapWidth, height = geom.bitmapHeight)
    val canvas = Canvas(image = bitmap)
    CanvasDrawScope().draw(
        density = Density(density = 1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size =
            androidx.compose.ui.geometry
                .Size(width = bitmap.width.toFloat(), height = bitmap.height.toFloat()),
    ) {
        withTransform(
            transformBlock = {
                scale(scaleX = geom.scaleX, scaleY = geom.scaleY, pivot = Offset.Zero)
                translate(left = dx + geom.recordDx, top = dy + geom.recordDy)
            },
        ) {
            drawNodes(content)
        }
    }
    canvas.release()
    // The offscreen covers the user-space region at its own scale: hand back an image
    // whose src rect the caller maps onto the region, undoing the scale.
    // Immutable: the image shares the pixels instead of copying them.
    return bitmap.asSkiaBitmap().setImmutable().use { Image.makeFromBitmap(bitmap = it) }
}
