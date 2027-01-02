package com.parsleyj.vektor.document.path.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.internal.domain.EPSILON_JOIN_DEGENERATE
import com.parsleyj.vektor.document.geometry.internal.domain.EPSILON_LENGTH_SQUARED
import com.parsleyj.vektor.document.geometry.internal.domain.EPSILON_NEAR_ZERO
import com.parsleyj.vektor.document.path.ArcCenter
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.arcCenterParameterization
import com.parsleyj.vektor.document.style.StrokeLineJoin
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure, stateless shape-geometry utilities: Bézier ellipse and rect path
 * construction, SVG ellipse-radius mirroring, bounds outset, and
 * stroke-aware bounds with miter analysis.
 *
 * Operates entirely in path-local or geometry-local coordinates — no
 * document context, no issue sink, no clip awareness.
 */
@InternalVektorApi
public object ShapeGeometry {
    /**
     * The standard Bézier approximation constant for a quarter circle:
     * `4 * (√2 − 1) / 3`. Four cubic Béziers reproduce a circle with maximum
     * radial error of about `0.00027 · r`.
     */
    @InternalVektorApi
    public const val KAPPA: Float = 0.5522847498f

    /**
     * The standard 4-cubic-Bézier ellipse approximation, with the control
     * distance scaled per-axis by [KAPPA]. Starts at the rightmost point and
     * winds clockwise (+y down).
     */
    @InternalVektorApi
    public fun ellipsePath(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
    ): PathData {
        val kx = rx * KAPPA
        val ky = ry * KAPPA
        return PathData(
            commands =
                persistentListOf(
                    PathCommand.MoveTo(x = cx + rx, y = cy),
                    PathCommand.CubicTo(x1 = cx + rx, y1 = cy + ky, x2 = cx + kx, y2 = cy + ry, x = cx, y = cy + ry),
                    PathCommand.CubicTo(x1 = cx - kx, y1 = cy + ry, x2 = cx - rx, y2 = cy + ky, x = cx - rx, y = cy),
                    PathCommand.CubicTo(x1 = cx - rx, y1 = cy - ky, x2 = cx - kx, y2 = cy - ry, x = cx, y = cy - ry),
                    PathCommand.CubicTo(x1 = cx + kx, y1 = cy - ry, x2 = cx + rx, y2 = cy - ky, x = cx + rx, y = cy),
                    PathCommand.Close,
                ),
        )
    }

    /**
     * The sharp (un-rounded) rect outline, clockwise from the top-left corner.
     */
    @InternalVektorApi
    public fun sharpRectPath(
        x: Float,
        y: Float,
        w: Float,
        h: Float,
    ): PathData =
        PathData(
            commands =
                persistentListOf(
                    PathCommand.MoveTo(x = x, y = y),
                    PathCommand.LineTo(x = x + w, y = y),
                    PathCommand.LineTo(x = x + w, y = y + h),
                    PathCommand.LineTo(x = x, y = y + h),
                    PathCommand.Close,
                ),
        )

    /**
     * Rounded rect outline: clockwise from the end of the top-left corner arc,
     * alternating edge [PathCommand.LineTo]s with quarter-ellipse corner cubics
     * ([KAPPA]-scaled controls).
     */
    @InternalVektorApi
    public fun roundedRectPath(
        rect: Rect,
        rx: Float,
        ry: Float,
    ): PathData {
        val kx = rx * KAPPA
        val ky = ry * KAPPA
        val x = rect.x
        val y = rect.y
        val right = rect.right
        val bottom = rect.bottom
        return PathData(
            commands =
                persistentListOf(
                    PathCommand.MoveTo(x = x + rx, y = y),
                    PathCommand.LineTo(x = right - rx, y = y),
                    PathCommand.CubicTo(
                        x1 = right - rx + kx,
                        y1 = y,
                        x2 = right,
                        y2 = y + ry - ky,
                        x = right,
                        y =
                            y + ry,
                    ),
                    PathCommand.LineTo(x = right, y = bottom - ry),
                    PathCommand.CubicTo(
                        x1 = right,
                        y1 = bottom - ry + ky,
                        x2 = right - rx + kx,
                        y2 = bottom,
                        x = right - rx,
                        y = bottom,
                    ),
                    PathCommand.LineTo(x = x + rx, y = bottom),
                    PathCommand.CubicTo(
                        x1 = x + rx - kx,
                        y1 = bottom,
                        x2 = x,
                        y2 = bottom - ry + ky,
                        x = x,
                        y = bottom - ry,
                    ),
                    PathCommand.LineTo(x = x, y = y + ry),
                    PathCommand.CubicTo(x1 = x, y1 = y + ry - ky, x2 = x + rx - kx, y2 = y, x = x + rx, y = y),
                    PathCommand.Close,
                ),
        )
    }

