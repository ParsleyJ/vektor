package com.parsleyj.vektor.perf

import kotlin.math.floor

private const val QUARTILE_LOW: Double = 0.25
private const val QUARTILE_HIGH: Double = 0.75

/**
 * Exact one-sided Mann-Whitney U (Wilcoxon rank-sum) test: the probability, under
 * the null hypothesis that both samples come from one distribution, of a candidate
 * rank sum at least as large as the observed one. Ties get mid-ranks and the null
 * distribution is enumerated over every split of the pooled ranks, so ties are exact.
 */
internal fun rankSumPGreater(
    baseline: List<Double>,
    candidate: List<Double>,
): Double {
    require(baseline.isNotEmpty() && candidate.isNotEmpty()) { "rank-sum test needs two non-empty samples" }
    val pooled = baseline + candidate
    val doubledRanks = doubledMidRanks(pooled)
    val observed = (baseline.size until pooled.size).sumOf { index -> doubledRanks[index] }
    val maxSum = doubledRanks.sum()
    val pick = candidate.size
    // ways[k][s]: number of k-element subsets of the pooled ranks whose doubled sum is s.
    val ways = Array(pick + 1) { DoubleArray(maxSum + 1) }
    ways[0][0] = 1.0
    for (rank in doubledRanks) {
        for (k in pick downTo 1) {
            for (sum in maxSum downTo rank) {
                ways[k][sum] += ways[k - 1][sum - rank]
            }
        }
    }
    val all = ways[pick].sum()
    val atLeast = (observed..maxSum).sumOf { sum -> ways[pick][sum] }
    return atLeast / all
}

/** Interquartile range over the median, the spread measure the UNSTABLE verdict uses. */
internal fun relativeIqr(values: List<Double>): Double {
    val sorted = values.sorted()
    val centre = median(sorted)
    if (centre == 0.0) {
        return 0.0
    }
    return (quantile(sorted, QUARTILE_HIGH) - quantile(sorted, QUARTILE_LOW)) / centre
}

/** Linear-interpolation quantile (Hyndman-Fan type 7) of an ascending list. */
internal fun quantile(
    sorted: List<Double>,
    q: Double,
): Double {
    val position = q * (sorted.size - 1)
    val low = floor(position).toInt()
    val high = minOf(low + 1, sorted.size - 1)
    return sorted[low] + (sorted[high] - sorted[low]) * (position - low)
}

/** Mid-ranks (1-based) times two, so tied ranks stay integers. */
private fun doubledMidRanks(values: List<Double>): IntArray {
    val order = values.indices.sortedBy { index -> values[index] }
    val ranks = IntArray(values.size)
    var start = 0
    while (start < order.size) {
        var end = start
        while (end + 1 < order.size && values[order[end + 1]] == values[order[start]]) {
            end += 1
        }
        // Positions start..end (0-based) share the mid-rank ((start+1)+(end+1))/2.
        for (position in start..end) {
            ranks[order[position]] = start + end + 2
        }
        start = end + 1
    }
    return ranks
}
