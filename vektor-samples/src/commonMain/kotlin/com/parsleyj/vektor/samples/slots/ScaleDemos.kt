package com.parsleyj.vektor.samples.slots

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.parsleyj.vektor.core.geometry.Rect
import kotlinx.coroutines.flow.first
import androidx.compose.ui.geometry.Rect as ComposeRect

private const val SPREAD_PAGES: Int = 60
private const val NANOS_PER_MILLI: Long = 1_000_000L
private const val SCROLLER_BADGES: Int = 2
private const val BADGE_SIZE: Float = 10f
private const val BADGE_Y: Float = 90f
private const val BADGE_SPACING: Float = 14f
private val BadgeColor: Color = Color(0xFFE63946)

private val PARITY_MODES: List<String> = listOf("Slots", "Flat", "Diff")
private const val MODE_SLOTS: Int = 0
private const val MODE_FLAT: Int = 1
private const val MODE_DIFF: Int = 2
private const val BADGE_KEY_PREFIX: String = "badge"

/** The same spread drawn with slots and with the template's own fills, and the difference of the two. */
@Composable
internal fun ParityToggleDemo() {
    var mode by remember { mutableIntStateOf(MODE_SLOTS) }
    DemoColumn("Switch between Slots and Flat: nothing should change. Diff overlays them; it should be all black.") {
        ChoiceRow(PARITY_MODES, mode) { mode = it }
        Box(Modifier.spreadFrame().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            if (mode == MODE_FLAT) {
                Vektor(svg = REFERENCE_SPREAD_SVG, modifier = Modifier.fillMaxSize())
            } else {
                SlottedSpread()
            }
            if (mode == MODE_DIFF) {
                Vektor(svg = REFERENCE_SPREAD_SVG, modifier = Modifier.fillMaxSize().differenceBlend())
            }
        }
    }
}

@Composable
private fun SlottedSpread() {
    Vektor(svg = REFERENCE_SPREAD_SVG, modifier = Modifier.fillMaxSize()) {
        PhotoSlots { photo -> PhotoFill(photo.color) }
    }
}

private fun Modifier.differenceBlend(): Modifier =
    drawWithContent {
        drawIntoCanvas { canvas ->
            val bounds = ComposeRect(0f, 0f, size.width, size.height)
            canvas.saveLayer(bounds, Paint().apply { blendMode = BlendMode.Difference })
            drawContent()
            canvas.restore()
        }
    }

/** A pager of [SPREAD_PAGES] spreads with eight slots each: live slots and heap stay flat while paging. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpreadScrollerDemo() {
    val pagerState = rememberPagerState(pageCount = { SPREAD_PAGES })
    val liveSlots = remember { Counter() }
    var loadMillis by remember { mutableLongStateOf(0L) }
    var loadedPage by remember { mutableIntStateOf(0) }
    DemoColumn(
        "Flick through the spreads and back: 'live slots' stays at 8 (one page), heap does not climb, " +
            "and the load time of each page is shown.",
    ) {
        HorizontalPager(state = pagerState, modifier = Modifier.spreadFrame()) { page ->
            ScrollerPage(page, liveSlots) { millis ->
                loadMillis = millis
                loadedPage = page
            }
        }
        Hud {
            listOf(
                "page ${pagerState.currentPage + 1} of $SPREAD_PAGES | live slots ${liveSlots.value}",
                "last load: page ${loadedPage + 1} in $loadMillis ms",
            )
        }
    }
}

@Composable
private fun ScrollerPage(
    page: Int,
    liveSlots: Counter,
    onLoaded: (Long) -> Unit,
) {
    val viewState = rememberVektorViewState()
    LaunchedEffect(page) {
        val start = withFrameNanos { it }
        snapshotFlow { viewState.slotBounds(SPREAD_PHOTOS.first().id) }.first { bounds -> bounds != null }
        val end = withFrameNanos { it }
        onLoaded((end - start) / NANOS_PER_MILLI)
    }
    Vektor(svg = REFERENCE_SPREAD_SVG, modifier = Modifier.fillMaxSize(), viewState = viewState) {
        PhotoSlots { photo ->
            CountLive(liveSlots)
            PhotoFill(photo.color)
        }
        repeat(SCROLLER_BADGES) { index ->
            Slot(
                key = "$BADGE_KEY_PREFIX$index",
                placement = SlotPlacement.Top,
                geometry = { SlotGeometry(Rect(BADGE_SPACING * index + BADGE_SIZE, BADGE_Y, BADGE_SIZE, BADGE_SIZE)) },
            ) {
                CountLive(liveSlots)
                PhotoFill(BadgeColor)
            }
        }
    }
}
