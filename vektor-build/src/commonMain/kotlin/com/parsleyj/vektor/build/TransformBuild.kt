// detekt 1.23.8's bundled Kotlin compiler predates context parameters and cannot
// associate a preceding KDoc with a `context(...)` declaration — false-positives
// on UndocumentedPublicFunction for every setter below (same limitation handled in
// BuildDsl.kt). Re-verified against the live gate in #307: with the suppression
// lifted detekt flags all eight context setters, every one of which is documented.
//
// CAVEAT: the suppression is file-wide, so the KDoc gate cannot see this file at
// all — KDoc here is enforced by review, not by the build. Drop the suppression
// once detekt ships a Kotlin 2.2+ parser and let the gate take over.
@file:Suppress("UndocumentedPublicFunction")

package com.parsleyj.vektor.build

import com.parsleyj.vektor.core.geometry.Affine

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
    with(scope) { block() }
    return scope.current
}

/**
 * Post-multiply a translation by ([tx], [ty]) onto the running transform.
 *
 * `scope.current = scope.current * Affine.translate(tx, ty)`.
 */
context(scope: TransformScope)
public fun translate(
    tx: Float,
    ty: Float,
) {
    scope.current = scope.current * Affine.translate(tx, ty)
}

/**
 * Post-multiply a uniform scale by [s] onto the running transform.
 *
 * `scope.current = scope.current * Affine.scale(s, s)`.
 */
context(scope: TransformScope)
public fun scale(s: Float) {
    scope.current = scope.current * Affine.scale(s, s)
}

/**
 * Post-multiply an axis-aligned scale by ([sx], [sy]) onto the running transform.
 *
 * `scope.current = scope.current * Affine.scale(sx, sy)`.
 */
context(scope: TransformScope)
public fun scale(
    sx: Float,
    sy: Float,
) {
    scope.current = scope.current * Affine.scale(sx, sy)
}

/**
 * Post-multiply a rotation by [radians] about the origin onto the running transform.
 *
 * `scope.current = scope.current * Affine.rotate(radians)`. Pass [deg] or [rad]
 * to convert from degrees or to assert radians before calling.
 */
context(scope: TransformScope)
public fun rotate(radians: Float) {
    scope.current = scope.current * Affine.rotate(radians)
}

/**
 * Post-multiply a rotation by [radians] about pivot ([cx], [cy]) onto the
 * running transform.
 *
 * `scope.current = scope.current * Affine.rotate(radians, cx, cy)`. Pass [deg]
 * or [rad] to convert from degrees or to assert radians before calling.
 */
context(scope: TransformScope)
public fun rotate(
    radians: Float,
    cx: Float,
    cy: Float,
) {
    scope.current = scope.current * Affine.rotate(radians, cx, cy)
}

/**
 * Post-multiply a horizontal skew by [radians] onto the running transform.
 *
 * `scope.current = scope.current * Affine.skewX(radians)`. Pass [deg] or [rad]
 * to convert from degrees or to assert radians before calling.
 */
context(scope: TransformScope)
public fun skewX(radians: Float) {
    scope.current = scope.current * Affine.skewX(radians)
}

/**
 * Post-multiply a vertical skew by [radians] onto the running transform.
 *
 * `scope.current = scope.current * Affine.skewY(radians)`. Pass [deg] or [rad]
 * to convert from degrees or to assert radians before calling.
 */
context(scope: TransformScope)
public fun skewY(radians: Float) {
    scope.current = scope.current * Affine.skewY(radians)
}

/**
 * Post-multiply the raw SVG `matrix(a, b, c, d, e, f)` form onto the
 * running transform.
 *
 * `scope.current = scope.current * Affine.matrix(a, b, c, d, e, f)`.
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
    scope.current = scope.current * Affine.matrix(a, b, c, d, e, f)
}
