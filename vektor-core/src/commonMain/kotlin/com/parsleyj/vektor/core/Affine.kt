package com.parsleyj.vektor.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class Affine(
    val a: Float,
    val b: Float,
    val c: Float,
    val d: Float,
    val e: Float,
    val f: Float,
) {
    operator fun times(other: Affine): Affine = Affine(
        a = a * other.a + c * other.b,
        b = b * other.a + d * other.b,
        c = a * other.c + c * other.d,
        d = b * other.c + d * other.d,
        e = a * other.e + c * other.f + e,
        f = b * other.e + d * other.f + f,
    )

    fun inverse(): Affine {
        val det = a * d - b * c
        if (kotlin.math.abs(det) < 1e-7f) {
            throw ArithmeticException("Singular affine (det=$det)")
        }
        val invDet = 1f / det
        return Affine(
            a = d * invDet,
            b = -b * invDet,
            c = -c * invDet,
            d = a * invDet,
            e = (c * f - d * e) * invDet,
            f = (b * e - a * f) * invDet,
        )
    }

    fun decompose(): Decomposition {
        val tx = e
        val ty = f
        val sx = sqrt(a * a + b * b)
        val rotation = atan2(b, a)
        val cosR = cos(rotation)
        val sinR = sin(rotation)
        // Rotate (c, d) back by -rotation to expose sy and skewX in the y axis.
        val rotC = c * cosR + d * sinR
        val rotD = -c * sinR + d * cosR
        val sy = rotD
        val skewX = if (sy != 0f) rotC / sy else 0f
        return Decomposition(Point(tx, ty), rotation, sx, sy, skewX)
    }

    fun apply(p: Point): Point {
        val nx = a * p.x + c * p.y + e
        val ny = b * p.x + d * p.y + f
        return Point(nx, ny)
    }

    fun apply(r: Rect): Rect {
        val p0 = apply(Point(r.x, r.y))
        val p1 = apply(Point(r.right, r.y))
        val p2 = apply(Point(r.right, r.bottom))
        val p3 = apply(Point(r.x, r.bottom))
        val minX = minOf(p0.x, p1.x, p2.x, p3.x)
        val maxX = maxOf(p0.x, p1.x, p2.x, p3.x)
        val minY = minOf(p0.y, p1.y, p2.y, p3.y)
        val maxY = maxOf(p0.y, p1.y, p2.y, p3.y)
        return Rect(minX, minY, maxX - minX, maxY - minY)
    }

    companion object {
        fun identity(): Affine = Affine(1f, 0f, 0f, 1f, 0f, 0f)

        fun translate(tx: Float, ty: Float): Affine = Affine(1f, 0f, 0f, 1f, tx, ty)

        fun scale(sx: Float, sy: Float): Affine = Affine(sx, 0f, 0f, sy, 0f, 0f)

        fun rotate(radians: Float, cx: Float = 0f, cy: Float = 0f): Affine {
            val co = cos(radians)
            val si = sin(radians)
            val rotateOrigin = Affine(co, si, -si, co, 0f, 0f)
            if (cx == 0f && cy == 0f) return rotateOrigin
            return translate(cx, cy) * rotateOrigin * translate(-cx, -cy)
        }

        fun skewX(radians: Float): Affine = Affine(1f, 0f, tan(radians), 1f, 0f, 0f)

        fun skewY(radians: Float): Affine = Affine(1f, tan(radians), 0f, 1f, 0f, 0f)

        fun matrix(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float): Affine =
            Affine(a, b, c, d, e, f)
    }
}

data class Decomposition(
    val translate: Point,
    val rotation: Float,
    val scaleX: Float,
    val scaleY: Float,
    val skewX: Float,
)
