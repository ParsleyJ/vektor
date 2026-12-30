package com.parsleyj.vektor.samples.composition

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.ImageFormat
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorSlotScope
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.compose.rememberVektorViewState
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.encode
import com.parsleyj.vektor.samples.slots.BOARD_TILES
import com.parsleyj.vektor.samples.slots.BoardTile
import com.parsleyj.vektor.samples.slots.CountLive
import com.parsleyj.vektor.samples.slots.CountRecompositions
import com.parsleyj.vektor.samples.slots.Counter
import com.parsleyj.vektor.samples.slots.REFERENCE_BOARD_SVG
import com.parsleyj.vektor.samples.slots.TileFill
import com.parsleyj.vektor.samples.slots.TileSlots
import kotlinx.coroutines.launch
import kotlin.io.encoding.Base64
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The reference board (six tile slots, two text slots, decor above and below) under the performance and parity requirements. */
@OptIn(ExperimentalTestApi::class)
class SlotsReferenceBoardTest {
    /**
     * Over 120 drag frames on one tile, the template is not drawn again, no slot content
     * recomposes (the dragged one included), and the tile follows the pointer. A zoom change at the
     * end proves the draw counter does count template draws.
     */
    @Test
    fun drag_proxy() =
        runComposeUiTest {
            lateinit var viewState: VektorViewState
            val offsets = BOARD_TILES.map { mutableStateOf(Offset.Zero) }
            val recompositions = List(SLOT_COUNT) { Counter() }
            val draws = Counter()
            mainClock.autoAdvance = false
            setContent {
                viewState = rememberVektorViewState()
                Box(Modifier.size(CANVAS_WIDTH_DP.dp, CANVAS_HEIGHT_DP.dp).testTag(BOARD_TAG)) {
                    Vektor(
                        svg = REFERENCE_BOARD_SVG,
                        modifier = Modifier.fillMaxSize().countDraws(draws),
                        viewState = viewState,
                    ) {
                        BoardSlots(
                            recompositions = recompositions,
                            live = remember { mutableIntStateOf(0) },
                            geometryOf = { tile -> offsets[BOARD_TILES.indexOf(tile)].value.let { tile.geometryAt(it.x, it.y) } },
                            tileModifier = { index, tile -> Modifier.dragging(index, tile, viewState, offsets[index]) },
                        )
                    }
                }
            }
            repeat(WARMUP_FRAMES) { mainClock.advanceTimeByFrame() }
            val pixelsPerUnit = assertNotNull(viewState.templateToScreen).a
            val tile = BOARD_TILES.first()
            val start = Offset((tile.box.x + tile.box.width / 2) * pixelsPerUnit, (tile.box.y + tile.box.height / 2) * pixelsPerUnit)
            val recomposedBefore = recompositions.map { it.value }
            val drawsBefore = draws.value

            onNodeWithTag(BOARD_TAG).performTouchInput { down(start) }
            onNodeWithTag(BOARD_TAG).performTouchInput { moveBy(Offset(SLOP_PUSH_PX, 0f)) }
            mainClock.advanceTimeByFrame()
            repeat(DRAG_FRAMES) {
                onNodeWithTag(BOARD_TAG).performTouchInput { moveBy(Offset(DRAG_STEP_PX, 0f)) }
                mainClock.advanceTimeByFrame()
            }
            onNodeWithTag(BOARD_TAG).performTouchInput { up() }
            mainClock.advanceTimeByFrame()

            assertEquals(drawsBefore, draws.value, "template draws across $DRAG_FRAMES drag frames")
            assertEquals(recomposedBefore, recompositions.map { it.value }, "slot content recompositions across the drag")
            val moved = assertNotNull(viewState.slotBounds(tile.id), "tile1 bounds").x - tile.box.x
            assertTrue(moved >= DRAG_FRAMES * DRAG_STEP_PX / pixelsPerUnit / 2, "tile1 followed the pointer: moved $moved units")
            pixels(BOARD_TAG).assertAt(12f * pixelsPerUnit, 26f * pixelsPerUnit, BACKGROUND, "the vacated frame shows the background")

            viewState.viewTransform = Affine.scale(2f, 2f)
            mainClock.advanceTimeByFrame()
            assertTrue(draws.value > drawsBefore, "a zoom change redraws the template, so the counter is live")
        }

