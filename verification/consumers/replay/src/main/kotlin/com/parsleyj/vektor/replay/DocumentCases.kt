package com.parsleyj.vektor.replay

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.append
import com.parsleyj.vektor.bringToFront
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.hex
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.get
import com.parsleyj.vektor.indexInParent
import com.parsleyj.vektor.move
import com.parsleyj.vektor.parentOf
import com.parsleyj.vektor.parser.CssPolicy
import com.parsleyj.vektor.parser.ParseResult
import com.parsleyj.vektor.parser.UnknownPolicy
import com.parsleyj.vektor.remove
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.set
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

/** Parse policies, issue text/source/order, and the parse-then-render issue sequence. */
internal suspend fun parsePolicyOrder(
    fixture: File,
    trace: Trace,
) {
    val wrongRoot = File(fixture, "wrong-root.svg").readText()
    val mixed = File(fixture, "mixed.svg").readText()
    recordParse(trace, "wrong-root.lenient") { VektorParser.parse(wrongRoot) }
    recordParse(trace, "wrong-root.strict") { VektorParser.parse(wrongRoot, strict = true) }
    recordParse(trace, "mixed.lenient") { VektorParser.parse(mixed) }
    recordParse(trace, "mixed.strict") { VektorParser.parse(mixed, strict = true) }
    recordParse(trace, "mixed.recurse-unknown") { VektorParser.parse(mixed, unknown = UnknownPolicy.RecurseChildren) }
    recordParse(trace, "mixed.css-none") { VektorParser.parse(mixed, css = CssPolicy.None) }
    recordParse(trace, "mixed.lang-it") { VektorParser.parse(mixed, systemLanguages = listOf(ITALIAN)) }
    val parsed = VektorParser.parse(mixed).doc
    val pipelineIssues = mutableListOf<SvgIssue>()
    VektorPipeline.renderTree(parsed, onIssue = { issue -> pipelineIssues += issue })
    issueRows(trace, "mixed.render-tree", "issue", pipelineIssues)
    // One callback sees parse issues and render issues; their interleaving is the observation.
    val result =
        VektorRasterizer.rasterizeSvg(
            mixed,
            IntSize(POLICY_CANVAS_PX, POLICY_CANVAS_PX),
            onIssue = { issue -> trace.add("mixed.rasterize-svg", "callback", formatIssue(issue)) },
        )
    issueRows(trace, "mixed.rasterize-svg", "result", result.issues)
    trace.add("mixed.rasterize-svg", "pixels", pixelHash(result.bitmap))
}

