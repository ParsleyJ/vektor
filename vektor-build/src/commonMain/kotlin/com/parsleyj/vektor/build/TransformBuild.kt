// detekt 1.23.8's bundled Kotlin compiler predates context parameters and cannot
// associate a preceding KDoc with a `context(...)` declaration — false-positives
// on UndocumentedPublicFunction for every setter below (same limitation handled in
// BuildDsl.kt).
@file:Suppress("UndocumentedPublicFunction")

package com.parsleyj.vektor.build

import com.parsleyj.vektor.core.geometry.Affine

/**
 * Receiver scope of the `transform { ... }` builder block: accumulates a
 * single [Affine] as the context setters ([translate], [scale], [rotate],
 * ...) post-multiply their factory into [current] in declaration order.
 */
@VektorDsl
class TransformScope internal constructor() {
    internal var current: Affine = Affine.identity()
}

/**
 * Build an [Affine] declaratively: `transform { translate(10f, 5f); rotate(deg(30f)) }`.
 *
 * GREEN semantics (C10, not implemented here): instantiate a [TransformScope],
 * run [block] against it, and return `scope.current`. Each setter
 * post-multiplies its mirror-of-[Affine] factory —
 * `scope.current = scope.current * Affine.<factory>(...)` — so declaration
 * order equals SVG's left-to-right transform-list order. An empty block
 * yields `Affine.identity()`.
 */
fun transform(block: context(TransformScope) () -> Unit): Affine = TODO("C10: TransformScope")

/**
 * Post-multiply a translation by ([tx], [ty]) onto the running transform.
 *
 * GREEN (C10): `scope.current = scope.current * Affine.translate(tx, ty)`.
 */
context(scope: TransformScope)
fun translate(
    tx: Float,
    ty: Float,
): Unit = TODO("C10: TransformScope")

/**
 * Post-multiply a uniform scale by [s] onto the running transform.
 *
 * GREEN (C10): `scope.current = scope.current * Affine.scale(s, s)`.
 */
context(scope: TransformScope)
fun scale(s: Float): Unit = TODO("C10: TransformScope")

/**
 * Post-multiply an axis-aligned scale by ([sx], [sy]) onto the running transform.
 *
 * GREEN (C10): `scope.current = scope.current * Affine.scale(sx, sy)`.
 */
context(scope: TransformScope)
fun scale(
    sx: Float,
    sy: Float,
): Unit = TODO("C10: TransformScope")

/**
 * Post-multiply a rotation by [radians] about the origin onto the running transform.
 *
 * GREEN (C10): `scope.current = scope.current * Affine.rotate(radians)`.
 */
context(scope: TransformScope)
fun rotate(radians: Float): Unit = TODO("C10: TransformScope")

/**
 * Post-multiply a rotation by [radians] about pivot ([cx], [cy]) onto the
 * running transform.
 *
 * GREEN (C10): `scope.current = scope.current * Affine.rotate(radians, cx, cy)`.
 */
context(scope: TransformScope)
fun rotate(
    radians: Float,
    cx: Float,
    cy: Float,
): Unit = TODO("C10: TransformScope")

/**
 * Post-multiply a horizontal skew by [radians] onto the running transform.
 *
 * GREEN (C10): `scope.current = scope.current * Affine.skewX(radians)`.
 */
context(scope: TransformScope)
fun skewX(radians: Float): Unit = TODO("C10: TransformScope")

/**
 * Post-multiply a vertical skew by [radians] onto the running transform.
 *
 * GREEN (C10): `scope.current = scope.current * Affine.skewY(radians)`.
 */
context(scope: TransformScope)
fun skewY(radians: Float): Unit = TODO("C10: TransformScope")

/**
 * Post-multiply the raw SVG `matrix(a, b, c, d, e, f)` form onto the
 * running transform.
 *
 * GREEN (C10): `scope.current = scope.current * Affine.matrix(a, b, c, d, e, f)`.
 */
context(scope: TransformScope)
fun matrix(
    a: Float,
    b: Float,
    c: Float,
    d: Float,
    e: Float,
    f: Float,
): Unit = TODO("C10: TransformScope")