    /**
     * The eight slots of the board are composed and have a pose within two frames of mount;
     * wall time is left to the device benchmark. Image decode is not involved: the content is flat colour.
     */
    @Test
    fun load_proxy() =
        runComposeUiTest {
            lateinit var viewState: VektorViewState
            val live = mutableIntStateOf(0)
            mainClock.autoAdvance = false
            var frames = 0
            setContent {
                viewState = rememberVektorViewState()
                Box(Modifier.size(CANVAS_WIDTH_DP.dp, CANVAS_HEIGHT_DP.dp)) {
                    Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.fillMaxSize(), viewState = viewState) {
                        BoardSlots(recompositions = List(SLOT_COUNT) { Counter() }, live = live)
                    }
                }
            }
            while (frames < LOAD_FRAMES && live.intValue < SLOT_COUNT) {
                mainClock.advanceTimeByFrame()
                frames++
            }
            assertEquals(SLOT_COUNT, live.intValue, "slots composed after $frames frames")
            for (key in SLOT_KEYS) {
                assertNotNull(viewState.slotBounds(key), "pose of slot $key within $LOAD_FRAMES frames")
            }
        }

    /**
     * A pager over 60 boards is scrolled there and back twice. After each step the
     * live slot contents number at most (visible + beyond-bounds boards) x 8, and the second pass
     * ends no higher than the first.
     */
    @Test
    fun memory_proxy() =
        runComposeUiTest {
            val live = mutableIntStateOf(0)
            lateinit var pager: PagerState
            lateinit var scrollTo: (Int) -> Unit
            setContent {
                pager = rememberPagerState(pageCount = { BOARD_COUNT })
                val scope = rememberCoroutineScope()
                scrollTo = { board -> scope.launch { pager.scrollToPage(board) } }
                HorizontalPager(state = pager, modifier = Modifier.size(CANVAS_WIDTH_DP.dp, CANVAS_HEIGHT_DP.dp)) {
                    Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.fillMaxSize()) {
                        BoardSlots(recompositions = List(SLOT_COUNT) { Counter() }, live = live)
                    }
                }
            }
            waitForIdle()
            var peak = 0
            val endOfPass = mutableListOf<Int>()
            repeat(PASSES) {
                for (board in (1 until BOARD_COUNT) + (BOARD_COUNT - 2 downTo 0)) {
                    runOnUiThread { scrollTo(board) }
                    waitForIdle()
                    val visibleBoards = pager.layoutInfo.visiblePagesInfo.size + pager.layoutInfo.beyondViewportPageCount
                    peak = max(peak, live.intValue)
                    assertTrue(
                        live.intValue <= visibleBoards * SLOT_COUNT,
                        "live slot contents ${live.intValue} on board $board, bound ${visibleBoards * SLOT_COUNT}",
                    )
                }
                endOfPass += live.intValue
            }
            println("slots memory proxy: peak $peak live slot contents, end of each pass $endOfPass")
            assertTrue(endOfPass.last() <= endOfPass.first(), "live slot contents after pass 2 ($endOfPass) exceed pass 1")
        }

    /**
     * The board with every slot element drawn by `Image(bitmap)` slots matches the same
     * template with those elements flattened to `<image>` of the same bitmap: max channel delta
     * 3/255 on at least 99.5 % of pixels, 32/255 on the rest.
     */
    @Test
    fun parity_slots_vs_flattened() =
        runComposeUiTest {
            val bitmaps =
                PARITY_ELEMENTS.associate { element ->
                    element.id to
                        checkerGradientBitmap(element.pixelWidth, element.pixelHeight)
                }
            val flattened =
                PARITY_ELEMENTS.fold(REFERENCE_BOARD_SVG) { svg, element ->
                    flatten(svg, element, Base64.encode(bitmaps.getValue(element.id).encode(ImageFormat.PNG)))
                }
            setContent {
                Row {
                    Box(Modifier.size(CANVAS_WIDTH_DP.dp, CANVAS_HEIGHT_DP.dp).testTag("slotted").background(Color.White)) {
                        Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.fillMaxSize()) {
                            for (element in PARITY_ELEMENTS) {
                                Slot(element.id, SlotPlacement.Element(element.id)) { BitmapFill(bitmaps.getValue(element.id)) }
                            }
                        }
                    }
                    Box(Modifier.size(CANVAS_WIDTH_DP.dp, CANVAS_HEIGHT_DP.dp).testTag("flattened").background(Color.White)) {
                        Vektor(svg = flattened, modifier = Modifier.fillMaxSize())
                    }
                }
            }
            waitForIdle()
            assertParity(pixels("slotted"), pixels("flattened"), "board with image slots against flattened images")
        }
}

