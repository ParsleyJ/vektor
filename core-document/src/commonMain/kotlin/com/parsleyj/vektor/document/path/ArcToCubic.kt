package com.parsleyj.vektor.document.path

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Lower [arc] to cubic Bézier segments — the SVG endpoint arc via the
 * shared center parameterization ([arcCenterParameterization], spec
 * F.6.5; the same helper the projection uses for arc bounds, so the
 * radius-correction rules live once).
 *
 * The sweep splits into one cubic per quarter-turn (1–4 segments for a
 * legal arc), each using the standard tangent-scaled control offset
 * `t = 4/3 · tan(Δ/4)` — the same approximation as the projection's
 * KAPPA circle, with max radial error ≈ 0.027% of the radius. The
 * final segment lands exactly on the authored endpoint so float drift
 * never leaves the subpath open.
 *
 * Returns an EMPTY list for the spec's degenerate cases (zero radius,
 * coincident endpoints): the caller draws a straight line to the
 * endpoint instead, which is exact for zero radius and a harmless
 * no-op for coincident endpoints.
 */
public fun arcToCubics(
    x0: Float,
    y0: Float,
    arc: PathCommand.ArcTo,
): List<PathCommand.CubicTo> {
    val center = arcCenterParameterization(x0 = x0, y0 = y0, arc = arc) ?: return emptyList()
    val segments = ceil(x = abs(x = center.deltaTheta) / (PI.toFloat() / 2f)).toInt().coerceAtLeast(minimumValue = 1)
    val deltaPerSegment = center.deltaTheta / segments
    val t = (4f / 3f) * tan(x = deltaPerSegment / 4f)
    val rx = center.rx
    val ry = center.ry
    val cosPhi = center.cosPhi
    val sinPhi = center.sinPhi

    val out = ArrayList<PathCommand.CubicTo>(segments)
    var theta = center.theta1
    for (s in 0 until segments) {
        val cos1 = cos(x = theta)
        val sin1 = sin(x = theta)
        val theta2 = theta + deltaPerSegment
        val cos2 = cos(x = theta2)
        val sin2 = sin(x = theta2)
        // Ellipse point E(θ) and tangent E'(θ), rotated by φ about the center:
        // control1 = E(θ1) + t·E'(θ1), control2 = E(θ2) − t·E'(θ2).
        val c1x = center.cx + cosPhi * rx * (cos1 - t * sin1) - sinPhi * ry * (sin1 + t * cos1)
        val c1y = center.cy + sinPhi * rx * (cos1 - t * sin1) + cosPhi * ry * (sin1 + t * cos1)
        val c2x = center.cx + cosPhi * rx * (cos2 + t * sin2) - sinPhi * ry * (sin2 - t * cos2)
        val c2y = center.cy + sinPhi * rx * (cos2 + t * sin2) + cosPhi * ry * (sin2 - t * cos2)
        val isLast = s == segments - 1
        val ex =
            if (isLast) {
                arc.x
            } else {
                center.cx + cosPhi * rx * cos2 - sinPhi * ry * sin2
            }
        val ey =
            if (isLast) {
                arc.y
            } else {
                center.cy + sinPhi * rx * cos2 + cosPhi * ry * sin2
            }
        out += PathCommand.CubicTo(x1 = c1x, y1 = c1y, x2 = c2x, y2 = c2y, x = ex, y = ey)
        theta = theta2
    }
    return out
}
