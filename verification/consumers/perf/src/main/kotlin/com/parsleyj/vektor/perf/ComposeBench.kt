package com.parsleyj.vektor.perf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Density
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.compose.InputTargetTap
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import androidx.compose.ui.geometry.Rect as PixelRect

// Compose layout microbenchmark for edit-bench: drives the public `Vektor { Slot(...) }` headlessly
// through ImageComposeScene. Each op is one state write plus one scene frame. Every op lays the slots
// out and renders; only the re-splice case also recomposes and redraws the template.

/** Ops before the timed ones. The medians fall until about 10,000 ops and are flat from there to 120,000; the rest is margin. */
private const val COMPOSE_WARMUP_FRAMES: Int = 30_000
private const val SLOT_COUNT: Int = 8
private const val SLOT_COLUMNS: Int = 4
private const val SLOT_SIDE: Float = 40f
private const val SLOT_STEP: Float = 50f
private const val SLOT_MOVE: Float = 5f
private const val SPREAD_WIDTH: Float = 200f
private const val SPREAD_HEIGHT: Float = 100f
private const val SCENE_WIDTH_PX: Int = 400
private const val SCENE_HEIGHT_PX: Int = 200
private const val SCENE_DENSITY: Float = 1f
private const val FRAME_NANOS: Long = 16_666_667L
private const val MOVED_SLOT: Int = 0
private const val ANCHOR_ID_PREFIX: String = "s"
private const val TARGET_ID: String = "page"
private const val CASE_MEMO_HIT: String = "compose-memo-hit"
private const val CASE_GEOMETRY_MOVE: String = "compose-geometry-move"
private const val CASE_RESPLICE: String = "compose-resplice"

// The spread's markup: every rect sits in one group whose clip cuts the outer slots, so each slot has a hit shape.
private const val SPREAD_OPEN: String =
    "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 $SPREAD_WIDTH $SPREAD_HEIGHT\">" +
        "<clipPath id=\"trim\"><rect x=\"5\" y=\"5\" width=\"180\" height=\"80\"/></clipPath><g clip-path=\"url(#trim)\">"
private const val SPREAD_RECT: String = "<rect id=\"%s\" x=\"%s\" y=\"%s\" width=\"%s\" height=\"%s\" fill=\"#3366cc\"/>"
private const val SPREAD_CLOSE: String = "</g></svg>"

private val INPUT_TARGETS: Set<String> = setOf(TARGET_ID)
private val IGNORE_TAP: (InputTargetTap) -> Unit = {}

/** One compose case's ascending samples, in nanoseconds per op. */
internal class ComposeCaseSamples(
    internal val name: String,
    internal val sorted: List<Double>,
)

/** Observable inputs of the fixture; each case writes one of them per op. */
private class SpreadInputs {
    /** Read by every slot's geometry lambda; bumping it relayouts with equal inputs. */
    val layoutTick: MutableState<Int> = mutableIntStateOf(0)
    val movedBox: MutableState<Rect> = mutableStateOf(slotRect(MOVED_SLOT))
    val movedPlacement: MutableState<SlotPlacement> = mutableStateOf(SlotPlacement.Element(anchorId(MOVED_SLOT)))

    /** Where layout put the content of slot [MOVED_SLOT]; an output, never read by the fixture. */
    var movedContent: LayoutCoordinates? = null
}

/** One case: [write] changes an input before each frame, and [movesSlot] says whether that moves slot [MOVED_SLOT]. */
private class ComposeCase(
    val name: String,
    val movesSlot: Boolean,
    val write: (SpreadInputs, Int) -> Unit,
)

/**
 * Times each compose case for [rounds] ops after [COMPOSE_WARMUP_FRAMES] ops, on a synthetic spread: a page rect
 * that is an input target under eight rects with ids `s0`..`s7`, all in one clipped group. Each of the eight
 * is replaced by an [SlotPlacement.Element] slot with explicit geometry.
 */
internal suspend fun runComposeCases(
    rounds: Int,
    clock: MonotonicClock,
): List<ComposeCaseSamples> {
    val doc = VektorParser.parse(spreadSvg()).doc
    return composeCases().map { case -> ComposeCaseSamples(case.name, runComposeCase(case, doc, rounds, clock).sorted()) }
}