    /**
     * Returns the effective radius for one ellipse axis per SVG2 §10.4: a
     * `null` (`auto`) or negative (invalid) [value] auto-mirrors to [fallback]
     * if [fallback] is positive; if [fallback] is absent or non-positive, the
     * element must not render — returns `null`.
     */
    @InternalVektorApi
    public fun mirroredEllipseRadius(
        value: Float?,
        fallback: Float?,
    ): Float? =
        if (value == null || value < 0f) {
            fallback?.let {
                if (it > 0f) {
                    it
                } else {
                    null
                }
            }
        } else {
            value
        }

    /**
     * Returns a new [Rect] expanded by [d] on all four sides (x − d, y − d,
     * width + 2d, height + 2d). Used to outset geometry bounds by half the
     * stroke width.
     */
    @InternalVektorApi
    public fun outset(
        rect: Rect,
        d: Float,
    ): Rect = Rect(x = rect.x - d, y = rect.y - d, width = rect.width + 2f * d, height = rect.height + 2f * d)

    /**
     * The stroke-aware bounding box for [path]: a half-width outset of
     * [geometryBounds] that also accounts for miter spikes at convex joins.
     *
     * For [StrokeLineJoin.Round] and [StrokeLineJoin.Bevel], and for any
     * miter join whose ratio `1/sin(θ/2)` exceeds [miterLimit], the result
     * is `outset(geometryBounds, width / 2)`.
     *
     * For [StrokeLineJoin.Miter], convex join vertices whose miter ratio
     * is `≤ miterLimit` additionally expand the box to include the miter tip.
     *
     * @param path The stroked path (used only for miter join analysis).
     * @param geometryBounds The tight geometry bounds of [path] (pre-stroke).
     * @param width Stroke width (full width; half-width is derived internally).
     * @param lineJoin The stroke line-join style.
     * @param miterLimit SVG `stroke-miterlimit`; miter tips beyond this ratio
     *   are treated as bevel and do not expand the box.
     * @return The stroke-aware bounding [Rect] in the same coordinate space as
     *   [geometryBounds].
     */
    @InternalVektorApi
    public fun strokeBounds(
        path: PathData,
        geometryBounds: Rect,
        width: Float,
        lineJoin: StrokeLineJoin,
        miterLimit: Float,
    ): Rect {
        val hw = width / 2f
        val envelope = outset(rect = geometryBounds, d = hw)
        return when (lineJoin) {
            StrokeLineJoin.Round,
            StrokeLineJoin.Bevel,
            -> envelope

            StrokeLineJoin.Miter ->
                miterAwareStrokeBounds(
                    path = path,
                    envelope = envelope,
                    hw = hw,
                    miterLimit = miterLimit,
                )
        }
    }
}

/**
 * Walks the path's interior join vertices, computes the miter tip for each
 * qualifying join (ratio ≤ miterLimit), and unions those tips into the
 * half-width envelope.
 */
private fun miterAwareStrokeBounds(
    path: PathData,
    envelope: Rect,
    hw: Float,
    miterLimit: Float,
): Rect {
    val acc = MiterAccumulator(initial = envelope)
    val walker = JoinWalker()
    for (cmd in path.commands) {
        walker.advance(cmd = cmd, hw = hw, miterLimit = miterLimit, acc = acc)
    }
    return acc.toRect()
}

/**
 * Accumulates a growing bounding box seeded from an initial [Rect] envelope.
 * Points are added via [unionPoint].
 */
private class MiterAccumulator(
    initial: Rect,
) {
    private var minX = initial.x
    private var minY = initial.y
    private var maxX = initial.right
    private var maxY = initial.bottom

    fun unionPoint(
        x: Float,
        y: Float,
    ) {
        if (x < minX) {
            minX = x
        }
        if (y < minY) {
            minY = y
        }
        if (x > maxX) {
            maxX = x
        }
        if (y > maxY) {
            maxY = y
        }
    }

    fun toRect(): Rect = Rect(x = minX, y = minY, width = maxX - minX, height = maxY - minY)
}

