package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.scene.internal.domain.paints
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/**
 * Most cells that are drawn one by one. All that the shape has count, not only the visible ones: a canvas
 * doesn't tell on every platform what of it can be seen.
 */
private const val MAX_PATTERN_CELLS = 16

/**
 * Most nodes that the cells may draw together, a text counted as [TEXT_COST] nodes. That takes about 10 ms on a
 * desktop computer, as long as a bitmap at the area limit takes without its content. More would make panning slower.
 */
private const val MAX_CELL_NODES = 5_000L

/** How many simple shapes take as long to draw as one text. */
private const val TEXT_COST = 5L

/** Part of a tile that a shape may reach into the next cell by Float noise: 0.01 pixels of 1,000. */
private const val CELL_NOISE = 1e-5f

/** Small repeated cells are visibly distorted by the one-pixel overlap. */
private const val MIN_OVERLAPPED_CELL_PX = 64

/**
 * The repeats of a tile over a bitmap limit that a shape has, to be drawn one by one at full
 * sharpness, because the canvas leaves out what isn't visible.
 *
 * @property bounds what the shape paints, in its user space.
 * @property contentMatrix the tile's content to the shape's user space.
 * @property tileWidth width of the tile in units of its content.
 * @property tileHeight height of the tile in units of its content.
 * @property columns repeats of the tile along its width; 0 is the one at the pattern's origin.
 * @property rows repeats of the tile along its height.
 */
internal data class PatternCells(
    val bounds: Rect,
    val contentMatrix: Affine,
    val tileWidth: Float,
    val tileHeight: Float,
    val columns: IntRange,
    val rows: IntRange,
)

/**
 * The cells of [pattern] under [bounds], which is what the shape paints in its user space.
 * [deviceTransform] maps that space to device pixels. `null` when a bitmap is better: for a tile
 * within the bitmap limits, and for content that takes long to draw once for every cell.
 */
internal fun largePatternCells(
    pattern: ResolvedPaint.Pattern,
    bounds: Rect,
    deviceTransform: Affine,
): PatternCells? {
    val tile =
        patternTileGeometry(
            tileRect = pattern.tileRect,
            transform = pattern.transform,
            deviceTransform = deviceTransform,
        )
    if (!tile.isReduced) {
        return null
    }
    val shown =
        try {
            val cellMatrix =
                tile.localMatrix * Affine.scale(sx = tile.bitmapWidth.toFloat(), sy = tile.bitmapHeight.toFloat())
            cellMatrix.inverse().apply(r = bounds)
        } catch (_: ArithmeticException) {
            return null
        }
    val left = floor(x = shown.x + CELL_NOISE)
    val top = floor(x = shown.y + CELL_NOISE)
    val right = max(a = left, b = ceil(x = shown.right - CELL_NOISE) - 1f)
    val bottom = max(a = top, b = ceil(x = shown.bottom - CELL_NOISE) - 1f)
    if ((right > left && tile.bitmapWidth < MIN_OVERLAPPED_CELL_PX) ||
        (bottom > top && tile.bitmapHeight < MIN_OVERLAPPED_CELL_PX)
    ) {
        return null
    }
    val count = (right - left + 1f) * (bottom - top + 1f)
    val isQuick = count <= 1f || (count <= MAX_PATTERN_CELLS && count * pattern.tile.drawingCost() <= MAX_CELL_NODES)
    return if (isQuick) {
        PatternCells(
            bounds = bounds,
            contentMatrix = tile.localMatrix * Affine.scale(sx = tile.contentScaleX, sy = tile.contentScaleY),
            tileWidth = tile.bitmapWidth / tile.contentScaleX,
            tileHeight = tile.bitmapHeight / tile.contentScaleY,
            columns = left.toInt()..right.toInt(),
            rows = top.toInt()..bottom.toInt(),
        )
    } else {
        null
    }
}

/**
 * How long these nodes take to draw, in simple shapes. A mask, a filter or a pattern makes bitmaps
 * of its own, so it counts as too much for a second cell.
 */
private fun List<Renderable>.drawingCost(): Long =
    sumOf { node ->
        when (node) {
            is Container -> {
                if (node.mask != null || node.effect != null || node.viewportFill.isPattern()) {
                    MAX_CELL_NODES
                } else {
                    1 + node.children.drawingCost()
                }
            }

            is PathLike -> {
                if (node.fill.isPattern() || node.stroke?.paint.isPattern()) {
                    MAX_CELL_NODES
                } else {
                    1
                }
            }

            is TextLike -> {
                if (node.runs.any { run -> run.style.paints().any { it.isPattern() } }) {
                    MAX_CELL_NODES
                } else {
                    TEXT_COST
                }
            }

            is ImageLike,
            is SlotMarker,
            -> {
                1
            }
        }
    }

private fun ResolvedPaint?.isPattern(): Boolean =
    when (this) {
        is ResolvedPaint.Pattern -> true

        null,
        ResolvedPaint.None,
        is ResolvedPaint.Solid,
        is ResolvedPaint.Linear,
        is ResolvedPaint.Radial,
        -> false
    }
