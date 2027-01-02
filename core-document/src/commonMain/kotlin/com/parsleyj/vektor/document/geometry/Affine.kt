package com.parsleyj.vektor.document.geometry

import com.parsleyj.vektor.document.geometry.internal.domain.inverseOrNull
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A 2D affine transform, stored as the six free components of the
 * SVG `matrix(a, b, c, d, e, f)` form:
 *
 * ```
 * | a c e |
 * | b d f |
 * | 0 0 1 |
 * ```
 *
 * Field ordering matches SVG 1:1 so the parser can construct an
 * `Affine` directly from positional arguments. All operations are
 * pure — instances are immutable; composition returns a new value.
 *
 * @property a x-scale / row-0 col-0.
 * @property b y-shear / row-1 col-0.
 * @property c x-shear / row-0 col-1.
 * @property d y-scale / row-1 col-1.
 * @property e x-translation / row-0 col-2.
 * @property f y-translation / row-1 col-2.
 */
public data class Affine(
    val a: Float,
    val b: Float,
    val c: Float,
    val d: Float,
    val e: Float,
    val f: Float,
) {
    /**
     * Compose two affine transforms: applying `(this * other)` to a
     * point is equivalent to first applying [other], then `this`.
     */
    public operator fun times(other: Affine): Affine =
        Affine(
            a = a * other.a + c * other.b,
            b = b * other.a + d * other.b,
            c = a * other.c + c * other.d,
            d = b * other.c + d * other.d,
            e = a * other.e + c * other.f + e,
            f = b * other.e + d * other.f + f,
        )

    /**
     * The inverse transform — `m * m.inverse() == identity`
     * (within floating-point tolerance).
     *
     * @throws ArithmeticException when the transform flattens the plane to a
     *   line or a point, or when its inverse has a coefficient a Float cannot
     *   hold. A very small scale has an inverse.
     */
    public fun inverse(): Affine {
        val det = a * d - b * c
        return inverseOrNull() ?: throw ArithmeticException("Singular affine (det=$det)")
    }

    /**
     * Extract translation, rotation, scale and X-skew under the
     * `T × R × S × SkewX` ordering — the canonical SVG decomposition.
     *
     * Round-trips cleanly for well-conditioned matrices. Pathological
     * inputs (zero-scale on the Y axis, near-singular matrices) produce
     * a [Decomposition] whose `skewX` falls back to 0 rather than `NaN`.
     */
    public fun decompose(): Decomposition {
        val tx = e
        val ty = f
        val sx = sqrt(x = a * a + b * b)
        val rotation = atan2(y = b, x = a)
        val cosR = cos(x = rotation)
        val sinR = sin(x = rotation)
        val rotC = c * cosR + d * sinR
        val rotD = -c * sinR + d * cosR
        val sy = rotD
        val skewX =
            if (sy != 0f) {
                rotC / sy
            } else {
                0f
            }
        return Decomposition(
            translate = Point(x = tx, y = ty),
            rotation = rotation,
            scaleX = sx,
            scaleY = sy,
            skewX = skewX,
        )
    }

    /** Apply this transform to a [Point], returning the transformed point. */
    public fun apply(p: Point): Point {
        val nx = a * p.x + c * p.y + e
        val ny = b * p.x + d * p.y + f
        return Point(x = nx, y = ny)
    }

    /**
     * Apply this transform to a [Rect], returning the axis-aligned
     * bounding box of the four transformed corners.
     *
     * The returned rectangle is generally *larger* than the geometric
     * image of `r` when the transform includes rotation or skew — a
     * rotated square's AABB is a larger square, not the original tilted
     * one.
     */
    public fun apply(r: Rect): Rect {
        val p0 = apply(p = Point(x = r.x, y = r.y))
        val p1 = apply(p = Point(x = r.right, y = r.y))
        val p2 = apply(p = Point(x = r.right, y = r.bottom))
        val p3 = apply(p = Point(x = r.x, y = r.bottom))
        val minX = minOf(a = p0.x, p1.x, p2.x, p3.x)
        val maxX = maxOf(a = p0.x, p1.x, p2.x, p3.x)
        val minY = minOf(a = p0.y, p1.y, p2.y, p3.y)
        val maxY = maxOf(a = p0.y, p1.y, p2.y, p3.y)
        return Rect(x = minX, y = minY, width = maxX - minX, height = maxY - minY)
    }

    /** Factory helpers for the common SVG transform primitives. */
    public companion object {
        /** The identity transform: leaves every point unchanged. */
        public fun identity(): Affine = Affine(a = 1f, b = 0f, c = 0f, d = 1f, e = 0f, f = 0f)

        /** A pure translation by ([tx], [ty]). */
        public fun translate(
            tx: Float,
            ty: Float,
        ): Affine = Affine(a = 1f, b = 0f, c = 0f, d = 1f, e = tx, f = ty)

        /** A pure axis-aligned scale by ([sx], [sy]) about the origin. */
        public fun scale(
            sx: Float,
            sy: Float,
        ): Affine = Affine(a = sx, b = 0f, c = 0f, d = sy, e = 0f, f = 0f)

        /**
         * A rotation by [radians] about the pivot ([cx], [cy]).
         *
         * Defaults to rotation about the origin. Otherwise expands to
         * `translate(cx, cy) * rotate(θ) * translate(-cx, -cy)` so the
         * pivot point itself maps to itself.
         */
        public fun rotate(
            radians: Float,
            cx: Float = 0f,
            cy: Float = 0f,
        ): Affine {
            val co = cos(x = radians)
            val si = sin(x = radians)
            val rotateOrigin = Affine(a = co, b = si, c = -si, d = co, e = 0f, f = 0f)
            if (cx == 0f && cy == 0f) {
                return rotateOrigin
            }
            return translate(tx = cx, ty = cy) * rotateOrigin * translate(tx = -cx, ty = -cy)
        }

        /** A horizontal skew (shear along the X axis) by [radians]. */
        public fun skewX(radians: Float): Affine = Affine(a = 1f, b = 0f, c = tan(x = radians), d = 1f, e = 0f, f = 0f)

        /** A vertical skew (shear along the Y axis) by [radians]. */
        public fun skewY(radians: Float): Affine = Affine(a = 1f, b = tan(x = radians), c = 0f, d = 1f, e = 0f, f = 0f)

        /**
         * Construct directly from the six SVG `matrix(...)` components.
         * Equivalent to invoking the primary constructor — kept for
         * symmetry with the other factories so call-sites are uniform.
         */
        public fun matrix(
            a: Float,
            b: Float,
            c: Float,
            d: Float,
            e: Float,
            f: Float,
        ): Affine = Affine(a = a, b = b, c = c, d = d, e = e, f = f)
    }
}

/**
 * The output of [Affine.decompose], expressing a transform as
 * translate × rotate × scale × X-skew.
 *
 * `skewY` is not represented — in 2D it is redundant with rotation
 * and `skewX`. Re-composing
 * `translate(translate) * rotate(rotation) * scale(scaleX, scaleY) * skewX(skewX)`
 * reconstructs the original [Affine] within floating-point tolerance
 * for well-conditioned inputs.
 *
 * @property translate the translation component.
 * @property rotation rotation angle in radians.
 * @property scaleX scale factor along x.
 * @property scaleY scale factor along y.
 * @property skewX x-axis skew angle in radians.
 */
public data class Decomposition(
    val translate: Point,
    val rotation: Float,
    val scaleX: Float,
    val scaleY: Float,
    val skewX: Float,
)
