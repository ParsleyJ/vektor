package com.parsleyj.vektor.core.path

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The center parameterization of an SVG elliptical arc — the output of
 * [arcCenterParameterization] (SVG spec §B.2.4 / F.6.5).
 *
 * [rx]/[ry] are the CORRECTED radii: absolute values, scaled up when
 * the endpoints are too far apart for the authored radii (F.6.6).
 * [theta1] is the start angle and [deltaTheta] the signed sweep, both
 * in radians on the unit circle before the ellipse's radius scaling
 * and [cosPhi]/[sinPhi] x-axis rotation are applied.
 *
 * @property cx the ellipse center x.
 * @property cy the ellipse center y.
 */
public data class ArcCenter(
    val cx: Float,
    val cy: Float,
    val rx: Float,
    val ry: Float,
    val cosPhi: Float,
    val sinPhi: Float,
    val theta1: Float,
    val deltaTheta: Float,
)

/**
 * Convert an [PathCommand.ArcTo] from endpoint to center
 * parameterization, given the current point ([x0], [y0]).
 *
 * Returns `null` for the spec's degenerate cases — zero radius on
 * either axis, or coincident endpoints — which render as a straight
 * line to the endpoint (zero radius) or nothing (no movement).
 *
 * Shared by the projection (arc bounding boxes) and the renderer's
 * arc-to-cubic conversion, so the radius-correction rules live in
 * exactly one place. Public because the renderer lives in a separate
 * module — treat it as low-level geometry API, not a stable surface
 * for general consumers.
 */
public fun arcCenterParameterization(
    x0: Float,
    y0: Float,
    arc: PathCommand.ArcTo,
): ArcCenter? {
    if (arc.rx == 0f || arc.ry == 0f) {
        return null
    }
    if (x0 == arc.x && y0 == arc.y) {
        return null
    }
    var rx = abs(arc.rx)
    var ry = abs(arc.ry)
    val cosPhi = cos(arc.xAxisRotation)
    val sinPhi = sin(arc.xAxisRotation)

    // F.6.5.1: midpoint-relative coordinates in the rotated frame.
    val dx2 = (x0 - arc.x) / 2f
    val dy2 = (y0 - arc.y) / 2f
    val x1p = cosPhi * dx2 + sinPhi * dy2
    val y1p = -sinPhi * dx2 + cosPhi * dy2

    // F.6.6: scale radii up when no ellipse with the authored radii
    // can reach both endpoints.
    val lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry)
    if (lambda > 1f) {
        val scale = sqrt(lambda)
        rx *= scale
        ry *= scale
    }

    // F.6.5.2: center in the rotated frame. The sign picks which of the
    // two candidate centers honours the largeArc/sweep flags.
    val x1ps = x1p * x1p
    val y1ps = y1p * y1p
    val rxs = rx * rx
    val rys = ry * ry
    val sign =
        if (arc.largeArc == arc.sweep) {
            -1f
        } else {
            1f
        }
    val sq = max(0f, (rxs * rys - rxs * y1ps - rys * x1ps) / (rxs * y1ps + rys * x1ps))
    val coef = sign * sqrt(sq)
    val cxp = coef * (rx * y1p / ry)
    val cyp = coef * -(ry * x1p / rx)

    // F.6.5.3: back to the original frame.
    val cx = cosPhi * cxp - sinPhi * cyp + (x0 + arc.x) / 2f
    val cy = sinPhi * cxp + cosPhi * cyp + (y0 + arc.y) / 2f

    // F.6.5.5/6: start angle and sweep extent.
    val ux = (x1p - cxp) / rx
    val uy = (y1p - cyp) / ry
    val vx = (-x1p - cxp) / rx
    val vy = (-y1p - cyp) / ry
    val theta1 = angleSign(uy) * acosClamped(ux / norm(ux, uy))
    var deltaTheta =
        angleSign(ux * vy - uy * vx) *
            acosClamped((ux * vx + uy * vy) / (norm(ux, uy) * norm(vx, vy)))
    if (!arc.sweep && deltaTheta > 0f) {
        deltaTheta -= 2f * PI.toFloat()
    } else if (arc.sweep && deltaTheta < 0f) {
        deltaTheta += 2f * PI.toFloat()
    }

    return ArcCenter(cx, cy, rx, ry, cosPhi, sinPhi, theta1, deltaTheta)
}

private fun norm(
    x: Float,
    y: Float,
): Float = sqrt(x * x + y * y)

private fun angleSign(v: Float): Float =
    if (v < 0f) {
        -1f
    } else {
        1f
    }

private fun acosClamped(v: Float): Float = acos(v.coerceIn(-1f, 1f))
