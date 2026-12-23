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
import androidx.compose.ui.unit.Density
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.compose.rememberVektorViewState
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument

// Compose layout microbenchmark for edit-bench: drives the public `Vektor { Slot(...) }` headlessly
// through ImageComposeScene. Each op is one state write plus one scene frame (recompose, layout, draw).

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
private const val CASE_MEMO_HIT: String = "compose-memo-hit"
private const val CASE_GEOMETRY_MOVE: String = "compose-geometry-move"
private const val CASE_RESPLICE: String = "compose-resplice"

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
    val movedAbove: MutableState<Boolean> = mutableStateOf(false)
}

private class ComposeCase(
    val name: String,
    val write: (SpreadInputs, Int) -> Unit,
)

/**
 * Times each compose case for [rounds] ops after [warmup] ops, on a synthetic spread: eight
 * rects with ids `s0`..`s7`, each replaced by an [SlotPlacement.Element] slot with explicit geometry.
 */
internal suspend fun runComposeCases(
    rounds: Int,
    warmup: Int,
    clock: MonotonicClock,
): List<ComposeCaseSamples> {
    val doc = VektorParser.parse(spreadSvg()).doc
    return composeCases().map { case -> ComposeCaseSamples(case.name, runComposeCase(case, doc, rounds, warmup, clock).sorted()) }
}

private fun composeCases(): List<ComposeCase> =
    listOf(
        ComposeCase(CASE_MEMO_HIT) { inputs, _ -> inputs.layoutTick.value += 1 },
        ComposeCase(CASE_GEOMETRY_MOVE) { inputs, frame ->
            val base = slotRect(MOVED_SLOT)
            val dx =
                if (frame % 2 == 0) {
                    SLOT_MOVE
                } else {
                    0f
                }
            inputs.movedBox.value = Rect(base.x + dx, base.y, base.width, base.height)
        },
        ComposeCase(CASE_RESPLICE) { inputs, frame -> inputs.movedAbove.value = frame % 2 == 0 },
    )

private fun runComposeCase(
    case: ComposeCase,
    doc: SvgDocument,
    rounds: Int,
    warmup: Int,
    clock: MonotonicClock,
): List<Double> {
    val inputs = SpreadInputs()
    var viewState: VektorViewState? = null
    val scene =
        ImageComposeScene(SCENE_WIDTH_PX, SCENE_HEIGHT_PX, Density(SCENE_DENSITY)) {
            val state = rememberVektorViewState()
            viewState = state
            Spread(doc, inputs, state)
        }
    var time = 0L
    try {
        scene.render(time).close()
        for (frame in 0 until warmup) {
            time += FRAME_NANOS
            frameOnce(scene, case, inputs, frame, time)
        }
        val placed = checkNotNull(viewState) { "Vektor was not composed" }
        checkNotNull(placed.slotBounds(MOVED_SLOT)) { "slot $MOVED_SLOT was not placed" }
        System.gc()
        val samples = ArrayList<Double>(rounds)
        for (frame in 0 until rounds) {
            time += FRAME_NANOS
            val start = clock.nanos()
            frameOnce(scene, case, inputs, frame, time)
            samples.add((clock.nanos() - start).toDouble())
        }
        return samples
    } finally {
        scene.close()
    }
}

private fun frameOnce(
    scene: ImageComposeScene,
    case: ComposeCase,
    inputs: SpreadInputs,
    frame: Int,
    time: Long,
) {
    case.write(inputs, frame)
    Snapshot.sendApplyNotifications()
    scene.render(time).close()
}

@Composable
private fun Spread(
    doc: SvgDocument,
    inputs: SpreadInputs,
    viewState: VektorViewState,
) {
    Vektor(document = doc, modifier = Modifier.fillMaxSize(), viewState = viewState) {
        for (index in 0 until SLOT_COUNT) {
            val placement: SlotPlacement =
                if (index == MOVED_SLOT && inputs.movedAbove.value) {
                    SlotPlacement.Above(anchorId(index))
                } else {
                    SlotPlacement.Element(anchorId(index))
                }
            Slot(
                key = index,
                placement = placement,
                geometry = { slotGeometry(inputs, index) },
            ) {
                Box(Modifier.fillMaxSize())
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

private fun slotRect(index: Int): Rect =
    Rect((index % SLOT_COLUMNS) * SLOT_STEP, (index / SLOT_COLUMNS) * SLOT_STEP, SLOT_SIDE, SLOT_SIDE)

private fun spreadSvg(): String =
    buildString {
        append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 $SPREAD_WIDTH $SPREAD_HEIGHT\">")
        for (index in 0 until SLOT_COUNT) {
            val rect = slotRect(index)
            append(
                "<rect id=\"${anchorId(index)}\" x=\"${rect.x}\" y=\"${rect.y}\" " +
                    "width=\"${rect.width}\" height=\"${rect.height}\" fill=\"#3366cc\"/>",
            )
        }
        append("</svg>")
    }
