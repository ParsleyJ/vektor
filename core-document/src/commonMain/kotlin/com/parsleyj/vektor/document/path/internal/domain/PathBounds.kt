package com.parsleyj.vektor.document.path.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.internal.domain.EPSILON_ARC_ANGLE
import com.parsleyj.vektor.document.geometry.internal.domain.EPSILON_NEAR_ZERO
import com.parsleyj.vektor.document.path.ArcCenter
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.arcCenterParameterization
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Binomial coefficient for the two interior terms of a cubic Bézier. */
@InternalVektorApi
public const val CUBIC_CONTROL_COEFFICIENT: Float = 3f

/** Coefficient of `a * c` in the quadratic discriminant `b*b - 4*a*c`. */
private const val DISCRIMINANT_COEFFICIENT: Float = 4f

/**
 * Compute a COVERING axis-aligned bounding box for [data] in path-local
 * space, or `null` when the path has no geometry (no commands, or only
 * [PathCommand.Close]).
 *
 * Covering, not tight: Bézier segments contribute their control-point
 * hull (a curve never leaves it), and an [PathCommand.ArcTo]
 * contributes the FULL rotated-ellipse box around its computed center
 * — both can exceed the drawn geometry but never undershoot it. That
 * is the contract consumers rely on (the renderer's `saveLayer` rect
 * clips to bounds; container unions and slot bounds want supersets).
 * Tightening to curve extrema is a documented follow-up.
 */
@InternalVektorApi
public fun pathBounds(data: PathData): Rect? {
    val box = BoundsAccumulator()

    // Current point and subpath start; (0,0) until the first MoveTo —
    // drawing commands include it defensively so a MoveTo-less DSL path
    // is still covered.
    var cx = 0f
    var cy = 0f
    var sx = 0f
    var sy = 0f
    for (cmd in data.commands) {
        when (cmd) {
            is PathCommand.MoveTo -> {
                box.add(x = cmd.x, y = cmd.y)
                cx = cmd.x
                cy = cmd.y
                sx = cmd.x
                sy = cmd.y
            }

            is PathCommand.LineTo -> {
                box.add(x = cx, y = cy)
                box.add(x = cmd.x, y = cmd.y)
                cx = cmd.x
                cy = cmd.y
            }

            is PathCommand.CubicTo -> {
                box.add(x = cx, y = cy)
                box.add(x = cmd.x1, y = cmd.y1)
                box.add(x = cmd.x2, y = cmd.y2)
                box.add(x = cmd.x, y = cmd.y)
                cx = cmd.x
                cy = cmd.y
            }

            is PathCommand.QuadTo -> {
                box.add(x = cx, y = cy)
                box.add(x = cmd.x1, y = cmd.y1)
                box.add(x = cmd.x, y = cmd.y)
                cx = cmd.x
                cy = cmd.y
            }

            is PathCommand.ArcTo -> {
                box.add(x = cx, y = cy)
                box.add(x = cmd.x, y = cmd.y)
                val center = arcCenterParameterization(x0 = cx, y0 = cy, arc = cmd)
                if (center != null) {
                    // Extents of the rotated ellipse: the box that covers
                    // any sweep of it.
                    val rxCos = center.rx * center.cosPhi
                    val rxSin = center.rx * center.sinPhi
                    val ryCos = center.ry * center.cosPhi
                    val rySin = center.ry * center.sinPhi
                    val ex = sqrt(x = rxCos * rxCos + rySin * rySin)
                    val ey = sqrt(x = rxSin * rxSin + ryCos * ryCos)
                    box.add(x = center.cx - ex, y = center.cy - ey)
                    box.add(x = center.cx + ex, y = center.cy + ey)
                }
                cx = cmd.x
                cy = cmd.y
            }

            PathCommand.Close -> {
                cx = sx
                cy = sy
            }
        }
    }
    return box.toRect()
}

/**
 * The **tight** axis-aligned bounding box for [data] in path-local space:
 * Bézier segments contribute their true axis extrema (derivative roots in
 * `(0, 1)` plus endpoints), and [PathCommand.ArcTo] contributes only the
 * swept portion of its ellipse. The result is the exact drawn box — no
 * larger than the visible geometry.
 *
 * Contrast with [pathBounds], which is a covering superset (control-point
 * hull for Béziers; full rotated-ellipse box for arcs) and is used where
 * a guaranteed enclosure is needed regardless of tightness.
 *
 * @param data The path to bound.
 * @return The tight bounding [Rect] in path-local coordinates, or `null`
 *   if [data] has no geometry (empty, or only [PathCommand.Close] commands).
 */
