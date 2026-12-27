package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Offset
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
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.render.internal.domain.PatternCells
import kotlin.math.max

/** How far a square cap's corner is from the end of the line, in half stroke widths. */
private const val SQUARE_CAP_REACH = 1.4142135f

/** What [style] paints of this path at most, with the spikes of a stroke's corners. */
internal fun Path.paintedBounds(style: DrawStyle): Rect {
    val reach =
        when (style) {
            Fill -> 0f
            is Stroke -> style.width / 2 * max(style.miter, SQUARE_CAP_REACH)
        }
    val bounds = getBounds()
    return Rect(bounds.left - reach, bounds.top - reach, bounds.width + 2 * reach, bounds.height + 2 * reach)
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
    drawInLayer(cells.bounds, paint) {
        drawPath(path, Color.Black, style = style)
        drawInLayer(cells.bounds, Paint().apply { blendMode = BlendMode.SrcIn }) {
            for (row in cells.rows) {
                for (column in cells.columns) {
                    drawCell(cells, column, row, drawTile)
                }
            }
        }
    }
}

/**
 * Draws one cell. Where two cells share a pixel, each adds its part of it, so that no seam shows.
 * For that the content fills the pixels on that edge: it is one pixel larger towards each neighbour.
 */
private fun DrawScope.drawCell(
    cells: PatternCells,
    column: Int,
    row: Int,
    drawTile: DrawScope.() -> Unit,
) {
    val width = cells.tileWidth
    val height = cells.tileHeight
    val pixel = cells.pixel
    val left = overlap(pixel, hasNeighbour = column != cells.columns.first)
    val top = overlap(pixel, hasNeighbour = row != cells.rows.first)
    val right = overlap(pixel, hasNeighbour = column != cells.columns.last)
    val bottom = overlap(pixel, hasNeighbour = row != cells.rows.last)
    withTransform({
        transform(cells.contentMatrix.toComposeMatrix())
        translate(column * width, row * height)
    }) {
        // Towards a neighbour the cell ends at its edge; on the outside a pixel is left for the shape's edge.
        clipRect(left - pixel, top - pixel, width + pixel - right, height + pixel - bottom) {
            val cell = Rect(-pixel, -pixel, width + 2 * pixel, height + 2 * pixel)
            drawInLayer(cell, Paint().apply { blendMode = BlendMode.Plus }) {
                withTransform({
                    translate(-left, -top)
                    scale((width + left + right) / width, (height + top + bottom) / height, Offset.Zero)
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
    drawContext.canvas.saveLayer(bounds.toComposeRect(), paint)
    try {
        draw()
    } finally {
        drawContext.canvas.restore()
    }
}
