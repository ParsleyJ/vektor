package com.parsleyj.vektor.replay

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.raster.rasterizeSvg
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.hex
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.document.append
import com.parsleyj.vektor.document.bringToFront
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.indexInParent
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.move
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.parentOf
import com.parsleyj.vektor.document.remove
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parse.ParseResult
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.write.writeSvg
import java.io.File

private const val POLICY_CANVAS_PX: Int = 64
private const val EDIT_VIEWBOX: Float = 100f
private const val R1_X: Float = 10f
private const val R1_EDITED_X: Float = 15f
private const val R1_Y: Float = 10f
private const val R1_SIZE: Float = 20f
private const val C1_CX: Float = 60f
private const val C1_CY: Float = 20f
private const val C1_R: Float = 10f
private const val R2_X: Float = 10f
private const val R2_Y: Float = 60f
private const val R2_SIZE: Float = 30f
private const val C2_CENTER: Float = 80f
private const val C2_R: Float = 5f
private const val R3_ORIGIN: Float = 50f
private const val R3_SIZE: Float = 40f
private const val ROOT_LABEL: String = "root"
private const val ITALIAN: String = "it"

private const val WRONG_ROOT_FIXTURE: String = "wrong-root.svg"
private const val MIXED_FIXTURE: String = "mixed.svg"
private const val INPUT_FIXTURE: String = "input.svg"

private const val STEP_WRONG_ROOT_LENIENT: String = "wrong-root.lenient"
private const val STEP_WRONG_ROOT_STRICT: String = "wrong-root.strict"
private const val STEP_MIXED_LENIENT: String = "mixed.lenient"
private const val STEP_MIXED_STRICT: String = "mixed.strict"
private const val STEP_MIXED_RECURSE_UNKNOWN: String = "mixed.recurse-unknown"
private const val STEP_MIXED_CSS_NONE: String = "mixed.css-none"
private const val STEP_MIXED_LANG_IT: String = "mixed.lang-it"
private const val STEP_MIXED_RENDER_TREE: String = "mixed.render-tree"
private const val STEP_MIXED_RASTERIZE_SVG: String = "mixed.rasterize-svg"
private const val STEP_EQUIVALENCE: String = "equivalence"
private const val STEP_SET: String = "set"
private const val STEP_APPEND: String = "append"
private const val STEP_BRING_TO_FRONT: String = "bring-to-front"
private const val STEP_MOVE_TO_ROOT: String = "move-to-root"
private const val STEP_REPLACE: String = "replace"
private const val STEP_REMOVE: String = "remove"
private const val STEP_SERIALIZE: String = "serialize"
private const val STEP_REPARSE: String = "reparse"

private const val KIND_ISSUE: String = "issue"
private const val KIND_CALLBACK: String = "callback"
private const val KIND_RESULT: String = "result"
private const val KIND_PIXELS: String = "pixels"
private const val KEY_PARSED_WRITE: String = "parsed.write"
private const val KEY_BUILT_WRITE: String = "built.write"
private const val KEY_EQUAL: String = "equal"
private const val KEY_EDITED_X: String = "edited.x"
private const val KEY_SNAPSHOT_X: String = "snapshot.x"
private const val KEY_SAME_NODE_ID: String = "same-node-id"
private const val KEY_SNAPSHOT_CHILDREN: String = "snapshot.children"
private const val KEY_LAYER_CHILDREN: String = "layer.children"
private const val KEY_OLD_NODE_PRESENT: String = "old-node-present"
private const val KEY_REMOVED_PRESENT: String = "removed-present"
private const val KEY_SNAPSHOT_PRESENT: String = "snapshot-present"
private const val KEY_WRITE: String = "write"
private const val KEY_STABLE: String = "stable"
private const val KEY_INTRINSIC: String = "intrinsic"
private const val KEY_EXCEPTION: String = "exception"
private const val KEY_ELEMENTS: String = "elements"
private const val KEY_PARENT: String = "parent"
private const val KEY_INDEX: String = "index"
private const val KEY_SIBLINGS: String = "siblings"

private const val BOUNDS_PREFIX: String = "bounds"
private const val STEP_BOUNDS_EDITED: String = "bounds.edited"
private const val STEP_BOUNDS_REPARSED: String = "bounds.reparsed"