@InternalVektorApi
public fun pathTightBounds(data: PathData): Rect? {
    val box = BoundsAccumulator()

    var cx = 0f
    var cy = 0f
    var sx = 0f
    var sy = 0f
    for (cmd in data.commands) {
        when (cmd) {
            is PathCommand.MoveTo -> {
                box.add(x = cmd.x, y = cmd.y)
                cx = cmd.x
                cy = cmd.y
                sx = cmd.x
                sy = cmd.y
            }

            is PathCommand.LineTo -> {
                box.add(x = cmd.x, y = cmd.y)
                cx = cmd.x
                cy = cmd.y
            }

            is PathCommand.CubicTo -> {
                // Collect extrema on each axis via derivative roots in (0,1)
                for (tx in cubicAxisExtrema(p0 = cx, p1 = cmd.x1, p2 = cmd.x2, p3 = cmd.x)) {
                    box.add(
                        x = evalCubic(p0 = cx, p1 = cmd.x1, p2 = cmd.x2, p3 = cmd.x, t = tx),
                        y = evalCubic(p0 = cy, p1 = cmd.y1, p2 = cmd.y2, p3 = cmd.y, t = tx),
                    )
                }
                for (ty in cubicAxisExtrema(p0 = cy, p1 = cmd.y1, p2 = cmd.y2, p3 = cmd.y)) {
                    box.add(
                        x = evalCubic(p0 = cx, p1 = cmd.x1, p2 = cmd.x2, p3 = cmd.x, t = ty),
                        y = evalCubic(p0 = cy, p1 = cmd.y1, p2 = cmd.y2, p3 = cmd.y, t = ty),
                    )
                }
                // Endpoints
                box.add(x = cx, y = cy)
                box.add(x = cmd.x, y = cmd.y)
                cx = cmd.x
                cy = cmd.y
            }

            is PathCommand.QuadTo -> {
                for (tx in quadAxisExtrema(p0 = cx, p1 = cmd.x1, p2 = cmd.x)) {
                    box.add(
                        x = evalQuad(p0 = cx, p1 = cmd.x1, p2 = cmd.x, t = tx),
                        y = evalQuad(p0 = cy, p1 = cmd.y1, p2 = cmd.y, t = tx),
                    )
                }
                for (ty in quadAxisExtrema(p0 = cy, p1 = cmd.y1, p2 = cmd.y)) {
                    box.add(
                        x = evalQuad(p0 = cx, p1 = cmd.x1, p2 = cmd.x, t = ty),
                        y = evalQuad(p0 = cy, p1 = cmd.y1, p2 = cmd.y, t = ty),
                    )
                }
                box.add(x = cx, y = cy)
                box.add(x = cmd.x, y = cmd.y)
                cx = cmd.x
                cy = cmd.y
            }

            is PathCommand.ArcTo -> {
                box.add(x = cx, y = cy)
                box.add(x = cmd.x, y = cmd.y)
                val center = arcCenterParameterization(x0 = cx, y0 = cy, arc = cmd)
                if (center != null) {
                    for (entry in arcSweptExtrema(center = center)) {
                        val ex = entry.first
                        val ey = entry.second
                        box.add(x = ex, y = ey)
                    }
                }
                cx = cmd.x
                cy = cmd.y
            }

            PathCommand.Close -> {
                box.add(x = cx, y = cy)
                cx = sx
                cy = sy
            }
        }
    }
    return box.toRect()
}

/**
 * Returns the parameter values t ∈ (0,1) where the per-axis cubic component
 * P0→P1→P2→P3 has a derivative zero (extremum).
 *
 * The cubic Bézier derivative per axis is the quadratic 3*(a*t²+b*t+c) where
 * a = P3 − 3P2 + 3P1 − P0, b = 2*(P2 − 2P1 + P0), c = P1 − P0.
 */
