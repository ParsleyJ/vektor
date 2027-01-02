package com.parsleyj.vektor.replay

import com.parsleyj.vektor.compose.SvgPreparer
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.feature.display.domain.SlotSplice
import com.parsleyj.vektor.feature.display.domain.SpliceAnchor
import com.parsleyj.vektor.feature.display.domain.spliceSlots
import java.io.File

private const val LEAF_CANVAS_WIDTH: Float = 80f
private const val LEAF_CANVAS_HEIGHT: Float = 40f
private const val BOARD_CANVAS_WIDTH: Float = 400f
private const val BOARD_CANVAS_HEIGHT: Float = 200f
private const val MISSING_TARGET: String = "no-such-element"
private const val TEMPLATE_UNITS: String = "template units"
private const val CANVAS_PX: String = "canvas px"

private const val TARGET_LEAF: String = "leaf"
private const val TARGET_MOVED: String = "moved"
private const val TARGET_SCALED: String = "scaled"
private const val TARGET_TILE_1: String = "tile1"
private const val TARGET_TILE_2: String = "tile2"
private const val TARGET_TILE_3: String = "tile3"
private const val TARGET_TILE_4: String = "tile4"
private const val TARGET_TILE_5: String = "tile5"
private const val TARGET_TILE_6: String = "tile6"
private const val TARGET_TEXTBOX_1: String = "textbox1"
private const val TARGET_TEXTBOX_2: String = "textbox2"
private const val TARGET_GROUP_DECOR: String = "decor"
private const val TARGET_GROUP_OUTLINES: String = "outlines"
private const val TARGET_GROUP_OVERLAY: String = "overlay"

private const val LEAF_FIXTURE: String = "leaf.svg"
private const val BOARD_FIXTURE: String = "board.svg"
private const val STEP_BOARD: String = "board"
private const val STEP_GROUPS: String = "groups"
private const val KEY_FIT: String = "fit"
private const val KIND_SLOT: String = "slot"
private const val KIND_ELEMENT_BOX: String = "element-box"
private const val KIND_FRAME: String = "frame"
private const val KIND_PAINT_INDEX: String = "paint-index"
private const val KIND_CLIP_CHAIN: String = "clip-chain"
private const val KEY_MISSING_ANCHORS: String = "missing-anchors"
private const val KEY_UNLIFTABLE_CLIPS: String = "unliftable-clips"
private const val MAP_BOX: String = "box"
private const val MAP_FRAME: String = "frame"
private const val NONE_LABEL: String = "none"
private const val UNKNOWN_LABEL: String = "unknown"
private const val SLOT_PREFIX: String = "slot:"
private const val BOX_PREFIX: String = " box="
private const val FRAME_PREFIX: String = " frame="
private const val TREE_SUFFIX: String = ".tree"

private val LEAF_TARGETS: List<String> = listOf(TARGET_LEAF, TARGET_MOVED, TARGET_SCALED, MISSING_TARGET)
private val BOARD_TARGETS: List<String> =
    listOf(
        TARGET_TILE_1,
        TARGET_TILE_2,
        TARGET_TILE_3,
        TARGET_TILE_4,
        TARGET_TILE_5,
        TARGET_TILE_6,
        TARGET_TEXTBOX_1,
        TARGET_TEXTBOX_2,
        MISSING_TARGET,
    )

// Group slots: the box is the children's geometry box, so the stroked `outlines` group excludes its stroke.
private val GROUP_TARGETS: List<String> = listOf(TARGET_GROUP_DECOR, TARGET_GROUP_OUTLINES, TARGET_GROUP_OVERLAY)

/** Replacement boxes, frames, paint order and spliced envelopes, with units on every geometric row. */
internal suspend fun slotsReplacementBox(
    fixture: File,
    trace: Trace,
) {
    spliceFixture(trace, TARGET_LEAF, parseFixture(fixture, LEAF_FIXTURE), Size(LEAF_CANVAS_WIDTH, LEAF_CANVAS_HEIGHT), LEAF_TARGETS)
    spliceFixture(
        trace,
        STEP_BOARD,
        parseFixture(fixture, BOARD_FIXTURE),
        Size(BOARD_CANVAS_WIDTH, BOARD_CANVAS_HEIGHT),
        BOARD_TARGETS,
    )
    spliceFixture(
        trace,
        STEP_GROUPS,
        parseFixture(fixture, BOARD_FIXTURE),
        Size(BOARD_CANVAS_WIDTH, BOARD_CANVAS_HEIGHT),
        GROUP_TARGETS,
    )
}

private fun spliceFixture(
    trace: Trace,
    step: String,
    doc: SvgDocument,
    canvas: Size,
    targets: List<String>,
) {
    val prepared = SvgPreparer().prepareSvgUnloaded(doc)
    val viewBox = prepared.viewBox ?: Rect(0f, 0f, canvas.width, canvas.height)
    val fit = viewBoxFit(viewBox, canvas, PreserveAspectRatio.DEFAULT)
    trace.add(step, KEY_FIT, CANVAS_PX, affineFloats(KEY_FIT, fit))
    val labels = LinkedHashMap<NodeId, String>()
    val splices =
        targets.mapIndexed { index, target ->
            val marker = NodeId.mint()
            labels[marker] = SLOT_PREFIX + target
            // A missing target gets a fresh id that is in no tree.
            val anchor = doc.getElementById(target)?.nodeId ?: NodeId.mint()
            SlotSplice(marker, SpliceAnchor.Replace(anchor), order = 0, declarationIndex = index, unclipped = false)
        }
    val spliced = prepared.canvasTree(fit).spliceSlots(splices, fit = fit)
    splices.forEach { splice ->
        val label = labels.getValue(splice.markerId)
        val box = spliced.elementBoxes[splice.markerId]
        val frame = spliced.frames[splice.markerId]
        trace.add(step, KIND_SLOT, label + BOX_PREFIX + (box != null) + FRAME_PREFIX + (frame != null))
        box?.let { rect -> trace.add(step, KIND_ELEMENT_BOX, "$label $TEMPLATE_UNITS", rectFloats(MAP_BOX, rect)) }
        frame?.let { affine -> trace.add(step, KIND_FRAME, "$label $TEMPLATE_UNITS", affineFloats(MAP_FRAME, affine)) }
        trace.add(step, KIND_PAINT_INDEX, "$label ${spliced.paintIndex[splice.markerId] ?: NONE_LABEL}")
        trace.add(step, KIND_CLIP_CHAIN, "$label ${spliced.clipChains[splice.markerId]?.size ?: 0}")
    }
    trace.add(step, KEY_MISSING_ANCHORS, spliced.missingAnchors.joinToString(",") { id -> labels[id] ?: UNKNOWN_LABEL })
    trace.add(step, KEY_UNLIFTABLE_CLIPS, spliced.unliftableClips.joinToString(",") { id -> labels[id] ?: UNKNOWN_LABEL })
    // Node rows: local bounds in each node's own space, abs CTM from canvas origin (canvas px).
    treeRows(trace, step + TREE_SUFFIX, doc, spliced.tree, labels)
}
