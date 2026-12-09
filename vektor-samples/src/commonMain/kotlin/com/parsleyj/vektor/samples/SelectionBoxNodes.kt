package com.parsleyj.vektor.samples

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style

/** Half the side of a square resize handle, in document units; handles keep this size whatever the shape does. */
internal const val HANDLE_HALF_SIZE: Float = 5f

private const val HANDLE_FILL_CSS: String = "#ffffff"
private const val HANDLE_STROKE_CSS: String = "#4a90e2"
private const val HANDLE_STROKE_WIDTH: Float = 1.5f

/** One handle node of the selection box: which grab point it is and the node drawn for it. */
internal data class HandleNode(
    val kind: HandleKind,
    val node: SvgNode,
)

/**
 * The nine handle nodes of a selection box around a shape with [bounds] and [matrix]. Each handle
 * is a small square (the rotate handle a circle) centred on the origin and moved into place by its
 * own transform, so a drag later only rewrites that transform.
 */
internal fun selectionHandles(
    bounds: Rect,
    matrix: Affine,
): List<HandleNode> =
    HandleKind.entries.map { kind ->
        HandleNode(kind, handleNode(kind, handleTransform(matrix, bounds, kind)))
    }

/** A handle node for [kind] placed by [placement]; the rotate handle is round, the others square. */
private fun handleNode(
    kind: HandleKind,
    placement: Affine,
): SvgNode {
    val style =
        Style(
            fill = Paint.Solid(color(HANDLE_FILL_CSS)),
            stroke = Paint.Solid(color(HANDLE_STROKE_CSS)),
            strokeWidth = HANDLE_STROKE_WIDTH,
        )
    if (kind == HandleKind.Rotate) {
        return Build.circle(cx = 0f, cy = 0f, r = HANDLE_HALF_SIZE, style = style, transform = placement)
    }
    return Build.rect(
        x = -HANDLE_HALF_SIZE,
        y = -HANDLE_HALF_SIZE,
        width = HANDLE_HALF_SIZE * 2f,
        height = HANDLE_HALF_SIZE * 2f,
        style = style,
        transform = placement,
    )
}