private const val NODE_R1: String = "r1"
private const val NODE_C1: String = "c1"
private const val NODE_R2: String = "r2"
private const val NODE_R3: String = "r3"
private const val NODE_C2: String = "c2"
private const val NODE_LAYER: String = "layer"

private const val FILL_R1: String = "#336699"
private const val FILL_C1: String = "#ffcc00"
private const val FILL_R2: String = "#cc3300"

private const val SUITE_TESTS_PATH: String = "feature-rasterize/test-resources/resvg-suite/tests"
private const val SVG_EXTENSION: String = "svg"
private const val STEP_TOTALS: String = "totals"
private const val KIND_PARSE_ISSUE: String = "parse.issue"
private const val KIND_WRITE_ISSUE: String = "write.issue"
private const val KEY_SEEN: String = "seen"
private const val KEY_ROUND_TRIPPED: String = "round-tripped"
private const val KEY_SKIPPED_EXCEPTION: String = "skipped.exception"
private const val KEY_SKIPPED_WRITER_ISSUES: String = "skipped.writer-issues"

private const val NONE_LABEL: String = "none"
private const val ANON_LABEL: String = "anon"
private const val NO_PARENT_LABEL: String = "no-parent"
private const val SHA256_PREFIX: String = "sha256:"

/** Parse policies, issue text/source/order, and the parse-then-render issue sequence. */
internal suspend fun parsePolicyOrder(
    fixture: File,
    trace: Trace,
) {
    val wrongRoot = File(fixture, WRONG_ROOT_FIXTURE).readText()
    val mixed = File(fixture, MIXED_FIXTURE).readText()
    recordParse(trace, STEP_WRONG_ROOT_LENIENT) { VektorParser.parse(wrongRoot) }
    recordParse(trace, STEP_WRONG_ROOT_STRICT) { VektorParser.parse(wrongRoot, strict = true) }
    recordParse(trace, STEP_MIXED_LENIENT) { VektorParser.parse(mixed) }
    recordParse(trace, STEP_MIXED_STRICT) { VektorParser.parse(mixed, strict = true) }
    recordParse(trace, STEP_MIXED_RECURSE_UNKNOWN) { VektorParser.parse(mixed, unknown = UnknownPolicy.RecurseChildren) }
    recordParse(trace, STEP_MIXED_CSS_NONE) { VektorParser.parse(mixed, css = CssPolicy.None) }
    recordParse(trace, STEP_MIXED_LANG_IT) { VektorParser.parse(mixed, systemLanguages = listOf(ITALIAN)) }
    val parsed = VektorParser.parse(mixed).doc
    val pipelineIssues = mutableListOf<SvgIssue>()
    ProjectAssembly.pipeline().renderTree(parsed, onIssue = { issue -> pipelineIssues += issue })
    issueRows(trace, STEP_MIXED_RENDER_TREE, KIND_ISSUE, pipelineIssues)
    // One callback sees parse issues and render issues; their interleaving is the observation.
    val result =
        VektorRasterizer.rasterizeSvg(
            mixed,
            PixelSize(POLICY_CANVAS_PX, POLICY_CANVAS_PX),
            onIssue = { issue -> trace.add(STEP_MIXED_RASTERIZE_SVG, KIND_CALLBACK, formatIssue(issue)) },
        )
    issueRows(trace, STEP_MIXED_RASTERIZE_SVG, KIND_RESULT, result.issues)
    trace.add(STEP_MIXED_RASTERIZE_SVG, KIND_PIXELS, pixelHash(result.bitmap))
}

