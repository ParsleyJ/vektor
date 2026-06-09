package com.parsleyj.vektor.core.testutil

import kotlin.math.abs
import kotlin.test.fail

internal const val DEFAULT_EPSILON = 1e-4f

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
