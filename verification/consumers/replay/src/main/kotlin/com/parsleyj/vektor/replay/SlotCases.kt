package com.parsleyj.vektor.replay

import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.SlotSplice
import com.parsleyj.vektor.core.projection.SpliceAnchor
import com.parsleyj.vektor.core.projection.spliceSlots
import java.io.File

private const val LEAF_CANVAS_WIDTH: Float = 80f
private const val LEAF_CANVAS_HEIGHT: Float = 40f
private const val SPREAD_CANVAS_WIDTH: Float = 400f
private const val SPREAD_CANVAS_HEIGHT: Float = 200f
private const val MISSING_TARGET: String = "no-such-element"
private const val TEMPLATE_UNITS: String = "template units"
private const val CANVAS_PX: String = "canvas px"

private val LEAF_TARGETS: List<String> = listOf("leaf", "moved", "scaled", MISSING_TARGET)
private val SPREAD_TARGETS: List<String> =
    listOf("photo1", "photo2", "photo3", "photo4", "photo5", "photo6", "textbox1", "textbox2", MISSING_TARGET)

/** Replacement boxes, frames, paint order and spliced envelopes, with units on every geometric row. */
internal suspend fun slotsReplacementBox(
    fixture: File,
    trace: Trace,
) {
    spliceFixture(trace, "leaf", parseFixture(fixture, "leaf.svg"), Size(LEAF_CANVAS_WIDTH, LEAF_CANVAS_HEIGHT), LEAF_TARGETS)
    spliceFixture(trace, "spread", parseFixture(fixture, "spread.svg"), Size(SPREAD_CANVAS_WIDTH, SPREAD_CANVAS_HEIGHT), SPREAD_TARGETS)
}

private fun spliceFixture(
    trace: Trace,
    step: String,
    doc: SvgDocument,
    canvas: Size,
    targets: List<String>,
) {
    val prepared = VektorRasterizer.prepareSvgUnloaded(doc)
    val viewBox = prepared.viewBox ?: Rect(0f, 0f, canvas.width, canvas.height)
    val fit = viewBoxFit(viewBox, canvas, PreserveAspectRatio.DEFAULT)
    trace.add(step, "fit", CANVAS_PX, affineFloats("fit", fit))
    val labels = LinkedHashMap<NodeId, String>()
    val splices =
        targets.mapIndexed { index, target ->
            val marker = NodeId.mint()
            labels[marker] = "slot:$target"
            // A missing target gets a fresh id that is in no tree.
            val anchor = doc.getElementById(target)?.nodeId ?: NodeId.mint()
            SlotSplice(marker, SpliceAnchor.Replace(anchor), order = 0, declarationIndex = index, unclipped = false)
        }
    val spliced = prepared.canvasTree(fit).spliceSlots(splices, fit = fit)
    splices.forEach { splice ->
        val label = labels.getValue(splice.markerId)
        val box = spliced.elementBoxes[splice.markerId]
        val frame = spliced.frames[splice.markerId]
        trace.add(step, "slot", "$label box=${box != null} frame=${frame != null}")
        box?.let { rect -> trace.add(step, "element-box", "$label $TEMPLATE_UNITS", rectFloats("box", rect)) }
        frame?.let { affine -> trace.add(step, "frame", "$label $TEMPLATE_UNITS", affineFloats("frame", affine)) }
        trace.add(step, "paint-index", "$label ${spliced.paintIndex[splice.markerId] ?: "none"}")
        trace.add(step, "clip-chain", "$label ${spliced.clipChains[splice.markerId]?.size ?: 0}")
    }
    trace.add(step, "missing-anchors", spliced.missingAnchors.joinToString(",") { id -> labels[id] ?: "unknown" })
    trace.add(step, "unliftable-clips", spliced.unliftableClips.joinToString(",") { id -> labels[id] ?: "unknown" })
    // Node rows: local bounds in each node's own space, abs CTM from canvas origin (canvas px).
    treeRows(trace, "$step.tree", doc, spliced.tree, labels)
}