/** DSL vs parsed equivalence, then edit, append, reorder, replace, remove, serialize and reparse. */
internal suspend fun documentEditRoundtrip(
    fixture: File,
    trace: Trace,
) {
    val parsed = VektorParser.parse(File(fixture, INPUT_FIXTURE).readText()).doc
    val built = builtEquivalent()
    val parsedSvg = writeSvg(parsed).svg
    val builtSvg = writeSvg(built).svg
    trace.add(STEP_EQUIVALENCE, KEY_PARSED_WRITE, textHash(parsedSvg))
    trace.add(STEP_EQUIVALENCE, KEY_BUILT_WRITE, textHash(builtSvg))
    trace.add(STEP_EQUIVALENCE, KEY_EQUAL, (parsedSvg == builtSvg).toString())

    val r1 = nodeIdOf(parsed, NODE_R1)
    val edited = parsed.set(r1, SvgRect.X, R1_EDITED_X)
    trace.add(STEP_SET, KEY_EDITED_X, edited.get(r1, SvgRect.X).toString())
    trace.add(STEP_SET, KEY_SNAPSHOT_X, parsed.get(r1, SvgRect.X).toString())
    trace.add(STEP_SET, KEY_SAME_NODE_ID, (nodeIdOf(edited, NODE_R1) == r1).toString())

    val layer = nodeIdOf(edited, NODE_LAYER)
    val c2 = Build.circle(C2_CENTER, C2_CENTER, C2_R, id = NODE_C2)
    val appended = edited.append(layer, c2)
    siblingRows(trace, STEP_APPEND, appended, c2.nodeId)
    trace.add(STEP_APPEND, KEY_SNAPSHOT_CHILDREN, childLabels(edited, r1))

    val fronted = appended.bringToFront(r1)
    siblingRows(trace, STEP_BRING_TO_FRONT, fronted, r1)
    val c1 = nodeIdOf(fronted, NODE_C1)
    val moved = fronted.move(c1, fronted.root.nodeId, 0)
    siblingRows(trace, STEP_MOVE_TO_ROOT, moved, c1)
    trace.add(STEP_MOVE_TO_ROOT, KEY_LAYER_CHILDREN, childLabels(moved, r1))

    val r2 = nodeIdOf(moved, NODE_R2)
    val r3 = Build.rect(R3_ORIGIN, R3_ORIGIN, R3_SIZE, R3_SIZE, id = NODE_R3)
    val replaced = moved.replace(r2, r3)
    siblingRows(trace, STEP_REPLACE, replaced, r3.nodeId)
    trace.add(STEP_REPLACE, KEY_OLD_NODE_PRESENT, (replaced.findById(r2) != null).toString())

    val removed = replaced.remove(c2.nodeId)
    trace.add(STEP_REMOVE, KEY_LAYER_CHILDREN, childLabels(removed, r1))
    trace.add(STEP_REMOVE, KEY_REMOVED_PRESENT, (removed.findById(c2.nodeId) != null).toString())
    trace.add(STEP_REMOVE, KEY_SNAPSHOT_PRESENT, (replaced.findById(c2.nodeId) != null).toString())

    val written = writeSvg(removed)
    issueRows(trace, STEP_SERIALIZE, KIND_ISSUE, written.issues)
    trace.add(STEP_SERIALIZE, KEY_WRITE, textHash(written.svg))
    val reparsed = VektorParser.parse(written.svg)
    issueRows(trace, STEP_REPARSE, KIND_ISSUE, reparsed.issues)
    val rewritten = writeSvg(reparsed.doc).svg
    trace.add(STEP_REPARSE, KEY_WRITE, textHash(rewritten))
    trace.add(STEP_REPARSE, KEY_STABLE, (rewritten == written.svg).toString())
    trace.add(STEP_BOUNDS_EDITED, KEY_INTRINSIC, "", rectFloats(BOUNDS_PREFIX, ProjectAssembly.pipeline().intrinsicBounds(removed)))
    trace.add(STEP_BOUNDS_REPARSED, KEY_INTRINSIC, "", rectFloats(BOUNDS_PREFIX, ProjectAssembly.pipeline().intrinsicBounds(reparsed.doc)))
}

/** The resvg suite's test directory inside [root], the root under test. */
internal fun resvgSuiteTests(root: File): File = File(root, SUITE_TESTS_PATH)

/**
 * Every `.svg` under [suite], in sorted relative-path order, one step per file: parse issues in
 * order, element count, written-text hash, writer issues and whether writing the reparsed text
 * gives the same text; or, when the parse throws, the exception's simple class name. Ends with
 * the suite totals.
 */
internal suspend fun corpusResvgSuite(
    suite: File,
    trace: Trace,
) {
    val paths =
        suite
            .walkTopDown()
            .filter { file -> file.isFile && file.extension == SVG_EXTENSION }
            .map { file -> file.relativeTo(suite).invariantSeparatorsPath }
            .sorted()
            .toList()
    val totals = CorpusTotals()
    for (path in paths) {
        recordCorpusFile(trace, path, File(suite, path).readText(), totals)
    }
    trace.add(STEP_TOTALS, KEY_SEEN, totals.seen.toString())
    trace.add(STEP_TOTALS, KEY_ROUND_TRIPPED, totals.roundTripped.toString())
    trace.add(STEP_TOTALS, KEY_SKIPPED_EXCEPTION, totals.skippedException.toString())
    trace.add(STEP_TOTALS, KEY_SKIPPED_WRITER_ISSUES, totals.skippedWriterIssues.toString())
}

