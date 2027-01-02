package com.parsleyj.vektor.samples.slots

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberVektorViewState
import com.parsleyj.vektor.document.geometry.Rect
import kotlinx.coroutines.flow.first
import androidx.compose.ui.geometry.Rect as ComposeRect

private const val BOARD_COUNT: Int = 60
private const val NANOS_PER_MILLI: Long = 1_000_000L
private const val SCROLLER_BADGES: Int = 2
private const val BADGE_SIZE: Float = 10f
private const val BADGE_Y: Float = 90f
private const val BADGE_SPACING: Float = 14f
private val BadgeColor: Color = Color(color = 0xFFE63946)

private val PARITY_MODES: List<String> = listOf("Slots", "Flat", "Diff")
private const val MODE_SLOTS: Int = 0
private const val MODE_FLAT: Int = 1
private const val MODE_DIFF: Int = 2
private const val BADGE_KEY_PREFIX: String = "badge"

/** The same board drawn with slots and with the template's own fills, and the difference of the two. */
@Composable
internal fun ParityToggleDemo() {
    var mode by remember { mutableIntStateOf(value = MODE_SLOTS) }
    DemoColumn(
        caption = "Switch between Slots and Flat: nothing should change. Diff overlays them; it should be all black.",
    ) {
        ChoiceRow(options = PARITY_MODES, selected = mode) { mode = it }
        Box(modifier = Modifier.boardFrame().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            if (mode == MODE_FLAT) {
                Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.fillMaxSize())
            } else {
                SlottedBoard()
            }
            if (mode == MODE_DIFF) {
                Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.fillMaxSize().differenceBlend())
            }
        }
    }
}

@Composable
private fun SlottedBoard() {
    Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.fillMaxSize()) {
        TileSlots { tile -> TileFill(color = tile.color) }
    }
}

private fun Modifier.differenceBlend(): Modifier =
    drawWithContent {
        drawIntoCanvas { canvas ->
            val bounds = ComposeRect(left = 0f, top = 0f, right = size.width, bottom = size.height)
            canvas.saveLayer(bounds = bounds, paint = Paint().apply { blendMode = BlendMode.Difference })
            drawContent()
            canvas.restore()
        }
    }

/**
 * A pager of [BOARD_COUNT] boards with eight slots each. The visible and prepared boards can both be composed:
 * live slots read 8 or 16 at rest without climbing, and heap stays flat where the platform reports it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BoardScrollerDemo() {
    val pagerState = rememberPagerState(pageCount = { BOARD_COUNT })
    val liveSlots = remember { mutableIntStateOf(value = 0) }
    var loadMillis by remember { mutableLongStateOf(value = 0L) }
    var loadedBoard by remember { mutableIntStateOf(value = 0) }
    DemoColumn(
        caption =
            "Flick through the boards and back: each has 8 slots, and the visible and prepared boards can both " +
                "be composed. 'live slots' reads 8 or 16 at rest without climbing; heap stays flat where reported " +
                "(not on iOS). Each board's load time is shown.",
    ) {
        HorizontalPager(state = pagerState, modifier = Modifier.boardFrame()) { board ->
            ScrollerBoard(board = board, liveSlots = liveSlots) { millis ->
                loadMillis = millis
                loadedBoard = board
            }
        }
        Hud {
            listOf(
                "board ${pagerState.currentPage + 1} of $BOARD_COUNT | live slots ${liveSlots.intValue}",
                "last load: board ${loadedBoard + 1} in $loadMillis ms",
            )
        }
    }
}

@Composable
private fun ScrollerBoard(
    board: Int,
    liveSlots: MutableIntState,
    onLoaded: (Long) -> Unit,
) {
    val viewState = rememberVektorViewState()
    LaunchedEffect(key1 = board) {
        val start = withFrameNanos { it }
        snapshotFlow { viewState.slotBounds(key = BOARD_TILES.first().id) }.first { bounds -> bounds != null }
        val end = withFrameNanos { it }
        onLoaded((end - start) / NANOS_PER_MILLI)
    }
    Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.fillMaxSize(), viewState = viewState) {
        TileSlots { tile ->
            CountLive(counter = liveSlots)
            TileFill(color = tile.color)
        }
        repeat(times = SCROLLER_BADGES) { index ->
            Slot(
                key = "$BADGE_KEY_PREFIX$index",
                placement = SlotPlacement.Top,
                geometry = {
                    SlotGeometry(
                        box =
                            Rect(
                                x = BADGE_SPACING * index + BADGE_SIZE,
                                y = BADGE_Y,
                                width = BADGE_SIZE,
                                height = BADGE_SIZE,
                            ),
                    )
                },
            ) {
                CountLive(counter = liveSlots)
                TileFill(color = BadgeColor)
            }
        }
    }
}
