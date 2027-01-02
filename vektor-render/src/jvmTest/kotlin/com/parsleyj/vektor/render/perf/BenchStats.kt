package com.parsleyj.vektor.render.perf

import kotlin.math.ceil
import kotlin.math.floor

/**
 * The median of [samples] (the 50th percentile, with even-length averaging).
 *
 * @throws IllegalArgumentException when [samples] is empty.
 */
fun median(samples: List<Double>): Double {
    require(value = samples.isNotEmpty()) { "median requires a non-empty sample" }
    val sorted = samples.sorted()
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 1) {
        sorted[mid]
    } else {
        (sorted[mid - 1] + sorted[mid]) / 2.0
    }
}

/**
 * The [p]th percentile of [samples] (`0..100`) by linear interpolation between
 * closest ranks — `percentile(xs, 0.0)` is the min, `100.0` the max, and `50.0`
 * the [median].
 *
 * @throws IllegalArgumentException when [samples] is empty or [p] is outside `0..100`.
 */
fun percentile(
    samples: List<Double>,
    p: Double,
): Double {
    require(value = samples.isNotEmpty()) { "percentile requires a non-empty sample" }
    require(value = p in 0.0..100.0) { "percentile p must be in 0..100; got $p" }
    val sorted = samples.sorted()
    if (sorted.size == 1) {
        return sorted[0]
    }
    val rank = (p / 100.0) * (sorted.size - 1)
    val lo = floor(x = rank).toInt()
    val hi = ceil(x = rank).toInt()
    if (lo == hi) {
        return sorted[lo]
    }
    return sorted[lo] + (sorted[hi] - sorted[lo]) * (rank - lo)
}