private const val BOARD_TAG: String = "board"
private const val CANVAS_WIDTH_DP: Int = 400
private const val CANVAS_HEIGHT_DP: Int = 200
private const val SLOT_COUNT: Int = 8
private const val BOARD_WIDTH_UNITS: Int = 200
private const val PIXELS_PER_UNIT: Int = CANVAS_WIDTH_DP / BOARD_WIDTH_UNITS
private const val WARMUP_FRAMES: Int = 5
private const val DRAG_FRAMES: Int = 120
private const val DRAG_STEP_PX: Float = 0.5f
private const val SLOP_PUSH_PX: Float = 40f
private const val LOAD_FRAMES: Int = 2
private const val BOARD_COUNT: Int = 60
private const val PASSES: Int = 2
private const val CHECKER_CELL: Int = 8
private const val DARK_CELL_SHADE: Float = 0.6f
private const val CLOSE_DELTA: Float = 3f / 255f
private const val FAR_DELTA: Float = 32f / 255f
private const val CLOSE_FRACTION: Float = 0.995f
private const val ASSERT_TOLERANCE: Float = 3f / 255f
private val BACKGROUND: Color = Color(0xFFE4EBF0)
private val TEXT_BOX_IDS: List<String> = listOf("textbox1", "textbox2")

/**
 * The slot elements the parity test replaces: the six tiles and the two stroked text boxes. Each
 * gets a bitmap of its on-screen pixel size, so the slot's image and the flattened `<image>` are
 * both drawn 1:1. A text box's slot covers its geometry box, not its stroke, so it matches the
 * `<image>` over the same `x`/`y`/`width`/`height`.
 */
private val PARITY_ELEMENTS: List<ParityElement> =
    BOARD_TILES.map { ParityElement(it.id, it.box) } +
        listOf(
            ParityElement(TEXT_BOX_IDS[0], Rect(52f, 52f, 30f, 36f)),
            ParityElement(TEXT_BOX_IDS[1], Rect(120f, 52f, 30f, 36f)),
        )

private class ParityElement(
    val id: String,
    val bounds: Rect,
) {
    val pixelWidth: Int = (bounds.width * PIXELS_PER_UNIT).roundToInt()
    val pixelHeight: Int = (bounds.height * PIXELS_PER_UNIT).roundToInt()
}

private val SLOT_KEYS: List<String> = BOARD_TILES.map { it.id } + TEXT_BOX_IDS

/** Counts the draws of the node this modifier is on in [counter]. */
private fun Modifier.countDraws(counter: Counter): Modifier =
    drawWithContent {
        counter.value++
        drawContent()
    }

/** One-finger drag that adds the pointer movement, in template units, to [offset]. */
private fun Modifier.dragging(
    index: Int,
    tile: BoardTile,
    viewState: VektorViewState,
    offset: androidx.compose.runtime.MutableState<Offset>,
): Modifier =
    pointerInput(tile.id, index) {
        detectDragGestures { change, drag ->
            change.consume()
            offset.value += drag / (viewState.templateToScreen?.a ?: 1f)
        }
    }

/**
 * The six tile slots and the two text-box slots of the board. Each content counts its
 * recompositions in [recompositions] (tiles first, then text boxes) and its presence in [live].
 */