/**
 * Stateful walker that tracks the current path point, subpath start, and the
 * end-tangent of the previous drawn segment. On each new segment it computes
 * the join between the previous segment's end tangent and the new segment's
 * start tangent, evaluating the miter tip if applicable.
 */
private class JoinWalker {
    private var cx = 0f
    private var cy = 0f
    private var sx = 0f
    private var sy = 0f

    // End-tangent (unit direction) of the last drawn segment; null at subpath start.
    private var prevTangentX = 0f
    private var prevTangentY = 0f
    private var hasPrevTangent = false

    fun advance(
        cmd: PathCommand,
        hw: Float,
        miterLimit: Float,
        acc: MiterAccumulator,
    ) {
        when (cmd) {
            is PathCommand.MoveTo -> {
                // Subpath start — reset tangent state
                cx = cmd.x
                cy = cmd.y
                sx = cmd.x
                sy = cmd.y
                hasPrevTangent = false
            }

            is PathCommand.LineTo -> {
                val tangent = lineEndTangent(x0 = cx, y0 = cy, x1 = cmd.x, y1 = cmd.y)
                if (tangent != null) {
                    val tx = tangent.first
                    val ty = tangent.second
                    if (hasPrevTangent) {
                        processMiterJoin(
                            vx = cx,
                            vy = cy,
                            inTx = prevTangentX,
                            inTy = prevTangentY,
                            outTx = tx,
                            outTy = ty,
                            hw = hw,
                            miterLimit = miterLimit,
                            acc = acc,
                        )
                    }
                    prevTangentX = tx
                    prevTangentY = ty
                    hasPrevTangent = true
                }
                cx = cmd.x
                cy = cmd.y
            }

            is PathCommand.CubicTo -> {
                val startTangent =
                    cubicStartTangent(p0x = cx, p0y = cy, p1x = cmd.x1, p1y = cmd.y1, p3x = cmd.x, p3y = cmd.y)
                if (startTangent != null) {
                    val stx = startTangent.first
                    val sty = startTangent.second
                    if (hasPrevTangent) {
                        processMiterJoin(
                            vx = cx,
                            vy = cy,
                            inTx = prevTangentX,
                            inTy = prevTangentY,
                            outTx = stx,
                            outTy = sty,
                            hw = hw,
                            miterLimit = miterLimit,
                            acc = acc,
                        )
                    }
                    // End tangent of cubic is direction from P2 to P3 (with fallback)
                    val endTangent =
                        cubicEndTangent(
                            p0x = cx,
                            p0y = cy,
                            p1x = cmd.x1,
                            p1y = cmd.y1,
                            p2x = cmd.x2,
                            p2y = cmd.y2,
                            p3x = cmd.x,
                            p3y = cmd.y,
                        )
                    if (endTangent != null) {
                        val etx = endTangent.first
                        val ety = endTangent.second
                        prevTangentX = etx
                        prevTangentY = ety
                        hasPrevTangent = true
                    } else {
                        hasPrevTangent = false
                    }
                }
                cx = cmd.x
                cy = cmd.y
            }

            is PathCommand.QuadTo -> {
                val startTangent = quadStartTangent(p0x = cx, p0y = cy, p1x = cmd.x1, p1y = cmd.y1)
                if (startTangent != null) {
                    val stx = startTangent.first
                    val sty = startTangent.second
                    if (hasPrevTangent) {
                        processMiterJoin(
                            vx = cx,
                            vy = cy,
                            inTx = prevTangentX,
                            inTy = prevTangentY,
                            outTx = stx,
                            outTy = sty,
                            hw = hw,
                            miterLimit = miterLimit,
                            acc = acc,
                        )
                    }
                    val endTangent = quadEndTangent(p1x = cmd.x1, p1y = cmd.y1, p2x = cmd.x, p2y = cmd.y)
                    if (endTangent != null) {
                        val etx = endTangent.first
                        val ety = endTangent.second
                        prevTangentX = etx
                        prevTangentY = ety
                        hasPrevTangent = true
                    } else {
                        hasPrevTangent = false
                    }
                }
                cx = cmd.x
                cy = cmd.y
            }

            is PathCommand.ArcTo -> {
                val arcCenter = arcCenterParameterization(x0 = cx, y0 = cy, arc = cmd)
                val startTangent =
                    if (arcCenter != null) {
                        arcStartTangent(center = arcCenter)
                    } else {
                        lineEndTangent(x0 = cx, y0 = cy, x1 = cmd.x, y1 = cmd.y)
                    }
                if (startTangent != null) {
                    val stx = startTangent.first
                    val sty = startTangent.second
                    if (hasPrevTangent) {
                        processMiterJoin(
                            vx = cx,
                            vy = cy,
                            inTx = prevTangentX,
                            inTy = prevTangentY,
                            outTx = stx,
                            outTy = sty,
                            hw = hw,
                            miterLimit = miterLimit,
                            acc = acc,
                        )
                    }
                    val endTangent =
                        if (arcCenter != null) {
                            arcEndTangent(center = arcCenter)
                        } else {
                            lineEndTangent(x0 = cx, y0 = cy, x1 = cmd.x, y1 = cmd.y)
                        }
                    if (endTangent != null) {
                        val etx = endTangent.first
                        val ety = endTangent.second
                        prevTangentX = etx
                        prevTangentY = ety
                        hasPrevTangent = true
                    } else {
                        hasPrevTangent = false
                    }
                }
                cx = cmd.x
                cy = cmd.y
            }

            PathCommand.Close -> {
                // Closing join: the segment from current point back to subpath start
                val closeTangent = lineEndTangent(x0 = cx, y0 = cy, x1 = sx, y1 = sy)
                if (closeTangent != null && hasPrevTangent) {
                    val closeTx = closeTangent.first
                    val closeTy = closeTangent.second
                    processMiterJoin(
                        vx = cx,
                        vy = cy,
                        inTx = prevTangentX,
                        inTy = prevTangentY,
                        outTx = closeTx,
                        outTy = closeTy,
                        hw = hw,
                        miterLimit = miterLimit,
                        acc = acc,
                    )
                }
                cx = sx
                cy = sy
                hasPrevTangent = false
            }
        }
    }
}

