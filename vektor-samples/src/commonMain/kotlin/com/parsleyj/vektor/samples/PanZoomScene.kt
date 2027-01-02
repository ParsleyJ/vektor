package com.parsleyj.vektor.samples

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/** Number of cells the grid divides the document into along each axis. */
private const val GRID_DIVISIONS: Int = 10
private const val GRID_CSS: String = "#c9d3dc"
private const val GRID_STROKE_WIDTH: Float = 0.5f
private const val CIRCLE_CSS: String = "#4a90e2"
private const val RECT_CSS: String = "#2f7d5b"
private const val TRIANGLE_CSS: String = "#9b59b6"
private const val ELLIPSE_CSS: String = "#e2844a"
private const val CIRCLE_CX: Float = 50f
private const val CIRCLE_CY: Float = 50f
private const val CIRCLE_R: Float = 20f
private const val RECT_X: Float = 110f
private const val RECT_Y: Float = 30f
private const val RECT_WIDTH: Float = 60f
private const val RECT_HEIGHT: Float = 40f
private const val ELLIPSE_CX: Float = 60f
private const val ELLIPSE_CY: Float = 150f
private const val ELLIPSE_RX: Float = 30f
private const val ELLIPSE_RY: Float = 18f
private const val TRIANGLE_LEFT_X: Float = 120f
private const val TRIANGLE_RIGHT_X: Float = 180f
private const val TRIANGLE_BASE_Y: Float = 180f
private const val TRIANGLE_TIP_X: Float = 150f
private const val TRIANGLE_TIP_Y: Float = 115f
private const val ROTATED_RECT_X: Float = 130f
private const val ROTATED_RECT_Y: Float = 120f
private const val ROTATED_RECT_SIZE: Float = 24f
private const val ROTATED_RECT_TURN_RADIANS: Float = 0.5f

/**
 * The document the pan-and-zoom viewer shows: a grid of thin lines and a handful of shapes arranged
 * over the square viewBox, so every pan and zoom makes visible detail move.
 */
internal fun buildPanZoomDocument(): SvgDocument {
    val root =
        Build.svg(
            viewBox = fullViewBox(),
            children = persistentListOf(gridGroup(), circle(), rect(), triangle(), ellipse(), rotatedRect()),
        )
    return Build.document(root = root)
}

/** A group of evenly spaced thin lines covering the viewBox in both directions. */
private fun gridGroup(): SvgNode {
    val gridStyle =
        Style(
            stroke = Paint.Solid(color = color(css = GRID_CSS)),
            strokeWidth = GRID_STROKE_WIDTH,
        )
    val step = REACTIVE_VIEWBOX_SIZE / GRID_DIVISIONS
    val lines: List<SvgNode> =
        (0..GRID_DIVISIONS).flatMap { index ->
            val offset = index * step
            listOf(
                Build.line(x1 = 0f, y1 = offset, x2 = REACTIVE_VIEWBOX_SIZE, y2 = offset, style = gridStyle),
                Build.line(x1 = offset, y1 = 0f, x2 = offset, y2 = REACTIVE_VIEWBOX_SIZE, style = gridStyle),
            )
        }
    return Build.g(children = lines.toPersistentList())
}

private fun circle(): SvgNode =
    Build.circle(cx = CIRCLE_CX, cy = CIRCLE_CY, r = CIRCLE_R, style = solid(css = CIRCLE_CSS))

private fun rect(): SvgNode =
    Build.rect(x = RECT_X, y = RECT_Y, width = RECT_WIDTH, height = RECT_HEIGHT, style = solid(css = RECT_CSS))

private fun triangle(): SvgNode =
    Build.polygon(
        points =
            persistentListOf(
                Point(x = TRIANGLE_LEFT_X, y = TRIANGLE_BASE_Y),
                Point(x = TRIANGLE_RIGHT_X, y = TRIANGLE_BASE_Y),
                Point(x = TRIANGLE_TIP_X, y = TRIANGLE_TIP_Y),
            ),
        style = solid(css = TRIANGLE_CSS),
    )

private fun ellipse(): SvgNode =
    Build.ellipse(cx = ELLIPSE_CX, cy = ELLIPSE_CY, rx = ELLIPSE_RX, ry = ELLIPSE_RY, style = solid(css = ELLIPSE_CSS))

/** A small square turned about its own centre, so the scene has a non-axis-aligned edge. */
private fun rotatedRect(): SvgNode {
    val centre = ROTATED_RECT_X + ROTATED_RECT_SIZE / 2f
    val middle = ROTATED_RECT_Y + ROTATED_RECT_SIZE / 2f
    return Build.rect(
        x = ROTATED_RECT_X,
        y = ROTATED_RECT_Y,
        width = ROTATED_RECT_SIZE,
        height = ROTATED_RECT_SIZE,
        style = solid(css = RECT_CSS),
        transform = Affine.rotate(radians = ROTATED_RECT_TURN_RADIANS, cx = centre, cy = middle),
    )
}

private fun solid(css: String): Style = Style(fill = Paint.Solid(color = color(css = css)))
