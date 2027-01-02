package com.parsleyj.vektor.raster.perf

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.infra.draw.assembly.platformTextMeasurer
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.drawTree
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.runBlocking
import kotlin.system.measureNanoTime
import kotlin.test.Test
import com.parsleyj.vektor.document.geometry.Size as CoreSize

/**
 * Hand-authored micro-benchmark for the soft performance targets,
 * measuring `renderTree` / `toCanvas` / `VektorRasterizer.draw` /
 * `rasterize` (256×256) on a synthetic 100-node document, plus an approximate
 * retained-heap figure.
 *
 * **Not a CI gate.** It is gated behind `RUN_PERF=1` and is a no-op otherwise, so
 * a normal `:feature-rasterize:jvmTest` run skips it (timing on shared runners is too
 * noisy to assert on). Run it explicitly to compare with the soft targets:
 *
 * ```
 * RUN_PERF=1 ./gradlew :feature-rasterize:jvmTest --tests "*PerfProbe*"
 * ```
 *
 * Results print to stdout as `PERF …` lines; targets are in `docs/perf-baseline.md`.
 */
class PerfProbe {
    @Test
    fun `perf baseline on a 100-node document`() {
        if (System.getenv("RUN_PERF") != "1") {
            return
        }

        val svg = buildSyntheticSvg(nodeCount = NODE_COUNT)
        val doc = runBlocking { VektorParser.parse(xml = svg).doc }

        val fit = squareFit(document = doc, side = RENDER_PX)
        val measurer = platformTextMeasurer()
        val bitmap = ImageBitmap(width = RENDER_PX, height = RENDER_PX)
        val canvas = Canvas(image = bitmap)
        val drawSize = Size(width = RENDER_PX.toFloat(), height = RENDER_PX.toFloat())

        val tree = ProjectAssembly.pipeline().renderTree(document = doc)
        val canvasTree = ProjectAssembly.pipeline().toCanvas(tree = tree, fit = fit)

        val renderTreeMs = timeMillis { ProjectAssembly.pipeline().renderTree(document = doc) }
        val toCanvasMs = timeMillis { ProjectAssembly.pipeline().toCanvas(tree = tree, fit = fit) }
        // Isolate VektorRasterizer.draw inside one persistent draw scope so the figure
        // reflects per-frame draw cost, not per-iteration CanvasDrawScope setup.
        val drawMs = ArrayList<Double>(DRAW_ITERS)
        CanvasDrawScope().draw(
            density = Density(density = 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = canvas,
            size = drawSize,
        ) {
            repeat(times = DRAW_WARMUP) { drawTree(scope = this, tree = canvasTree, textMeasurer = measurer) }
            repeat(times = DRAW_ITERS) {
                drawMs.add(
                    measureNanoTime {
                        drawTree(
                            scope = this,
                            tree = canvasTree,
                            textMeasurer = measurer,
                        )
                    } / 1_000_000.0,
                )
            }
        }
        val rasterizeMs =
            timeMillis(iterations = 50, warmup = 10) {
                runBlocking {
                    VektorRasterizer.rasterize(
                        document = doc,
                        size = PixelSize(width = RENDER_PX, height = RENDER_PX),
                    )
                }
            }

        printStat(name = "renderTree", samples = renderTreeMs)
        printStat(name = "toCanvas", samples = toCanvasMs)
        printStat(name = "draw", samples = drawMs)
        printStat(name = "rasterize", samples = rasterizeMs)
        println(message = "PERF heap retainedKb=${"%.1f".format(retainedHeapKb(svg = svg))}")
    }

    private companion object {
        const val NODE_COUNT = 100
        const val RENDER_PX = 256
        const val DRAW_WARMUP = 20
        const val DRAW_ITERS = 100
    }
}

/** Fit the `viewBox` of [document] into a square canvas of [side] pixels. */
private fun squareFit(
    document: SvgDocument,
    side: Int,
): Affine {
    val viewBox = requireNotNull(value = document.root.viewBox) { "the synthetic document declares a viewBox" }
    return viewBoxFit(
        viewBox = viewBox,
        canvas = CoreSize(width = side.toFloat(), height = side.toFloat()),
        par = document.root.preserveAspectRatio,
    )
}

/** Build a synthetic SVG with [nodeCount] mixed shapes to exercise the pipeline. */
private fun buildSyntheticSvg(nodeCount: Int): String =
    buildString {
        append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 256 256\">")
        for (i in 0 until nodeCount) {
            val x = (i * 7) % 240
            val y = (i * 13) % 240
            if (i % 2 == 0) {
                append("<circle cx=\"${x + 8}\" cy=\"${y + 8}\" r=\"6\" fill=\"#3366cc\" opacity=\"0.8\"/>")
            } else {
                append(
                    "<rect x=\"$x\" y=\"$y\" width=\"12\" height=\"12\" rx=\"2\" " +
                        "fill=\"#cc6633\" stroke=\"#222222\" stroke-width=\"1\"/>",
                )
            }
        }
        append("</svg>")
    }

/** Warm up then time [block] [iterations] times, returning per-run durations in ms. */
private fun timeMillis(
    iterations: Int = 100,
    warmup: Int = 20,
    block: () -> Unit,
): List<Double> {
    repeat(times = warmup) { block() }
    val out = ArrayList<Double>(iterations)
    repeat(times = iterations) {
        out.add(measureNanoTime { block() } / 1_000_000.0)
    }
    return out
}

/**
 * Approximate retained heap (KB) of one parsed [svg] document. A single small
 * document is below the gc-delta noise floor, so this holds [copies] parsed
 * documents alive and divides the measured heap growth — amortizing JIT/GC jitter.
 */
private fun retainedHeapKb(
    svg: String,
    copies: Int = 500,
): Double {
    val rt = Runtime.getRuntime()
    System.gc()
    System.gc()
    val before = rt.totalMemory() - rt.freeMemory()
    val held = ArrayList<Any>(copies)
    repeat(times = copies) { held.add(runBlocking { VektorParser.parse(xml = svg).doc }) }
    System.gc()
    System.gc()
    val after = rt.totalMemory() - rt.freeMemory()
    // Touch `held` after the second measurement so it can't be collected early.
    check(value = held.size == copies)
    return ((after - before).coerceAtLeast(minimumValue = 0L) / 1024.0) / copies
}

private fun printStat(
    name: String,
    samples: List<Double>,
) {
    println(
        message = "PERF $name median=${"%.3f".format(
            median(samples = samples),
        )}ms p95=${"%.3f".format(percentile(samples = samples, p = 95.0))}ms",
    )
}