/** DSL vs parsed equivalence, then edit, append, reorder, replace, remove, serialize and reparse. */
internal suspend fun documentEditRoundtrip(
    fixture: File,
    trace: Trace,
) {
    val parsed = VektorParser.parse(File(fixture, "input.svg").readText()).doc
    val built = builtEquivalent()
    val parsedSvg = writeSvg(parsed).svg
    val builtSvg = writeSvg(built).svg
    trace.add("equivalence", "parsed.write", textHash(parsedSvg))
    trace.add("equivalence", "built.write", textHash(builtSvg))
    trace.add("equivalence", "equal", (parsedSvg == builtSvg).toString())

    val r1 = nodeIdOf(parsed, "r1")
    val edited = parsed.set(r1, SvgRect.X, R1_EDITED_X)
    trace.add("set", "edited.x", edited.get(r1, SvgRect.X).toString())
    trace.add("set", "snapshot.x", parsed.get(r1, SvgRect.X).toString())
    trace.add("set", "same-node-id", (nodeIdOf(edited, "r1") == r1).toString())

    val layer = nodeIdOf(edited, "layer")
    val c2 = Build.circle(C2_CENTER, C2_CENTER, C2_R, id = "c2")
    val appended = edited.append(layer, c2)
    siblingRows(trace, "append", appended, c2.nodeId)
    trace.add("append", "snapshot.children", childLabels(edited, r1))

    val fronted = appended.bringToFront(r1)
    siblingRows(trace, "bring-to-front", fronted, r1)
    val c1 = nodeIdOf(fronted, "c1")
    val moved = fronted.move(c1, fronted.root.nodeId, 0)
    siblingRows(trace, "move-to-root", moved, c1)
    trace.add("move-to-root", "layer.children", childLabels(moved, r1))

    val r2 = nodeIdOf(moved, "r2")
    val r3 = Build.rect(R3_ORIGIN, R3_ORIGIN, R3_SIZE, R3_SIZE, id = "r3")
    val replaced = moved.replace(r2, r3)
    siblingRows(trace, "replace", replaced, r3.nodeId)
    trace.add("replace", "old-node-present", (replaced.findById(r2) != null).toString())

    val removed = replaced.remove(c2.nodeId)
    trace.add("remove", "layer.children", childLabels(removed, r1))
    trace.add("remove", "removed-present", (removed.findById(c2.nodeId) != null).toString())
    trace.add("remove", "snapshot-present", (replaced.findById(c2.nodeId) != null).toString())

    val written = writeSvg(removed)
    issueRows(trace, "serialize", "issue", written.issues)
    trace.add("serialize", "write", textHash(written.svg))
    val reparsed = VektorParser.parse(written.svg)
    issueRows(trace, "reparse", "issue", reparsed.issues)
    val rewritten = writeSvg(reparsed.doc).svg
    trace.add("reparse", "write", textHash(rewritten))
    trace.add("reparse", "stable", (rewritten == written.svg).toString())
    trace.add("bounds.edited", "intrinsic", "", rectFloats("bounds", VektorPipeline.intrinsicBounds(removed)))
    trace.add("bounds.reparsed", "intrinsic", "", rectFloats("bounds", VektorPipeline.intrinsicBounds(reparsed.doc)))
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
            trace.add(step, "exception", "${error.javaClass.name}: ${error.message}")
            return
        }
    issueRows(trace, step, "issue", result.issues)
    trace.add(step, "elements", countNodes(result.doc).toString())
    trace.add(step, "write", textHash(writeSvg(result.doc).svg))
}

private fun builtEquivalent(): SvgDocument =
    Build.document {
        svg(viewBox = Rect(0f, 0f, EDIT_VIEWBOX, EDIT_VIEWBOX)) {
            g(id = "layer") {
                rect(R1_X, R1_Y, R1_SIZE, R1_SIZE, style = Style(fill = Paint.Solid(hex("#336699"))), id = "r1")
                circle(C1_CX, C1_CY, C1_R, style = Style(fill = Paint.Solid(hex("#ffcc00"))), id = "c1")
                rect(R2_X, R2_Y, R2_SIZE, R2_SIZE, style = Style(fill = Paint.Solid(hex("#cc3300"))), id = "r2")
            }
        }
    }

private fun siblingRows(
    trace: Trace,
    step: String,
    doc: SvgDocument,
    node: NodeId,
) {
    trace.add(step, "parent", doc.parentOf(node)?.id ?: ROOT_LABEL)
    trace.add(step, "index", doc.indexInParent(node)?.toString() ?: "none")
    trace.add(step, "siblings", childLabels(doc, node))
}

private fun childLabels(
    doc: SvgDocument,
    child: NodeId,
): String =
    doc
        .parentOf(child)
        ?.children
        ?.joinToString(",") { node -> node.id ?: "anon" } ?: "no-parent"

private fun nodeIdOf(
    doc: SvgDocument,
    svgId: String,
): NodeId = requireNotNull(doc.getElementById(svgId)) { "fixture lost #$svgId" }.nodeId

private fun countNodes(doc: SvgDocument): Int {
    val nodes = mutableListOf<NodeId>()
    doc.walk { node -> nodes += node.nodeId }
    return nodes.size
}

internal fun textHash(text: String): String = "sha256:${sha256(text.encodeToByteArray())}"