private fun cubicAxisExtrema(
    p0: Float,
    p1: Float,
    p2: Float,
    p3: Float,
): FloatArray {
    val a = p3 - CUBIC_CONTROL_COEFFICIENT * p2 + CUBIC_CONTROL_COEFFICIENT * p1 - p0
    val b = 2f * (p2 - 2f * p1 + p0)
    val c = p1 - p0
    return solveQuadratic(a = a, b = b, c = c)
}

/**
 * Returns the parameter value t ∈ (0,1) where the per-axis quadratic component
 * P0→P1→P2 has a derivative zero (extremum), or an empty array if none.
 *
 * The quadratic Bézier derivative per axis is 2*((P1-P0) + (P2-2P1+P0)*t).
 * Single root t* = (P0-P1) / (P0 - 2P1 + P2).
 */
private fun quadAxisExtrema(
    p0: Float,
    p1: Float,
    p2: Float,
): FloatArray {
    val denom = p0 - 2f * p1 + p2
    if (abs(x = denom) < EPSILON_NEAR_ZERO) {
        return floatArrayOf()
    }
    val t = (p0 - p1) / denom
    if (t <= 0f || t >= 1f) {
        return floatArrayOf()
    }
    return floatArrayOf(t)
}

/**
 * Solves a*t² + b*t + c = 0, returning roots strictly in (0,1).
 * Handles the degenerate linear case (|a| ≈ 0) and negative discriminant.
 */
private fun solveQuadratic(
    a: Float,
    b: Float,
    c: Float,
): FloatArray {
    if (abs(x = a) < EPSILON_NEAR_ZERO) {
        // Linear: b*t + c = 0
        if (abs(x = b) < EPSILON_NEAR_ZERO) {
            return floatArrayOf()
        }
        val t = -c / b
        if (t <= 0f || t >= 1f) {
            return floatArrayOf()
        }
        return floatArrayOf(t)
    }
    val discriminant = b * b - DISCRIMINANT_COEFFICIENT * a * c
    if (discriminant < 0f) {
        return floatArrayOf()
    }
    val sqrtD = sqrt(x = discriminant)
    val t1 = (-b - sqrtD) / (2f * a)
    val t2 = (-b + sqrtD) / (2f * a)
    val results = mutableListOf<Float>()
    if (t1 > 0f && t1 < 1f) {
        results.add(element = t1)
    }
    if (t2 > 0f && t2 < 1f && abs(x = t2 - t1) > EPSILON_NEAR_ZERO) {
        results.add(element = t2)
    }
    return results.toFloatArray()
}

/** Evaluates the cubic Bézier component at parameter t. */
private fun evalCubic(
    p0: Float,
    p1: Float,
    p2: Float,
    p3: Float,
    t: Float,
): Float {
    val mt = 1f - t
    return mt * mt * mt * p0 + CUBIC_CONTROL_COEFFICIENT * mt * mt * t * p1 +
        CUBIC_CONTROL_COEFFICIENT * mt * t * t * p2 +
        t * t * t * p3
}

/** Evaluates the quadratic Bézier component at parameter t. */
private fun evalQuad(
    p0: Float,
    p1: Float,
    p2: Float,
    t: Float,
): Float {
    val mt = 1f - t
    return mt * mt * p0 + 2f * mt * t * p1 + t * t * p2
}

/**
 * Returns the (x, y) extreme points on a swept ellipse arc.
 *
 * The arc is parameterized as:
 *   x(θ) = cx + rx·cosθ·cosφ − ry·sinθ·sinφ
 *   y(θ) = cy + rx·cosθ·sinφ + ry·sinθ·cosφ
 *
 * x-axis extrema: x'(θ) = 0 ⟹ tan θ = −(ry·sinφ)/(rx·cosφ)
 * y-axis extrema: y'(θ) = 0 ⟹ tan θ = (ry·cosφ)/(rx·sinφ)
 *
 * Each gives two candidate angles (π apart). Only candidates that lie within
 * the swept interval [theta1, theta1+deltaTheta] are included; the two arc
 * endpoints are always included.
 */
