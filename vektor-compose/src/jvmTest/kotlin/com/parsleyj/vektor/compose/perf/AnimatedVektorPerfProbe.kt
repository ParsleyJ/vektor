package com.parsleyj.vektor.compose.perf

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.AnimationBindingScope
import com.parsleyj.vektor.compose.animate
import com.parsleyj.vektor.compose.applyBindings
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.renderTree
import com.parsleyj.vektor.core.style.Style
import kotlin.system.measureNanoTime
import kotlin.test.Test

/**
 * Hand-authored micro-benchmark for [com.parsleyj.vektor.compose.AnimatedVektor]'s
 * per-frame derivation path (issue #166): the binding fold ([applyBindings],
 * one `set` spine rebuild per binding) plus the re-projection of the derived
 * document (`renderTree` over the warm singleton `ProjectionCache` — unchanged
 * subtrees hit, the rebuilt spine misses). The bound value is strictly
 * monotonic so the animated subtree is a genuine cache miss every frame, as in
 * a real animation. Draw cost downstream of projection is NOT included — that
 * is the `SvgRenderer.draw` figure `vektor-render`'s `PerfProbe` measures.
 *
 * Two document sizes on purpose: `ProjectionKey` hashes the subtree by value
 * (O(subtree size) even on a hit), so the 100→1500-node pair exposes the
 * per-frame floor that scales with document size regardless of how small the
 * animated change is.
 *
 * **Not a CI gate.** Gated behind `RUN_PERF=1` like `PerfProbe`; run:
 *
 * ```
 * RUN_PERF=1 ./gradlew :vektor-compose:jvmTest --tests "*AnimatedVektorPerfProbe*"
 * ```
 *
 * Results print to stdout as `PERF …` lines and seed the AnimatedVektor rows
 * of `docs/perf-baseline.md`.
 */
class AnimatedVektorPerfProbe {
    @Test
    fun `animated per-frame fold and reprojection at 100 and 1500 nodes`() {
        if (System.getenv("RUN_PERF") != "1") return
        probeAt(nodeCount = 100)
        probeAt(nodeCount = 1500)
    }
}

private const val WARMUP = 20
private const val ITERATIONS = 100

/** Measure the fold and the full frame at [nodeCount] and print both stats. */
private fun probeAt(nodeCount: Int) {
    val driver = FrameDriver(buildSyntheticDocument(nodeCount))
    printStat("animatedFold@$nodeCount", timeMillis { driver.fold() })
    printStat("animatedFrame@$nodeCount", timeMillis { driver.frame() })
}

/**
 * The per-frame work of one `AnimatedVektor` recomposition, minus composition
 * itself: [fold] re-collects the bindings block into the retained scope and
 * folds it over the base document; [frame] additionally re-projects the
 * derived document. The advancing tick makes every frame's bound value unique.
 */
private class FrameDriver(
    private val base: SvgDocument,
) {
    private val scope = AnimationBindingScope()
    private var tick = 0

    fun fold(): SvgDocument {
        tick++
        scope.reset()
        with(scope) { animate("pulse", SvgCircle.R, 10f + tick * 0.001f) }
        return applyBindings(base, scope.collected) {}
    }

    fun frame() {
        fold().renderTree()
    }
}

private val PULSE_FILL = Style(fill = Paint.Solid(Color.Resolved(0.16f, 0.43f, 0.69f, 1f)))
private val CIRCLE_FILL = Style(fill = Paint.Solid(Color.Resolved(0.2f, 0.4f, 0.8f, 1f)), opacity = 0.8f)
private val RECT_FILL =
    Style(
        fill = Paint.Solid(Color.Resolved(0.8f, 0.4f, 0.2f, 1f)),
        stroke = Paint.Solid(Color.Resolved(0.13f, 0.13f, 0.13f, 1f)),
        strokeWidth = 1f,
    )

/**
 * Synthetic [nodeCount]-shape document mirroring `PerfProbe`'s corpus (mixed
 * circles/rects with fills, stroke, opacity, rounded corners) plus the
 * `id="pulse"` circle the binding targets.
 */
private fun buildSyntheticDocument(nodeCount: Int): SvgDocument =
    Build.document {
        svg(viewBox = Rect(0f, 0f, 256f, 256f)) {
            circle(cx = 128f, cy = 128f, r = 10f, style = PULSE_FILL, id = "pulse")
            for (i in 1 until nodeCount) {
                val x = (i * 7 % 240).toFloat()
                val y = (i * 13 % 240).toFloat()
                if (i % 2 == 0) {
                    circle(cx = x + 8f, cy = y + 8f, r = 6f, style = CIRCLE_FILL)
                } else {
                    rect(x = x, y = y, width = 12f, height = 12f, rx = 2f, style = RECT_FILL)
                }
            }
        }
    }

// The helpers below mirror vektor-render's jvmTest BenchStats/PerfProbe ones —
// test source sets are not visible across modules, so they cannot be imported.

/** Warm up then time [block] [ITERATIONS] times, returning per-run durations in ms. */
private fun timeMillis(block: () -> Unit): List<Double> {
    repeat(WARMUP) { block() }
    val out = ArrayList<Double>(ITERATIONS)
    repeat(ITERATIONS) {
        out.add(measureNanoTime { block() } / 1_000_000.0)
    }
    return out
}

/** The median of [samples] (even-length averaging). */
private fun median(samples: List<Double>): Double {
    val sorted = samples.sorted()
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
}

/** The [p]th percentile of [samples] by linear interpolation between closest ranks. */
private fun percentile(
    samples: List<Double>,
    p: Double,
): Double {
    val sorted = samples.sorted()
    if (sorted.size == 1) return sorted[0]
    val rank = (p / 100.0) * (sorted.size - 1)
    val lo = rank.toInt()
    val hi = if (rank > lo) lo + 1 else lo
    if (lo == hi) return sorted[lo]
    return sorted[lo] + (sorted[hi] - sorted[lo]) * (rank - lo)
}

private fun printStat(
    name: String,
    samples: List<Double>,
) {
    println("PERF $name median=${"%.3f".format(median(samples))}ms p95=${"%.3f".format(percentile(samples, 95.0))}ms")
}
