package com.parsleyj.vektor.testsupport

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.abs
import kotlin.test.fail

/**
 * Default absolute tolerance for the float comparisons below.
 *
 * `1e-4f` is the value the geometry, path and projection test sets settled
 * on independently: tight enough to catch a wrong formula, loose enough to
 * absorb `Float` rounding across an affine composition. Sampled quantities
 * (curve/arc arc-length, glyph-less text estimates) need a looser epsilon and
 * must pass one explicitly.
 */
public const val DEFAULT_EPSILON: Float = 1e-4f

/**
 * Assert that [actual] is within [epsilon] of [expected].
 *
 * `assertEquals(expected, actual, epsilon)` from `kotlin.test` reports only
 * the two values; this reports the difference too, which is what tells you
 * whether a failure is a real regression or a tolerance that needs widening.
 *
 * @param expected the value the code under test should produce.
 * @param actual the value it did produce.
 * @param epsilon absolute tolerance; defaults to [DEFAULT_EPSILON].
 * @param message optional prefix identifying the quantity being compared.
 */
public fun assertCloseTo(
    expected: Float,
    actual: Float,
    epsilon: Float = DEFAULT_EPSILON,
    message: String? = null,
) {
    if (abs(x = expected - actual) > epsilon) {
        fail(
            message =
                (message?.let { "$it: " } ?: "") +
                    "expected <$expected> close to <$actual> within <$epsilon> (diff=${abs(x = expected - actual)})",
        )
    }
}

/**
 * Assert all six components of [actual] against the [a]..[f] matrix, each
 * within [DEFAULT_EPSILON].
 *
 * Componentwise rather than `assertEquals(expectedAffine, actual)` because a
 * composed affine almost never compares exactly equal, and because naming the
 * failing component ("c") localises the bug far faster than dumping two
 * six-tuples.
 *
 * @param a the `a` (x-scale) component.
 * @param b the `b` (y-skew) component.
 * @param c the `c` (x-skew) component.
 * @param d the `d` (y-scale) component.
 * @param e the `e` (x-translation) component.
 * @param f the `f` (y-translation) component.
 * @param actual the matrix under test.
 * @param label optional tag prefixed to every component's failure message.
 */
@Suppress("LongParameterList")
public fun assertAffine(
    a: Float,
    b: Float,
    c: Float,
    d: Float,
    e: Float,
    f: Float,
    actual: Affine,
    label: String = "",
) {
    val pfx =
        if (label.isEmpty()) {
            ""
        } else {
            "[$label] "
        }
    assertCloseTo(expected = a, actual = actual.a, message = "${pfx}a")
    assertCloseTo(expected = b, actual = actual.b, message = "${pfx}b")
    assertCloseTo(expected = c, actual = actual.c, message = "${pfx}c")
    assertCloseTo(expected = d, actual = actual.d, message = "${pfx}d")
    assertCloseTo(expected = e, actual = actual.e, message = "${pfx}e")
    assertCloseTo(expected = f, actual = actual.f, message = "${pfx}f")
}

/**
 * Componentwise [assertAffine] against a whole [expected] matrix — for when
 * the expectation is itself a built [Affine] rather than six literals.
 *
 * @param expected the matrix the code under test should produce.
 * @param actual the matrix it did produce.
 * @param label optional tag prefixed to every component's failure message.
 */
public fun assertAffineCloseTo(
    expected: Affine,
    actual: Affine,
    label: String = "",
): Unit =
    assertAffine(
        a = expected.a,
        b = expected.b,
        c = expected.c,
        d = expected.d,
        e = expected.e,
        f = expected.f,
        actual = actual,
        label = label,
    )

/**
 * Assert both coordinates of [actual] against [expected] within [epsilon].
 *
 * @param expected the point the code under test should produce.
 * @param actual the point it did produce.
 * @param epsilon absolute per-coordinate tolerance; defaults to [DEFAULT_EPSILON].
 * @param label optional tag prefixed to each coordinate's failure message.
 */
public fun assertPointCloseTo(
    expected: Point,
    actual: Point,
    epsilon: Float = DEFAULT_EPSILON,
    label: String = "",
) {
    val pfx =
        if (label.isEmpty()) {
            ""
        } else {
            "[$label] "
        }
    assertCloseTo(expected = expected.x, actual = actual.x, epsilon = epsilon, message = "${pfx}x")
    assertCloseTo(expected = expected.y, actual = actual.y, epsilon = epsilon, message = "${pfx}y")
}

/**
 * Assert all four edges of [actual] against [expected] within [epsilon].
 *
 * @param expected the rect the code under test should produce.
 * @param actual the rect it did produce.
 * @param epsilon absolute per-component tolerance; defaults to [DEFAULT_EPSILON].
 * @param label optional tag prefixed to each component's failure message.
 */
public fun assertRectCloseTo(
    expected: Rect,
    actual: Rect,
    epsilon: Float = DEFAULT_EPSILON,
    label: String = "",
) {
    val pfx =
        if (label.isEmpty()) {
            ""
        } else {
            "[$label] "
        }
    assertCloseTo(expected = expected.x, actual = actual.x, epsilon = epsilon, message = "${pfx}x")
    assertCloseTo(expected = expected.y, actual = actual.y, epsilon = epsilon, message = "${pfx}y")
    assertCloseTo(expected = expected.width, actual = actual.width, epsilon = epsilon, message = "${pfx}width")
    assertCloseTo(expected = expected.height, actual = actual.height, epsilon = epsilon, message = "${pfx}height")
}