@Composable
private fun VektorSlotScope.BoardSlots(
    recompositions: List<Counter>,
    live: MutableIntState,
    geometryOf: (BoardTile) -> SlotGeometry? = { null },
    tileModifier: (Int, BoardTile) -> Modifier = { _, _ -> Modifier },
) {
    TileSlots(geometryOf = geometryOf) { tile ->
        val index = BOARD_TILES.indexOf(tile)
        CountRecompositions(recompositions[index])
        CountLive(live)
        TileFill(tile.color, tileModifier(index, tile))
    }
    TEXT_BOX_IDS.forEachIndexed { offset, id ->
        Slot(key = id, placement = SlotPlacement.Element(id)) {
            CountRecompositions(recompositions[BOARD_TILES.size + offset])
            CountLive(live)
            BasicText(id)
        }
    }
}

@Composable
private fun BitmapFill(bitmap: ImageBitmap) {
    Image(bitmap, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
}

/** A deterministic opaque [width] by [height] bitmap: a gradient with a darkened checker over it. */
private fun checkerGradientBitmap(
    width: Int,
    height: Int,
): ImageBitmap {
    val bitmap = ImageBitmap(width, height)
    val canvas = Canvas(bitmap)
    val paint = Paint()
    for (y in 0 until height) {
        for (x in 0 until width) {
            val shade =
                if ((x / CHECKER_CELL + y / CHECKER_CELL) % 2 == 0) {
                    1f
                } else {
                    DARK_CELL_SHADE
                }
            paint.color = Color(x / width.toFloat() * shade, y / height.toFloat() * shade, 0.5f * shade)
            canvas.drawRect(x.toFloat(), y.toFloat(), x + 1f, y + 1f, paint)
        }
    }
    return bitmap
}

/** [svg] with the `<rect>` of [element] replaced by an `<image>` of the PNG [pngBase64] over the element's bounds, in the same clip. */
private fun flatten(
    svg: String,
    element: ParityElement,
    pngBase64: String,
): String {
    val rect = Regex("""<rect id="${element.id}"[^>]*/>""").find(svg)?.value ?: error("no rect with id ${element.id}")
    val box = element.bounds
    val clip = attribute(rect, "clip-path").orEmpty()
    val image =
        """<image id="${element.id}" x="${box.x}" y="${box.y}" width="${box.width}" height="${box.height}" $clip """ +
            """preserveAspectRatio="none" href="data:image/png;base64,$pngBase64"/>"""
    return svg.replace(rect, image)
}

/** `name="value"` of [element], or null when it has no such attribute. */
private fun attribute(
    element: String,
    name: String,
): String? = Regex("""\s$name="[^"]*"""").find(element)?.value?.trim()

@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.pixels(tag: String): PixelMap = onNodeWithTag(tag).captureToImage().toPixelMap()

private fun PixelMap.assertAt(
    x: Float,
    y: Float,
    expected: Color,
    what: String,
) {
    val actual = this[x.toInt(), y.toInt()]
    assertTrue(channelDelta(actual, expected) <= ASSERT_TOLERANCE, "$what at ($x, $y): expected $expected, got $actual")
}

private fun channelDelta(
    a: Color,
    b: Color,
): Float = max(max(abs(a.red - b.red), abs(a.green - b.green)), max(abs(a.blue - b.blue), abs(a.alpha - b.alpha)))

private fun assertParity(
    slotted: PixelMap,
    reference: PixelMap,
    what: String,
) {
    assertTrue(slotted.width == reference.width && slotted.height == reference.height, "$what: capture sizes differ")
    var close = 0
    var worst = 0f
    for (y in 0 until slotted.height) {
        for (x in 0 until slotted.width) {
            val delta = channelDelta(slotted[x, y], reference[x, y])
            if (delta <= CLOSE_DELTA) {
                close++
            }
            worst = max(worst, delta)
        }
    }
    val total = slotted.width * slotted.height
    assertTrue(close >= total * CLOSE_FRACTION, "$what: only $close of $total pixels within 3/255")
    assertTrue(worst <= FAR_DELTA, "$what: worst channel delta ${worst * 255f}/255")
}