private fun arcSweptExtrema(center: ArcCenter): List<Pair<Float, Float>> {
    val results = mutableListOf<Pair<Float, Float>>()

    // Always add the two arc endpoints (theta1 and theta1+deltaTheta)
    results.add(element = arcPoint(center = center, theta = center.theta1))
    results.add(element = arcPoint(center = center, theta = center.theta1 + center.deltaTheta))

    // x-axis extrema candidates: tan θ = −(ry·sinφ)/(rx·cosφ)
    val thetaXBase = atan2(y = -(center.ry * center.sinPhi), x = center.rx * center.cosPhi)
    addArcAxisCandidates(results = results, center = center, thetaBase = thetaXBase)

    // y-axis extrema candidates: tan θ = (ry·cosφ)/(rx·sinφ)
    val thetaYBase = atan2(y = center.ry * center.cosPhi, x = center.rx * center.sinPhi)
    addArcAxisCandidates(results = results, center = center, thetaBase = thetaYBase)

    return results
}

/**
 * Adds the two candidate extremum angles ([thetaBase] and [thetaBase] + π) to [results]
 * if each lies within the arc's swept interval.
 */
private fun addArcAxisCandidates(
    results: MutableList<Pair<Float, Float>>,
    center: ArcCenter,
    thetaBase: Float,
) {
    for (candidate in listOf(thetaBase, thetaBase + PI.toFloat())) {
        if (angleInSweep(angle = candidate, theta1 = center.theta1, deltaTheta = center.deltaTheta)) {
            results.add(element = arcPoint(center = center, theta = candidate))
        }
    }
}

/** Evaluates the point on the ellipse arc at angle [theta]. */
private fun arcPoint(
    center: ArcCenter,
    theta: Float,
): Pair<Float, Float> {
    val cosTheta = cos(x = theta)
    val sinTheta = sin(x = theta)
    val x = center.cx + center.rx * cosTheta * center.cosPhi - center.ry * sinTheta * center.sinPhi
    val y = center.cy + center.rx * cosTheta * center.sinPhi + center.ry * sinTheta * center.cosPhi
    return x to y
}

/**
 * Returns true if [angle] lies within the swept interval from [theta1]
 * by [deltaTheta] (which may be positive or negative for CW/CCW sweep).
 *
 * Normalizes [angle] into the interval by adding multiples of 2π until
 * it is within [theta1, theta1+deltaTheta] (for positive deltaTheta) or
 * [theta1+deltaTheta, theta1] (for negative deltaTheta).
 */
private fun angleInSweep(
    angle: Float,
    theta1: Float,
    deltaTheta: Float,
): Boolean {
    val twoPi = 2f * PI.toFloat()
    // Normalize candidate to be within one period of theta1
    var normalized = angle
    while (normalized < theta1 - EPSILON_ARC_ANGLE) {
        normalized += twoPi
    }
    while (normalized > theta1 + abs(x = deltaTheta) + twoPi) {
        normalized -= twoPi
    }
    // Also try the other direction
    var normalized2 = angle
    while (normalized2 > theta1 + EPSILON_ARC_ANGLE) {
        normalized2 -= twoPi
    }
    while (normalized2 < theta1 - abs(x = deltaTheta) - twoPi) {
        normalized2 += twoPi
    }

    return if (deltaTheta >= 0f) {
        (normalized >= theta1 - EPSILON_ARC_ANGLE && normalized <= theta1 + deltaTheta + EPSILON_ARC_ANGLE) ||
            (normalized2 >= theta1 - EPSILON_ARC_ANGLE && normalized2 <= theta1 + deltaTheta + EPSILON_ARC_ANGLE)
    } else {
        (normalized <= theta1 + EPSILON_ARC_ANGLE && normalized >= theta1 + deltaTheta - EPSILON_ARC_ANGLE) ||
            (normalized2 <= theta1 + EPSILON_ARC_ANGLE && normalized2 >= theta1 + deltaTheta - EPSILON_ARC_ANGLE)
    }
}

/**
 * A growable axis-aligned bounding box: [add] each contributing point,
 * then [toRect] for the covering [Rect] (or `null` when no point was
 * ever added). Replaces the closure-over-locals the bounds walk used.
 */
private class BoundsAccumulator {
    private var minX = Float.POSITIVE_INFINITY
    private var minY = Float.POSITIVE_INFINITY
    private var maxX = Float.NEGATIVE_INFINITY
    private var maxY = Float.NEGATIVE_INFINITY
    private var any = false

    fun add(
        x: Float,
        y: Float,
    ) {
        any = true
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

    fun toRect(): Rect? =
        if (any) {
            Rect(x = minX, y = minY, width = maxX - minX, height = maxY - minY)
        } else {
            null
        }
}
