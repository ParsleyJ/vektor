package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.render.internal.domain.PatternCells
import kotlin.math.abs
import kotlin.math.max

/** How far a square cap's corner is from the end of the line, in half stroke widths. */
private const val SQUARE_CAP_REACH = 1.4142135f

/** How far [style] paints beyond a shape at most, with the spikes of a stroke's corners. */
internal fun outlineReach(style: DrawStyle): Float =
    when (style) {
        Fill -> 0f
        is Stroke -> style.width / 2 * max(a = style.miter, b = SQUARE_CAP_REACH)
    }

/** What [style] paints of this path at most. */
internal fun Path.paintedBounds(style: DrawStyle): Rect {
    val reach = outlineReach(style = style)
    val bounds = getBounds()
    return Rect(
        x = bounds.left - reach,
        y = bounds.top - reach,
        width = bounds.width + 2 * reach,
        height =
            bounds.height + 2 * reach,
    )
}

/**
 * Paints [path] with a pattern without a bitmap of its tile: [drawTile] draws the tile's content
 * in each of [cells], and only what falls on the shape stays. [paint] tells how to lay it over
 * what is there.
 */
internal fun DrawScope.drawPatternCells(
    path: Path,
    style: DrawStyle,
    paint: Paint,
    cells: PatternCells,
    drawTile: DrawScope.() -> Unit,
) {
    // Under a flat matrix there is nothing to see.
    val pixel = pixelIn(contentToDevice = drawContext.canvas.deviceMatrix() * cells.contentMatrix) ?: return
    drawInLayer(bounds = cells.bounds, paint = paint) {
        drawPath(path = path, color = Color.Black, style = style)
        drawInLayer(bounds = cells.bounds, paint = Paint().apply { blendMode = BlendMode.SrcIn }) {
            for (row in cells.rows) {
                for (column in cells.columns) {
                    drawCell(cells = cells, pixel = pixel, column = column, row = row, drawTile = drawTile)
                }
            }
        }
    }
}

/**
 * How far one device pixel reaches along each axis of the content. The axes differ where the shape is
 * stretched or slanted; a line across an axis touches no pixel farther away than that. `null` for
 * a matrix without an inverse.
 */
private fun pixelIn(contentToDevice: Affine): Size? =
    try {
        val toContent = contentToDevice.inverse()
        Size(width = abs(x = toContent.a) + abs(x = toContent.c), height = abs(x = toContent.b) + abs(x = toContent.d))
    } catch (_: ArithmeticException) {
        null
    }

/**
 * Draws one cell. Where two cells share a pixel, each adds its part of it, so that no seam shows.
 * For that the content fills the pixels on that edge: it is one pixel larger towards each neighbour.
 */
private fun DrawScope.drawCell(
    cells: PatternCells,
    pixel: Size,
    column: Int,
    row: Int,
    drawTile: DrawScope.() -> Unit,
) {
    val width = cells.tileWidth
    val height = cells.tileHeight
    val left = overlap(pixel = pixel.width, hasNeighbour = column != cells.columns.first)
    val top = overlap(pixel = pixel.height, hasNeighbour = row != cells.rows.first)
    val right = overlap(pixel = pixel.width, hasNeighbour = column != cells.columns.last)
    val bottom = overlap(pixel = pixel.height, hasNeighbour = row != cells.rows.last)
    withTransform(transformBlock = {
        transform(matrix = cells.contentMatrix.toComposeMatrix())
        translate(left = column * width, top = row * height)
    }) {
        // Towards a neighbour the cell ends at its edge; on the outside a pixel is left for the shape's edge.
        clipRect(
            left = left - pixel.width,
            top = top - pixel.height,
            right = width + pixel.width - right,
            bottom =
                height + pixel.height - bottom,
        ) {
            val cell =
                Rect(
                    x = -pixel.width,
                    y = -pixel.height,
                    width = width + 2 * pixel.width,
                    height =
                        height + 2 * pixel.height,
                )
            drawInLayer(bounds = cell, paint = Paint().apply { blendMode = BlendMode.Plus }) {
                withTransform(transformBlock = {
                    translate(left = -left, top = -top)
                    scale(
                        scaleX = (width + left + right) / width,
                        scaleY = (height + top + bottom) / height,
                        pivot = Offset.Zero,
                    )
                }) {
                    drawTile()
                }
            }
        }
    }
}

/** How far the content of a cell reaches over an edge. */
private fun overlap(
    pixel: Float,
    hasNeighbour: Boolean,
): Float =
    if (hasNeighbour) {
        pixel
    } else {
        0f
    }

private inline fun DrawScope.drawInLayer(
    bounds: Rect,
    paint: Paint,
    draw: DrawScope.() -> Unit,
) {
    drawContext.canvas.saveLayer(bounds = bounds.toComposeRect(), paint = paint)
    try {
        draw()
    } finally {
        drawContext.canvas.restore()
    }
}
