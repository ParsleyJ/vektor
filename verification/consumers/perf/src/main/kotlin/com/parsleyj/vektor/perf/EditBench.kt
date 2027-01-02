package com.parsleyj.vektor.perf

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.hex
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.write.writeSvg
import kotlin.system.exitProcess

// Diagnostic projection-edit microbenchmark: public API only, never gates. See verification/edit-bench.sh.

private const val DEFAULT_ROUNDS: Int = 3000
private const val WARMUP_FRAMES: Int = 3000
private const val DOC_SIZE: Float = 256f
private const val OUTER_GROUPS: Int = 4
private const val LEAVES_PER_GROUP: Int = 25
private const val LEAF_STEP: Float = 10f
private const val LEAF_SIZE: Float = 8f
private const val LEAF_RADIUS_SMALL: Float = 4f
private const val LEAF_RADIUS_LARGE: Float = 5f
private const val GRID_COLUMNS: Int = 10
private const val EXIT_USAGE: Int = 64
private const val QUANTILE_LOW: Double = 0.10
private const val QUANTILE_HIGH: Double = 0.90
private const val VIEWPORT_SIDE: Float = 80f
private const val PAN_NEAR_X: Float = 10f
private const val PAN_NEAR_X_ALT: Float = 20f
private const val PAN_FAR_X: Float = 110f
private const val LEAF_FILL: String = "#3366cc"
private const val ROOT_FILL_A: String = "#cc3333"
private const val ROOT_FILL_B: String = "#33cc33"
private const val STROKE_A: String = "#000000"
private const val STROKE_B: String = "#ffffff"
private const val SYNTHETIC_NODES: Int = 100
private const val STYLE_BLOCK: String =
    "<style>circle{stroke:#000000}.c{fill:#ff0000}#first{opacity:0.5}</style>"
private const val SVG_TAG_END: String = ">"
private const val CIRCLE_OPEN: String = "<circle "
private const val RECT_OPEN: String = "<rect "
private const val CIRCLE_OPEN_CLASSED: String = "<circle class=\"c\" "
private const val RECT_OPEN_CLASSED: String = "<rect class=\"c\" "
private const val CIRCLE_OPEN_FIRST: String = "<circle id=\"first\" "
private const val USAGE: String = "usage: EditBenchKt [rounds]"
private const val ROW_FORMAT: String = "%-22s %10.0f %10.0f %10.0f"
private const val CASE_PARSE_STYLE: String = "parse-style"
private const val CASE_WRITE: String = "write"
private const val CASE_SAME: String = "same-document"
private const val CASE_LEAF_GEOMETRY: String = "leaf-geometry-set"
private const val CASE_LEAF_STROKE: String = "leaf-stroke-set"
private const val CASE_ROOT_FILL: String = "root-fill-set"
private const val CASE_PAN_IN_BUCKET: String = "pan-in-bucket"
private const val CASE_PAN_ACROSS_BUCKETS: String = "pan-across-buckets"

private class BenchDoc(
    val doc: SvgDocument,
    val rootGroup: NodeId,
    val leaf: NodeId,
)

private class BenchFrame(
    val doc: SvgDocument,
    val size: Int,
)

private class BenchCase(
    val name: String,
    val frame: suspend (SvgDocument, BenchDoc, Int) -> BenchFrame,
)

private fun buildBenchDoc(): BenchDoc {
    var rootGroup: NodeId? = null
    var leaf: NodeId? = null
    val doc =
        Build.document {
            svg(viewBox = Rect(0f, 0f, DOC_SIZE, DOC_SIZE)) {
                val root =
                    g {
                        for (outer in 0 until OUTER_GROUPS) {
                            g {
                                g {
                                    for (index in 0 until LEAVES_PER_GROUP) {
                                        val x = (index % GRID_COLUMNS) * LEAF_STEP + outer * LEAF_STEP * GRID_COLUMNS
                                        val y = (index / GRID_COLUMNS) * LEAF_STEP
                                        val style = Style(fill = Paint.Solid(hex(LEAF_FILL)))
                                        if (outer == 0 && index == 0) {
                                            leaf = circle(cx = x, cy = y, r = LEAF_RADIUS_SMALL, style = style).nodeId
                                        } else {
                                            rect(x = x, y = y, width = LEAF_SIZE, height = LEAF_SIZE, style = style)
                                        }
                                    }
                                }
                            }
                        }
                    }
                rootGroup = root.nodeId
            }
        }
    return BenchDoc(
        doc,
        requireNotNull(rootGroup) { "root group was not built" },
        requireNotNull(leaf) { "leaf circle was not built" },
    )
}

/** The synthetic document plus a `<style>` block whose type, class and id selectors match its elements. */
private fun styledSyntheticSvg(): String =
    buildSyntheticSvg(SYNTHETIC_NODES)
        .replaceFirst(SVG_TAG_END, SVG_TAG_END + STYLE_BLOCK)
        .replace(CIRCLE_OPEN, CIRCLE_OPEN_CLASSED)
        .replace(RECT_OPEN, RECT_OPEN_CLASSED)
        .replaceFirst(CIRCLE_OPEN, CIRCLE_OPEN_FIRST)

