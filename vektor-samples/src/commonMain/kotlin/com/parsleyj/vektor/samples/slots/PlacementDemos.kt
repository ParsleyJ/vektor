package com.parsleyj.vektor.samples.slots

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberVektorViewState
import com.parsleyj.vektor.core.geometry.Rect

private const val STICKER_X: Float = 90f
private const val STICKER_Y: Float = 76f
private const val STICKER_SIZE: Float = 22f
private const val STICKER_CORNER_DP: Int = 6
private val StickerColor: Color = Color(0xFFFF00AA)

private const val CARD_SIZE: Float = 34f
private const val CARD_A_X: Float = 112f
private const val CARD_A_Y: Float = 52f
private const val CARD_B_X: Float = 130f
private const val CARD_B_Y: Float = 62f
private const val CARD_TOP_ORDER: Int = 1
private const val CARD_BOTTOM_ORDER: Int = 0
private const val LOG_LINES: Int = 6
private val CardAColor: Color = Color(0xCC1E88E5)
private val CardBColor: Color = Color(0xCCE53935)

/** A sticker's placement choice: its chip [label] and where it goes in the template's paint order. */
private class StickerChoice(
    val label: String,
    val placement: SlotPlacement,
)

private val STICKER_CHOICES: List<StickerChoice> =
    listOf(
        StickerChoice("Top", SlotPlacement.Top),
        StickerChoice("Below overlay", SlotPlacement.Below(OVERLAY_GROUP_ID)),
        StickerChoice("Above bg", SlotPlacement.Above(PAPER_ID)),
        StickerChoice("Top of decor", SlotPlacement.TopOfGroup(DECOR_GROUP_ID)),
    )

/** A runtime slot with no template element: it is dragged, and its placement is switched live. */
@Composable
internal fun RuntimeStickerDemo() {
    var choice by remember { mutableIntStateOf(0) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val viewState = rememberVektorViewState()
    DemoColumn(
        "Drag the pink sticker over the red badge and the spine, then pick a chip: " +
            "it moves above or below the template layers (below the badge, below the spine, below the ruled line).",
    ) {
        ChoiceRow(STICKER_CHOICES.map { it.label }, choice) { choice = it }
        Vektor(svg = REFERENCE_SPREAD_SVG, modifier = Modifier.spreadFrame(), viewState = viewState) {
            Slot(
                key = "sticker",
                placement = STICKER_CHOICES[choice].placement,
                geometry = { SlotGeometry(Rect(STICKER_X + offset.x, STICKER_Y + offset.y, STICKER_SIZE, STICKER_SIZE)) },
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(StickerColor, RoundedCornerShape(STICKER_CORNER_DP.dp))
                        .pointerInput(viewState) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                val pixelsPerUnit = viewState.templateToScreen?.a ?: 1f
                                offset += drag / pixelsPerUnit
                            }
                        },
                )
            }
        }
    }
}

/** Two overlapping slots whose order is swapped by changing only their `order`. */
@Composable
internal fun ReorderDemo() {
    var swapped by remember { mutableStateOf(value = false) }
    val reloads = remember { Counter() }
    remember(REFERENCE_SPREAD_SVG) { reloads.value++ }
    DemoColumn("Press Swap: the blue and red cards trade places in the stack, and 'template loads' stays at 1.") {
        Button(onClick = { swapped = !swapped }) { Text("Swap") }
        Vektor(svg = REFERENCE_SPREAD_SVG, modifier = Modifier.spreadFrame()) {
            Slot(
                key = "a",
                placement = SlotPlacement.Top,
                geometry = { SlotGeometry(Rect(CARD_A_X, CARD_A_Y, CARD_SIZE, CARD_SIZE)) },
                order = orderOf(top = swapped),
            ) {
                Box(Modifier.fillMaxSize().background(CardAColor), contentAlignment = Alignment.Center) { Text("A") }
            }
            Slot(
                key = "b",
                placement = SlotPlacement.Top,
                geometry = { SlotGeometry(Rect(CARD_B_X, CARD_B_Y, CARD_SIZE, CARD_SIZE)) },
                order = orderOf(top = !swapped),
            ) {
                Box(Modifier.fillMaxSize().background(CardBColor), contentAlignment = Alignment.Center) { Text("B") }
            }
        }
        Text("template loads: ${reloads.value}")
    }
}

/** Overlapping slots and an input target: who gets each tap is logged. */
@Composable
internal fun OverlapInputDemo() {
    var topConsumes by remember { mutableStateOf(value = true) }
    val log = remember { mutableStateListOf<String>() }
    DemoColumn(
        "Tap the red card, the blue-only part, then the grey placeholder: the log names who got it. " +
            "With the switch off the red card only watches, so the tap falls through to the blue card.",
    ) {
        LabeledSwitch("Red card (top) consumes taps", topConsumes) { topConsumes = it }
        Vektor(
            svg = REFERENCE_SPREAD_SVG,
            modifier = Modifier.spreadFrame(),
            inputTargets = setOf(PLACEHOLDER_ID),
            onInputTarget = { tap -> log.record("input target ${tap.id}") },
        ) {
            Slot(
                key = "blue",
                placement = SlotPlacement.Top,
                geometry = { SlotGeometry(Rect(CARD_A_X, CARD_A_Y, CARD_SIZE, CARD_SIZE)) },
            ) {
                Box(Modifier.fillMaxSize().background(CardAColor).clickable { log.record("blue card tapped") })
            }
            Slot(
                key = "red",
                placement = SlotPlacement.Top,
                geometry = { SlotGeometry(Rect(CARD_B_X, CARD_B_Y, CARD_SIZE, CARD_SIZE)) },
            ) {
                val behaviour =
                    if (topConsumes) {
                        Modifier.clickable { log.record("red card tapped") }
                    } else {
                        Modifier.pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                log.record("red card saw the press, did not consume")
                            }
                        }
                    }
                Box(Modifier.fillMaxSize().background(CardBColor).then(behaviour))
            }
        }
        Text(log.joinToString("\n").ifEmpty { "(no taps yet)" })
    }
}

private fun orderOf(top: Boolean): Int {
    if (top) {
        return CARD_TOP_ORDER
    }
    return CARD_BOTTOM_ORDER
}

private fun MutableList<String>.record(line: String) {
    add(line)
    while (size > LOG_LINES) {
        removeAt(0)
    }
}
