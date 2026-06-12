package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Path
import com.parsleyj.vektor.core.PathCommand
import com.parsleyj.vektor.core.arcCenterParameterization
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Emit [arc] onto [path] as cubic Bézier segments — the SVG spec's
 * endpoint arc lowered via the shared center parameterization in
 * `:vektor-core` ([arcCenterParameterization], spec F.6.5; the same
 * helper the projection uses for arc bounds, so the radius-correction
 * rules live once).
 *
 * The sweep splits into one cubic per quarter-turn (1–4 segments for a
 * legal arc), each using the standard tangent-scaled control offset
 * `t = 4/3 · tan(Δ/4)` — the same approximation as the projection's
 * KAPPA circle, with max radial error ≈ 0.027% of the radius.
 *
 * Degenerate cases per spec: a zero radius draws a straight line to
 * the endpoint; coincident endpoints draw nothing. The current point
 * ([x0], [y0]) must be tracked by the caller.
 */
internal fun emitArcAsCubics(path: Path, x0: Float, y0: Float, arc: PathCommand.ArcTo) {
    val center = arcCenterParameterization(x0, y0, arc)
    if (center == null) {
        // Zero radius → straight line; coincident endpoints → no-op
        // (lineTo to the same point is harmless and keeps it simple).
        if (x0 != arc.x || y0 != arc.y) path.lineTo(arc.x, arc.y)
        return
    }
    val segments = ceil(abs(center.deltaTheta) / (PI.toFloat() / 2f)).toInt().coerceAtLeast(1)
    val deltaPerSegment = center.deltaTheta / segments
    val t = (4f / 3f) * tan(deltaPerSegment / 4f)
    val rx = center.rx
    val ry = center.ry
    val cosPhi = center.cosPhi
    val sinPhi = center.sinPhi

    var theta = center.theta1
    for (s in 0 until segments) {
        val cos1 = cos(theta)
        val sin1 = sin(theta)
        val theta2 = theta + deltaPerSegment
        val cos2 = cos(theta2)
        val sin2 = sin(theta2)
        // Ellipse point E(θ) and tangent E'(θ), rotated by φ about the center:
        // control1 = E(θ1) + t·E'(θ1), control2 = E(θ2) − t·E'(θ2).
        val c1x = center.cx + cosPhi * rx * (cos1 - t * sin1) - sinPhi * ry * (sin1 + t * cos1)
        val c1y = center.cy + sinPhi * rx * (cos1 - t * sin1) + cosPhi * ry * (sin1 + t * cos1)
        val c2x = center.cx + cosPhi * rx * (cos2 + t * sin2) - sinPhi * ry * (sin2 - t * cos2)
        val c2y = center.cy + sinPhi * rx * (cos2 + t * sin2) + cosPhi * ry * (sin2 - t * cos2)
        val isLast = s == segments - 1
        // Land the final segment exactly on the authored endpoint so
        // float drift never leaves the subpath open.
        val ex = if (isLast) arc.x else center.cx + cosPhi * rx * cos2 - sinPhi * ry * sin2
        val ey = if (isLast) arc.y else center.cy + sinPhi * rx * cos2 + cosPhi * ry * sin2
        path.cubicTo(c1x, c1y, c2x, c2y, ex, ey)
        theta = theta2
    }
}