/** Running counts of the corpus case. */
private class CorpusTotals {
    var seen: Int = 0
    var roundTripped: Int = 0
    var skippedException: Int = 0
    var skippedWriterIssues: Int = 0
}

private suspend fun recordCorpusFile(
    trace: Trace,
    step: String,
    text: String,
    totals: CorpusTotals,
) {
    totals.seen++
    val parsed = runCatching { VektorParser.parse(text) }
    val failure = parsed.exceptionOrNull()
    if (failure is Exception) {
        // Any throw is the observation; only its class is stable enough to compare.
        trace.add(step, KEY_EXCEPTION, failure.javaClass.simpleName)
        totals.skippedException++
        return
    } else if (failure != null) {
        throw failure
    }
    val result = parsed.getOrThrow()
    issueRows(trace, step, KIND_PARSE_ISSUE, result.issues)
    trace.add(step, KEY_ELEMENTS, countNodes(result.doc).toString())
    val written = writeSvg(result.doc)
    trace.add(step, KEY_WRITE, textHash(written.svg))
    issueRows(trace, step, KIND_WRITE_ISSUE, written.issues)
    if (written.issues.isNotEmpty()) {
        totals.skippedWriterIssues++
        return
    }
    val stable = writeSvg(VektorParser.parse(written.svg).doc).svg == written.svg
    trace.add(step, KEY_STABLE, stable.toString())
    if (stable) {
        totals.roundTripped++
    }
}

private suspend fun recordParse(
    trace: Trace,
    step: String,
    parse: suspend () -> ParseResult,
) {
    val result =
        try {
            parse()
        } catch (error: IllegalArgumentException) {
            trace.add(step, KEY_EXCEPTION, "${error.javaClass.name}: ${error.message}")
            return
        }
    issueRows(trace, step, KIND_ISSUE, result.issues)
    trace.add(step, KEY_ELEMENTS, countNodes(result.doc).toString())
    trace.add(step, KEY_WRITE, textHash(writeSvg(result.doc).svg))
}

private fun builtEquivalent(): SvgDocument =
    Build.document {
        svg(viewBox = Rect(0f, 0f, EDIT_VIEWBOX, EDIT_VIEWBOX)) {
            g(id = NODE_LAYER) {
                rect(R1_X, R1_Y, R1_SIZE, R1_SIZE, style = Style(fill = Paint.Solid(hex(FILL_R1))), id = NODE_R1)
                circle(C1_CX, C1_CY, C1_R, style = Style(fill = Paint.Solid(hex(FILL_C1))), id = NODE_C1)
                rect(R2_X, R2_Y, R2_SIZE, R2_SIZE, style = Style(fill = Paint.Solid(hex(FILL_R2))), id = NODE_R2)
            }
        }
    }

private fun siblingRows(
    trace: Trace,
    step: String,
    doc: SvgDocument,
    node: NodeId,
) {
    trace.add(step, KEY_PARENT, doc.parentOf(node)?.id ?: ROOT_LABEL)
    trace.add(step, KEY_INDEX, doc.indexInParent(node)?.toString() ?: NONE_LABEL)
    trace.add(step, KEY_SIBLINGS, childLabels(doc, node))
}

private fun childLabels(
    doc: SvgDocument,
    child: NodeId,
): String =
    doc
        .parentOf(child)
        ?.children
        ?.joinToString(",") { node -> node.id ?: ANON_LABEL } ?: NO_PARENT_LABEL

private fun nodeIdOf(
    doc: SvgDocument,
    svgId: String,
): NodeId = requireNotNull(doc.getElementById(svgId)) { "fixture lost #$svgId" }.nodeId

private fun countNodes(doc: SvgDocument): Int {
    val nodes = mutableListOf<NodeId>()
    doc.walk { node -> nodes += node.nodeId }
    return nodes.size
}

internal fun textHash(text: String): String = SHA256_PREFIX + sha256(text.encodeToByteArray())
