package com.parsleyj.vektor.core.testutil

import com.parsleyj.vektor.core.geometry.Affine
import kotlin.math.abs
import kotlin.test.fail

internal const val DEFAULT_EPSILON = 1e-4f

/** Assert all six [Affine] components with float tolerance. */
internal fun assertAffine(
    a: Float,
    b: Float,
    c: Float,
    d: Float,
    e: Float,
    f: Float,
    actual: Affine,
    label: String = "",
) {
    val pfx = if (label.isEmpty()) "" else "[$label] "
    assertCloseTo(a, actual.a, message = "${pfx}a")
    assertCloseTo(b, actual.b, message = "${pfx}b")
    assertCloseTo(c, actual.c, message = "${pfx}c")
    assertCloseTo(d, actual.d, message = "${pfx}d")
    assertCloseTo(e, actual.e, message = "${pfx}e")
    assertCloseTo(f, actual.f, message = "${pfx}f")
}

internal fun assertCloseTo(
    expected: Float,
    actual: Float,
    epsilon: Float = DEFAULT_EPSILON,
    message: String? = null,
) {
    if (abs(expected - actual) > epsilon) {
        fail(
            (message?.let { "$it: " } ?: "") +
                "expected <$expected> close to <$actual> within <$epsilon> (diff=${abs(expected - actual)})",
        )
    }
}