private fun composeCases(): List<ComposeCase> =
    listOf(
        ComposeCase(CASE_MEMO_HIT, movesSlot = false) { inputs, _ -> inputs.layoutTick.value += 1 },
        ComposeCase(CASE_GEOMETRY_MOVE, movesSlot = true) { inputs, frame ->
            val base = slotRect(MOVED_SLOT)
            val dx =
                if (frame % 2 == 0) {
                    SLOT_MOVE
                } else {
                    0f
                }
            inputs.movedBox.value = Rect(base.x + dx, base.y, base.width, base.height)
        },
        // Below and Above keep the anchor painted, so both frames of the pair splice and draw the same nodes.
        ComposeCase(CASE_RESPLICE, movesSlot = false) { inputs, frame ->
            inputs.movedPlacement.value =
                if (frame % 2 == 0) {
                    SlotPlacement.Above(anchorId(MOVED_SLOT))
                } else {
                    SlotPlacement.Below(anchorId(MOVED_SLOT))
                }
        },
    )

private fun runComposeCase(
    case: ComposeCase,
    doc: SvgDocument,
    rounds: Int,
    clock: MonotonicClock,
): List<Double> {
    val inputs = SpreadInputs()
    val scene =
        ImageComposeScene(SCENE_WIDTH_PX, SCENE_HEIGHT_PX, Density(SCENE_DENSITY)) {
            Spread(doc, inputs)
        }
    try {
        scene.render(0L).close()
        for (frame in 0 until COMPOSE_WARMUP_FRAMES) {
            frameOnce(scene, case, inputs, frame)
        }
        System.gc()
        val samples = ArrayList<Double>(rounds)
        val end = COMPOSE_WARMUP_FRAMES + rounds
        for (frame in COMPOSE_WARMUP_FRAMES until end) {
            val start = clock.nanos()
            frameOnce(scene, case, inputs, frame)
            samples.add((clock.nanos() - start).toDouble())
        }
        val before = movedSlotBounds(inputs)
        frameOnce(scene, case, inputs, end)
        val after = movedSlotBounds(inputs)
        check((before != after) == case.movesSlot) { "${case.name}: slot $MOVED_SLOT went from $before to $after" }
        return samples
    } finally {
        scene.close()
    }
}

/** The pixels slot [MOVED_SLOT] was laid out at. Not `slotBounds`, which reads the geometry again and so moves without a layout. */
private fun movedSlotBounds(inputs: SpreadInputs): PixelRect =
    checkNotNull(inputs.movedContent) { "slot $MOVED_SLOT was not placed" }.boundsInRoot()

private fun frameOnce(
    scene: ImageComposeScene,
    case: ComposeCase,
    inputs: SpreadInputs,
    frame: Int,
) {
    case.write(inputs, frame)
    Snapshot.sendApplyNotifications()
    scene.render((frame + 1) * FRAME_NANOS).close()
}

@Composable
private fun Spread(
    doc: SvgDocument,
    inputs: SpreadInputs,
) {
    Vektor(document = doc, modifier = Modifier.fillMaxSize(), inputTargets = INPUT_TARGETS, onInputTarget = IGNORE_TAP) {
        for (index in 0 until SLOT_COUNT) {
            val placement: SlotPlacement =
                if (index == MOVED_SLOT) {
                    inputs.movedPlacement.value
                } else {
                    SlotPlacement.Element(anchorId(index))
                }
            val reporting: Modifier =
                if (index == MOVED_SLOT) {
                    Modifier.onPlaced { coordinates -> inputs.movedContent = coordinates }
                } else {
                    Modifier
                }
            Slot(
                key = index,
                placement = placement,
                geometry = { slotGeometry(inputs, index) },
            ) {
                Box(reporting.fillMaxSize())
            }
        }
    }
}

private fun slotGeometry(
    inputs: SpreadInputs,
    index: Int,
): SlotGeometry {
    inputs.layoutTick.value
    val box =
        if (index == MOVED_SLOT) {
            inputs.movedBox.value
        } else {
            slotRect(index)
        }
    return SlotGeometry(box)
}

private fun anchorId(index: Int): String = ANCHOR_ID_PREFIX + index

private fun slotRect(index: Int): Rect = Rect((index % SLOT_COLUMNS) * SLOT_STEP, (index / SLOT_COLUMNS) * SLOT_STEP, SLOT_SIDE, SLOT_SIDE)

private fun spreadSvg(): String =
    buildString {
        append(SPREAD_OPEN)
        append(rectMarkup(TARGET_ID, Rect(0f, 0f, SPREAD_WIDTH, SPREAD_HEIGHT)))
        for (index in 0 until SLOT_COUNT) {
            append(rectMarkup(anchorId(index), slotRect(index)))
        }
        append(SPREAD_CLOSE)
    }

private fun rectMarkup(
    id: String,
    box: Rect,
): String = SPREAD_RECT.format(id, box.x, box.y, box.width, box.height)
