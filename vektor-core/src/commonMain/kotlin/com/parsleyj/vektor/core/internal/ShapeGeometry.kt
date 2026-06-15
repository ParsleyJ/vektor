package com.parsleyj.vektor.core.internal

import com.parsleyj.vektor.core.PathCommand
import com.parsleyj.vektor.core.PathData
import com.parsleyj.vektor.core.Rect
import kotlinx.collections.immutable.persistentListOf

/**
 * Pure shape/path geometry math: the Bézier ellipse approximation, the
 * sharp/rounded rect outlines, ellipse-radius mirroring, and the bounds
 * outset. A stateless collaborator of `BasicShapesProjectGeometry` (the
 * projection-stage contract owner) — no [com.parsleyj.vektor.core.SvgDocument]
 * context, no issue sink, no clip awareness. Sits beside `ArcGeometry`/
 * `PathBounds`.
 */
internal object ShapeGeometry {
    /**
     * The standard Bézier approximation constant for a quarter circle:
     * `4 * (√2 − 1) / 3`. Four cubic Béziers reproduce a circle with maximum
     * radial error of about `0.00027 · r`.
     */
    const val KAPPA: Float = 0.5522847498f

    /**
     * The standard 4-cubic-Bézier ellipse approximation, with the control
     * distance scaled per-axis by [KAPPA]. Starts at the rightmost point and
     * winds clockwise (+y down).
     */
    fun ellipsePath(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
    ): PathData {
        val kx = rx * KAPPA
        val ky = ry * KAPPA
        return PathData(
            persistentListOf(
                PathCommand.MoveTo(cx + rx, cy),
                PathCommand.CubicTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry),
                PathCommand.CubicTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy),
                PathCommand.CubicTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry),
                PathCommand.CubicTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy),
                PathCommand.Close,
            ),
        )
    }

    /**
     * The sharp (un-rounded) rect outline, clockwise from the top-left corner.
     */
    fun sharpRectPath(
        x: Float,
        y: Float,
        w: Float,
        h: Float,
    ): PathData =
        PathData(
            persistentListOf(
                PathCommand.MoveTo(x, y),
                PathCommand.LineTo(x + w, y),
                PathCommand.LineTo(x + w, y + h),
                PathCommand.LineTo(x, y + h),
                PathCommand.Close,
            ),
        )

    /**
     * Rounded rect outline: clockwise from the end of the top-left corner arc,
     * alternating edge [PathCommand.LineTo]s with quarter-ellipse corner cubics
     * ([KAPPA]-scaled controls).
     */
    fun roundedRectPath(
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        rx: Float,
        ry: Float,
    ): PathData {
        val kx = rx * KAPPA
        val ky = ry * KAPPA
        val right = x + w
        val bottom = y + h
        return PathData(
            persistentListOf(
                PathCommand.MoveTo(x + rx, y),
                PathCommand.LineTo(right - rx, y),
                PathCommand.CubicTo(right - rx + kx, y, right, y + ry - ky, right, y + ry),
                PathCommand.LineTo(right, bottom - ry),
                PathCommand.CubicTo(right, bottom - ry + ky, right - rx + kx, bottom, right - rx, bottom),
                PathCommand.LineTo(x + rx, bottom),
                PathCommand.CubicTo(x + rx - kx, bottom, x, bottom - ry + ky, x, bottom - ry),
                PathCommand.LineTo(x, y + ry),
                PathCommand.CubicTo(x, y + ry - ky, x + rx - kx, y, x + rx, y),
                PathCommand.Close,
            ),
        )
    }

    /**
     * Returns the effective radius for one ellipse axis per SVG2 §10.4: a
     * negative [value] is invalid and auto-mirrors to [fallback] if [fallback]
     * is positive; if [fallback] is also non-positive, the element must not
     * render — returns `null`.
     */
    fun mirroredEllipseRadius(
        value: Float,
        fallback: Float,
    ): Float? = if (value < 0f) fallback.takeIf { it > 0f } else value

    /**
     * Returns a new [Rect] expanded by [d] on all four sides (x − d, y − d,
     * width + 2d, height + 2d). Used to outset geometry bounds by half the
     * stroke width.
     */
    fun outset(
        rect: Rect,
        d: Float,
    ): Rect = Rect(rect.x - d, rect.y - d, rect.width + 2f * d, rect.height + 2f * d)
}
