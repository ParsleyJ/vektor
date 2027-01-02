package com.parsleyj.vektor.build

import com.parsleyj.vektor.document.geometry.Affine

/**
 * Receiver scope of the `transform { ... }` builder block: accumulates a
 * single [Affine] as the context setters ([translate], [scale], [rotate],
 * ...) post-multiply their factory into [current] in declaration order.
 */
@VektorDsl
public class TransformScope internal constructor() {
    internal var current: Affine = Affine.identity()
}

/**
 * Build an [Affine] declaratively: `transform { translate(10f, 5f); rotate(deg(30f)) }`.
 *
 * Instantiates a [TransformScope], runs [block] against it, and returns
 * `scope.current`. Each setter post-multiplies its mirror-of-[Affine] factory —
 * `scope.current = scope.current * Affine.<factory>(...)` — so declaration
 * order equals SVG's left-to-right transform-list order (first setter is the
 * leftmost / outermost transform). An empty block yields `Affine.identity()`.
 *
 * Note: `deg` and `rad` helpers convert to radians before being passed to the
 * radian-taking `rotate`, `skewX`, and `skewY` setters.
 */
public fun transform(block: context(TransformScope) () -> Unit): Affine {
    val scope = TransformScope()
    with(receiver = scope) { block() }
    return scope.current
}

/**
 * Shift later geometry by ([tx], [ty]) within the running transform.
 *
 * Intent: express a translation in declaration order inside `transform { ... }`.
 * Behaviour: post-multiplies `Affine.translate(tx, ty)` onto the running
 * transform; [tx] and [ty] are in SVG user units. Returns nothing — the
 * running transform held by the enclosing scope is updated.
 */
context(scope: TransformScope)
public fun translate(
    tx: Float,
    ty: Float,
) {
    scope.current = scope.current * Affine.translate(tx = tx, ty = ty)
}

/**
 * Scale later geometry uniformly by the dimensionless factor [s].
 *
 * Intent: express a uniform scale in declaration order inside `transform { ... }`.
 * Behaviour: post-multiplies `Affine.scale(s, s)` onto the running transform,
 * scaling both axes about the origin by [s]. Returns nothing.
 */
context(scope: TransformScope)
public fun scale(s: Float) {
    scope.current = scope.current * Affine.scale(sx = s, sy = s)
}

/**
 * Scale later geometry by the dimensionless factors ([sx], [sy]) per axis.
 *
 * Intent: express a non-uniform, axis-aligned scale inside `transform { ... }`.
 * Behaviour: post-multiplies `Affine.scale(sx, sy)` onto the running
 * transform, scaling about the origin. Returns nothing.
 */
context(scope: TransformScope)
public fun scale(
    sx: Float,
    sy: Float,
) {
    scope.current = scope.current * Affine.scale(sx = sx, sy = sy)
}

/**
 * Rotate later geometry by [radians] about the origin.
 *
 * Intent: express a rotation in declaration order inside `transform { ... }`.
 * Behaviour: post-multiplies `Affine.rotate(radians)` onto the running
 * transform. The angle is in radians — pass `deg(degrees)` to convert from
 * degrees, or `rad(radians)` to assert radians. Returns nothing.
 */
context(scope: TransformScope)
public fun rotate(radians: Float) {
    scope.current = scope.current * Affine.rotate(radians = radians)
}

/**
 * Rotate later geometry by [radians] about the pivot ([cx], [cy]).
 *
 * Intent: express a rotation about a fixed point inside `transform { ... }`.
 * Behaviour: post-multiplies `Affine.rotate(radians, cx, cy)` onto the
 * running transform; the pivot itself is unchanged by this rotation. The
 * angle is in radians and [cx]/[cy] are in SVG user units — pass
 * `deg(degrees)` to convert the angle from degrees. Returns nothing.
 */
context(scope: TransformScope)
public fun rotate(
    radians: Float,
    cx: Float,
    cy: Float,
) {
    scope.current = scope.current * Affine.rotate(radians = radians, cx = cx, cy = cy)
}

/**
 * Shear later geometry horizontally (along X) by the angle [radians].
 *
 * Intent: express a horizontal skew inside `transform { ... }`.
 * Behaviour: post-multiplies `Affine.skewX(radians)` onto the running
 * transform. The angle is in radians — pass `deg(degrees)` to convert from
 * degrees, or `rad(radians)` to assert radians. Returns nothing.
 */
context(scope: TransformScope)
public fun skewX(radians: Float) {
    scope.current = scope.current * Affine.skewX(radians = radians)
}

/**
 * Shear later geometry vertically (along Y) by the angle [radians].
 *
 * Intent: express a vertical skew inside `transform { ... }`.
 * Behaviour: post-multiplies `Affine.skewY(radians)` onto the running
 * transform. The angle is in radians — pass `deg(degrees)` to convert from
 * degrees, or `rad(radians)` to assert radians. Returns nothing.
 */
context(scope: TransformScope)
public fun skewY(radians: Float) {
    scope.current = scope.current * Affine.skewY(radians = radians)
}

/**
 * Apply a raw affine matrix given in SVG `matrix(a, b, c, d, e, f)` order.
 *
 * Intent: cover transforms the named setters cannot express.
 * Behaviour: post-multiplies `Affine.matrix(a, b, c, d, e, f)` onto the
 * running transform, taking the six components as-is in SVG order. No
 * validation or decomposition is performed — a singular matrix makes
 * inversion throw `ArithmeticException` in `Affine.inverse()`, and later
 * stages may also drop or ignore the node. Returns nothing.
 */
context(scope: TransformScope)
public fun matrix(
    a: Float,
    b: Float,
    c: Float,
    d: Float,
    e: Float,
    f: Float,
) {
    scope.current = scope.current * Affine.matrix(a = a, b = b, c = c, d = d, e = e, f = f)
}