/**
 * Computes the miter tip at a join vertex and, if within [miterLimit], unions
 * it into [acc].
 *
 * The join is at ([vx], [vy]). [inTx]/[inTy] is the unit end-tangent of the
 * incoming segment; [outTx]/[outTy] is the unit start-tangent of the outgoing
 * segment (both pointing away from the vertex).
 *
 * The miter tip lies on the OUTER bisector at distance hw * miterRatio
 * from the vertex.
 */
private fun processMiterJoin(
    vx: Float,
    vy: Float,
    inTx: Float,
    inTy: Float,
    outTx: Float,
    outTy: Float,
    hw: Float,
    miterLimit: Float,
    acc: MiterAccumulator,
) {
    // Outer bisector: sum of the right-hand normals to the two tangents.
    // Right-hand normal of unit vector (a, b) is (b, -a).
    // This bisects the miter (outer) side of the join regardless of CW/CCW winding.
    val bisX = inTy + outTy
    val bisY = -(inTx + outTx)
    val bisLen = sqrt(x = bisX * bisX + bisY * bisY)
    if (bisLen < EPSILON_JOIN_DEGENERATE) {
        return
    } // near-straight join — no miter spike

    // Half-angle α: the exterior half-angle at the join.
    // Each right-hand normal is a unit vector, so
    //   |n_in + n_out| = 2·sin(α)   (vector addition of two unit vectors at angle 2α apart)
    // SVG miter ratio = 1/sin(α), so we can recover:
    //   sinAlpha = bisLen / 2
    //   miterRatio = 1 / sinAlpha
    val sinAlpha = bisLen / 2f
    if (sinAlpha < EPSILON_JOIN_DEGENERATE) {
        return
    } // degenerate (tangents anti-parallel)

    val miterRatio = 1f / sinAlpha
    if (miterRatio > miterLimit) {
        return
    } // join beveled, no extra extent

    val tipDist = hw * miterRatio
    val bisUnitX = bisX / bisLen
    val bisUnitY = bisY / bisLen
    acc.unionPoint(x = vx + tipDist * bisUnitX, y = vy + tipDist * bisUnitY)
}

/**
 * Unit tangent of a line from (x0,y0) to (x1,y1), pointing in the direction
 * of travel. Returns `null` for a zero-length segment.
 */
private fun lineEndTangent(
    x0: Float,
    y0: Float,
    x1: Float,
    y1: Float,
): Pair<Float, Float>? {
    val dx = x1 - x0
    val dy = y1 - y0
    val len = sqrt(x = dx * dx + dy * dy)
    if (len < EPSILON_NEAR_ZERO) {
        return null
    }
    return (dx / len) to (dy / len)
}