private fun benchCases(
    styledSvg: String,
    parsed: SvgDocument,
): List<BenchCase> =
    listOf(
        BenchCase(CASE_SAME) { doc, _, _ -> BenchFrame(doc, ProjectAssembly.pipeline().renderTree(doc).size) },
        BenchCase(CASE_LEAF_GEOMETRY) { doc, fixture, frame ->
            val radius =
                if (frame % 2 == 0) {
                    LEAF_RADIUS_LARGE
                } else {
                    LEAF_RADIUS_SMALL
                }
            val edited = doc.set(fixture.leaf, SvgCircle.R, radius)
            BenchFrame(edited, ProjectAssembly.pipeline().renderTree(edited).size)
        },
        BenchCase(CASE_LEAF_STROKE) { doc, fixture, frame ->
            val stroke =
                if (frame % 2 == 0) {
                    STROKE_A
                } else {
                    STROKE_B
                }
            val style = Style(fill = Paint.Solid(hex(LEAF_FILL)), stroke = Paint.Solid(hex(stroke)))
            val edited = doc.set(fixture.leaf, Attributes.Style, style)
            BenchFrame(edited, ProjectAssembly.pipeline().renderTree(edited).size)
        },
        BenchCase(CASE_ROOT_FILL) { doc, fixture, frame ->
            val fill =
                if (frame % 2 == 0) {
                    ROOT_FILL_A
                } else {
                    ROOT_FILL_B
                }
            val edited = doc.set(fixture.rootGroup, Attributes.Style, Style(fill = Paint.Solid(hex(fill))))
            BenchFrame(edited, ProjectAssembly.pipeline().renderTree(edited).size)
        },
        BenchCase(CASE_PAN_IN_BUCKET) { doc, _, frame ->
            val x =
                if (frame % 2 == 0) {
                    PAN_NEAR_X
                } else {
                    PAN_NEAR_X_ALT
                }
            BenchFrame(doc, ProjectAssembly.pipeline().renderTree(doc, Rect(x, PAN_NEAR_X, VIEWPORT_SIDE, VIEWPORT_SIDE)).size)
        },
        BenchCase(CASE_PAN_ACROSS_BUCKETS) { doc, _, frame ->
            val x =
                if (frame % 2 == 0) {
                    PAN_NEAR_X
                } else {
                    PAN_FAR_X
                }
            BenchFrame(doc, ProjectAssembly.pipeline().renderTree(doc, Rect(x, PAN_NEAR_X, VIEWPORT_SIDE, VIEWPORT_SIDE)).size)
        },
        BenchCase(CASE_PARSE_STYLE) { doc, _, _ ->
            BenchFrame(
                doc,
                VektorParser
                    .parse(styledSvg)
                    .doc.root.children.size,
            )
        },
        BenchCase(CASE_WRITE) { doc, _, _ -> BenchFrame(doc, writeSvg(parsed).svg.length) },
    )

private suspend fun runCase(
    case: BenchCase,
    fixture: BenchDoc,
    rounds: Int,
    clock: MonotonicClock,
): List<Double> {
    var doc = fixture.doc
    var sink = 0L
    for (frame in 0 until WARMUP_FRAMES) {
        val result = case.frame(doc, fixture, frame)
        doc = result.doc
        sink += result.size
    }
    System.gc()
    val samples = ArrayList<Double>(rounds)
    for (frame in 0 until rounds) {
        val start = clock.nanos()
        val result = case.frame(doc, fixture, frame)
        samples.add((clock.nanos() - start).toDouble())
        doc = result.doc
        sink += result.size
    }
    check(sink > 0) { "benchmark produced no renderables" }
    return samples
}

/** `EditBenchKt [rounds]`: one line per case, `case  median_ns  p10_ns  p90_ns`; the `compose-*` rows come last. */
public suspend fun main(args: Array<String>) {
    val rounds = args.getOrNull(0)?.toIntOrNull() ?: DEFAULT_ROUNDS
    if (rounds <= 0) {
        System.err.println(USAGE)
        exitProcess(EXIT_USAGE)
    }
    val fixture = buildBenchDoc()
    val parsed = VektorParser.parse(buildSyntheticSvg(SYNTHETIC_NODES)).doc
    for (case in benchCases(styledSyntheticSvg(), parsed)) {
        val sorted = runCase(case, fixture, rounds, SystemMonotonicClock).sorted()
        println(
            ROW_FORMAT.format(
                case.name,
                median(sorted),
                quantile(sorted, QUANTILE_LOW),
                quantile(sorted, QUANTILE_HIGH),
            ),
        )
    }
    for (case in runComposeCases(rounds, SystemMonotonicClock)) {
        println(
            ROW_FORMAT.format(
                case.name,
                median(case.sorted),
                quantile(case.sorted, QUANTILE_LOW),
                quantile(case.sorted, QUANTILE_HIGH),
            ),
        )
    }
}