/**
 * Start tangent of a cubic Bézier (direction from P0 toward P1, with fallback
 * toward P3). Returns `null` for a degenerate curve.
 */
private fun cubicStartTangent(
    p0x: Float,
    p0y: Float,
    p1x: Float,
    p1y: Float,
    p3x: Float,
    p3y: Float,
): Pair<Float, Float>? {
    var dx = p1x - p0x
    var dy = p1y - p0y
    if (dx * dx + dy * dy < EPSILON_LENGTH_SQUARED) {
        dx = p3x - p0x
        dy = p3y - p0y
    }
    val len = sqrt(x = dx * dx + dy * dy)
    if (len < EPSILON_NEAR_ZERO) {
        return null
    }
    return (dx / len) to (dy / len)
}

/**
 * End tangent of a cubic Bézier (direction from P2 toward P3, with fallback
 * from P1 toward P3, then P0 toward P3). Returns `null` for a degenerate curve.
 */
private fun cubicEndTangent(
    p0x: Float,
    p0y: Float,
    p1x: Float,
    p1y: Float,
    p2x: Float,
    p2y: Float,
    p3x: Float,
    p3y: Float,
): Pair<Float, Float>? {
    var dx = p3x - p2x
    var dy = p3y - p2y
    if (dx * dx + dy * dy < EPSILON_LENGTH_SQUARED) {
        dx = p3x - p1x
        dy = p3y - p1y
    }
    if (dx * dx + dy * dy < EPSILON_LENGTH_SQUARED) {
        dx = p3x - p0x
        dy = p3y - p0y
    }
    val len = sqrt(x = dx * dx + dy * dy)
    if (len < EPSILON_NEAR_ZERO) {
        return null
    }
    return (dx / len) to (dy / len)
}

/**
 * Start tangent of a quadratic Bézier (P0→P1 direction, with fallback P0→P2).
 */
private fun quadStartTangent(
    p0x: Float,
    p0y: Float,
    p1x: Float,
    p1y: Float,
): Pair<Float, Float>? {
    val dx = p1x - p0x
    val dy = p1y - p0y
    val len = sqrt(x = dx * dx + dy * dy)
    if (len < EPSILON_NEAR_ZERO) {
        return null
    }
    return (dx / len) to (dy / len)
}

/**
 * End tangent of a quadratic Bézier (P1→P2 direction).
 */
private fun quadEndTangent(
    p1x: Float,
    p1y: Float,
    p2x: Float,
    p2y: Float,
): Pair<Float, Float>? {
    val dx = p2x - p1x
    val dy = p2y - p1y
    val len = sqrt(x = dx * dx + dy * dy)
    if (len < EPSILON_NEAR_ZERO) {
        return null
    }
    return (dx / len) to (dy / len)
}

/**
 * Start tangent of an arc at theta1: the unit tangent to the ellipse
 * perpendicular to the radius at theta1, in the direction of deltaTheta.
 *
 * The ellipse tangent at angle θ is:
 *   (-rx·sinθ·cosφ − ry·cosθ·sinφ, −rx·sinθ·sinφ + ry·cosθ·cosφ) · sign(deltaTheta)
 */
private fun arcStartTangent(center: ArcCenter): Pair<Float, Float>? {
    val theta = center.theta1
    val sign =
        if (center.deltaTheta >= 0f) {
            1f
        } else {
            -1f
        }
    return arcTangentAt(center = center, theta = theta, sign = sign)
}

/**
 * End tangent of an arc at theta1+deltaTheta in the direction of travel.
 */
private fun arcEndTangent(center: ArcCenter): Pair<Float, Float>? {
    val theta = center.theta1 + center.deltaTheta
    val sign =
        if (center.deltaTheta >= 0f) {
            1f
        } else {
            -1f
        }
    return arcTangentAt(center = center, theta = theta, sign = sign)
}

private fun arcTangentAt(
    center: ArcCenter,
    theta: Float,
    sign: Float,
): Pair<Float, Float>? {
    val dx = sign * (-center.rx * sin(x = theta) * center.cosPhi - center.ry * cos(x = theta) * center.sinPhi)
    val dy = sign * (-center.rx * sin(x = theta) * center.sinPhi + center.ry * cos(x = theta) * center.cosPhi)
    val len = sqrt(x = dx * dx + dy * dy)
    if (len < EPSILON_NEAR_ZERO) {
        return null
    }
    return (dx / len) to (dy / len)
}
