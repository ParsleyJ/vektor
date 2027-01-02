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
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorSlotScope
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.compose.rememberVektorViewState
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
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
            val offsets = BOARD_TILES.map { mutableStateOf(value = Offset.Zero) }
            val recompositions = List(size = SLOT_COUNT) { Counter() }
            val draws = Counter()
            mainClock.autoAdvance = false
            setContent {
                viewState = rememberVektorViewState()
                Box(
                    modifier =
                        Modifier
                            .size(
                                width = CANVAS_WIDTH_DP.dp,
                                height = CANVAS_HEIGHT_DP.dp,
                            ).testTag(tag = BOARD_TAG),
                ) {
                    Vektor(
                        svg = REFERENCE_BOARD_SVG,
                        modifier = Modifier.fillMaxSize().countDraws(counter = draws),
                        viewState = viewState,
                    ) {
                        BoardSlots(
                            recompositions = recompositions,
                            live = remember { mutableIntStateOf(value = 0) },
                            geometryOf = { tile ->
                                offsets[
                                    BOARD_TILES.indexOf(
                                        element = tile,
                                    ),
                                ].value.let { tile.geometryAt(dx = it.x, dy = it.y) }
                            },
                            tileModifier = {
                                index,
                                tile,
                                ->
                                Modifier.dragging(
                                    index = index,
                                    tile = tile,
                                    viewState = viewState,
                                    offset = offsets[index],
                                )
                            },
                        )
                    }
                }
            }
            repeat(times = WARMUP_FRAMES) { mainClock.advanceTimeByFrame() }
            val pixelsPerUnit = assertNotNull(actual = viewState.templateToScreen).a
            val tile = BOARD_TILES.first()
            val start =
                Offset(
                    x = (tile.box.x + tile.box.width / 2) * pixelsPerUnit,
                    y =
                        (tile.box.y + tile.box.height / 2) * pixelsPerUnit,
                )
            val recomposedBefore = recompositions.map { it.value }
            val drawsBefore = draws.value

            onNodeWithTag(testTag = BOARD_TAG).performTouchInput { down(position = start) }
            onNodeWithTag(testTag = BOARD_TAG).performTouchInput { moveBy(delta = Offset(x = SLOP_PUSH_PX, y = 0f)) }
            mainClock.advanceTimeByFrame()
            repeat(times = DRAG_FRAMES) {
                onNodeWithTag(
                    testTag = BOARD_TAG,
                ).performTouchInput { moveBy(delta = Offset(x = DRAG_STEP_PX, y = 0f)) }
                mainClock.advanceTimeByFrame()
            }
            onNodeWithTag(testTag = BOARD_TAG).performTouchInput { up() }
            mainClock.advanceTimeByFrame()

            assertEquals(
                expected = drawsBefore,
                actual = draws.value,
                message = "template draws across $DRAG_FRAMES drag frames",
            )
            assertEquals(
                expected = recomposedBefore,
                actual =
                    recompositions.map {
                        it.value
                    },
                message = "slot content recompositions across the drag",
            )
            val moved =
                assertNotNull(actual = viewState.slotBounds(key = tile.id), message = "tile1 bounds").x - tile.box.x
            assertTrue(
                actual = moved >= DRAG_FRAMES * DRAG_STEP_PX / pixelsPerUnit / 2,
                message = "tile1 followed the pointer: moved $moved units",
            )
            pixels(
                tag = BOARD_TAG,
            ).assertAt(
                x = 12f * pixelsPerUnit,
                y = 26f * pixelsPerUnit,
                expected = BACKGROUND,
                what = "the vacated frame shows the background",
            )

            viewState.viewTransform = Affine.scale(sx = 2f, sy = 2f)
            mainClock.advanceTimeByFrame()
            assertTrue(
                actual = draws.value > drawsBefore,
                message = "a zoom change redraws the template, so the counter is live",
            )
        }

    /**
     * The eight slots of the board are composed and have a pose within two frames of mount;
     * wall time is left to the device benchmark. Image decode is not involved: the content is flat colour.
     */
    @Test
    fun load_proxy() =
        runComposeUiTest {
            lateinit var viewState: VektorViewState
            val live = mutableIntStateOf(value = 0)
            mainClock.autoAdvance = false
            var frames = 0
            setContent {
                viewState = rememberVektorViewState()
                Box(modifier = Modifier.size(width = CANVAS_WIDTH_DP.dp, height = CANVAS_HEIGHT_DP.dp)) {
                    Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.fillMaxSize(), viewState = viewState) {
                        BoardSlots(recompositions = List(size = SLOT_COUNT) { Counter() }, live = live)
                    }
                }
            }
            while (frames < LOAD_FRAMES && live.intValue < SLOT_COUNT) {
                mainClock.advanceTimeByFrame()
                frames++
            }
            assertEquals(expected = SLOT_COUNT, actual = live.intValue, message = "slots composed after $frames frames")
            for (key in SLOT_KEYS) {
                assertNotNull(
                    actual = viewState.slotBounds(key = key),
                    message = "pose of slot $key within $LOAD_FRAMES frames",
                )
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
            val live = mutableIntStateOf(value = 0)
            lateinit var pager: PagerState
            lateinit var scrollTo: (Int) -> Unit
            setContent {
                pager = rememberPagerState(pageCount = { BOARD_COUNT })
                val scope = rememberCoroutineScope()
                scrollTo = { board -> scope.launch { pager.scrollToPage(page = board) } }
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.size(width = CANVAS_WIDTH_DP.dp, height = CANVAS_HEIGHT_DP.dp),
                ) {
                    Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.fillMaxSize()) {
                        BoardSlots(recompositions = List(size = SLOT_COUNT) { Counter() }, live = live)
                    }
                }
            }
            waitForIdle()
            var peak = 0
            val endOfPass = mutableListOf<Int>()
            repeat(times = PASSES) {
                for (board in (1 until BOARD_COUNT) + (BOARD_COUNT - 2 downTo 0)) {
                    runOnUiThread { scrollTo(board) }
                    waitForIdle()
                    val visibleBoards =
                        pager.layoutInfo.visiblePagesInfo.size + pager.layoutInfo.beyondViewportPageCount
                    peak = max(a = peak, b = live.intValue)
                    assertTrue(
                        actual = live.intValue <= visibleBoards * SLOT_COUNT,
                        message = "live slot contents ${live.intValue} on board $board, bound ${visibleBoards * SLOT_COUNT}",
                    )
                }
                endOfPass += live.intValue
            }
            println(message = "slots memory proxy: peak $peak live slot contents, end of each pass $endOfPass")
            assertTrue(
                actual = endOfPass.last() <= endOfPass.first(),
                message = "live slot contents after pass 2 ($endOfPass) exceed pass 1",
            )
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
                        checkerGradientBitmap(width = element.pixelWidth, height = element.pixelHeight)
                }
            val flattened =
                PARITY_ELEMENTS.fold(initial = REFERENCE_BOARD_SVG) { svg, element ->
                    flatten(
                        svg = svg,
                        element = element,
                        pngBase64 = Base64.encode(source = encodePng(bitmap = bitmaps.getValue(key = element.id))),
                    )
                }
            setContent {
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(
                                    width = CANVAS_WIDTH_DP.dp,
                                    height = CANVAS_HEIGHT_DP.dp,
                                ).testTag(tag = "slotted")
                                .background(color = Color.White),
                    ) {
                        Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.fillMaxSize()) {
                            for (element in PARITY_ELEMENTS) {
                                Slot(key = element.id, placement = SlotPlacement.Element(id = element.id)) {
                                    BitmapFill(bitmap = bitmaps.getValue(key = element.id))
                                }
                            }
                        }
                    }
                    Box(
                        modifier =
                            Modifier
                                .size(
                                    width = CANVAS_WIDTH_DP.dp,
                                    height = CANVAS_HEIGHT_DP.dp,
                                ).testTag(tag = "flattened")
                                .background(color = Color.White),
                    ) {
                        Vektor(svg = flattened, modifier = Modifier.fillMaxSize())
                    }
                }
            }
            waitForIdle()
            assertParity(
                slotted = pixels(tag = "slotted"),
                reference = pixels(tag = "flattened"),
                what = "board with image slots against flattened images",
            )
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
private val BACKGROUND: Color = Color(color = 0xFFE4EBF0)
private val TEXT_BOX_IDS: List<String> = listOf("textbox1", "textbox2")

/**
 * The slot elements the parity test replaces: the six tiles and the two stroked text boxes. Each
 * gets a bitmap of its on-screen pixel size, so the slot's image and the flattened `<image>` are
 * both drawn 1:1. A text box's slot covers its geometry box, not its stroke, so it matches the
 * `<image>` over the same `x`/`y`/`width`/`height`.
 */
private val PARITY_ELEMENTS: List<ParityElement> =
    BOARD_TILES.map { ParityElement(id = it.id, bounds = it.box) } +
        listOf(
            ParityElement(id = TEXT_BOX_IDS[0], bounds = Rect(x = 52f, y = 52f, width = 30f, height = 36f)),
            ParityElement(id = TEXT_BOX_IDS[1], bounds = Rect(x = 120f, y = 52f, width = 30f, height = 36f)),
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
    pointerInput(key1 = tile.id, key2 = index) {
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
        val index = BOARD_TILES.indexOf(element = tile)
        CountRecompositions(counter = recompositions[index])
        CountLive(counter = live)
        TileFill(color = tile.color, modifier = tileModifier(index, tile))
    }
    TEXT_BOX_IDS.forEachIndexed { offset, id ->
        Slot(key = id, placement = SlotPlacement.Element(id = id)) {
            CountRecompositions(counter = recompositions[BOARD_TILES.size + offset])
            CountLive(counter = live)
            BasicText(text = id)
        }
    }
}

@Composable
private fun BitmapFill(bitmap: ImageBitmap) {
    Image(
        bitmap = bitmap,
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.FillBounds,
    )
}

/** A deterministic opaque [width] by [height] bitmap: a gradient with a darkened checker over it. */
private fun checkerGradientBitmap(
    width: Int,
    height: Int,
): ImageBitmap {
    val bitmap = ImageBitmap(width = width, height = height)
    val canvas = Canvas(image = bitmap)
    val paint = Paint()
    for (y in 0 until height) {
        for (x in 0 until width) {
            val shade =
                if ((x / CHECKER_CELL + y / CHECKER_CELL) % 2 == 0) {
                    1f
                } else {
                    DARK_CELL_SHADE
                }
            paint.color =
                Color(red = x / width.toFloat() * shade, green = y / height.toFloat() * shade, blue = 0.5f * shade)
            canvas.drawRect(left = x.toFloat(), top = y.toFloat(), right = x + 1f, bottom = y + 1f, paint = paint)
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
    val rect =
        Regex(pattern = """<rect id="${element.id}"[^>]*/>""").find(input = svg)?.value
            ?: error(message = "no rect with id ${element.id}")
    val box = element.bounds
    val clip = attribute(element = rect, name = "clip-path").orEmpty()
    val image =
        """<image id="${element.id}" x="${box.x}" y="${box.y}" width="${box.width}" height="${box.height}" $clip """ +
            """preserveAspectRatio="none" href="data:image/png;base64,$pngBase64"/>"""
    return svg.replace(oldValue = rect, newValue = image)
}

/** `name="value"` of [element], or null when it has no such attribute. */
private fun attribute(
    element: String,
    name: String,
): String? = Regex(pattern = """\s$name="[^"]*"""").find(input = element)?.value?.trim()

@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.pixels(tag: String): PixelMap = onNodeWithTag(testTag = tag).captureToImage().toPixelMap()

private fun PixelMap.assertAt(
    x: Float,
    y: Float,
    expected: Color,
    what: String,
) {
    val actual = this[x.toInt(), y.toInt()]
    assertTrue(
        actual = channelDelta(a = actual, b = expected) <= ASSERT_TOLERANCE,
        message = "$what at ($x, $y): expected $expected, got $actual",
    )
}

private fun channelDelta(
    a: Color,
    b: Color,
): Float =
    max(
        a = max(a = abs(x = a.red - b.red), b = abs(x = a.green - b.green)),
        b =
            max(
                a = abs(x = a.blue - b.blue),
                b =
                    abs(
                        x =
                            a.alpha - b.alpha,
                    ),
            ),
    )

private fun assertParity(
    slotted: PixelMap,
    reference: PixelMap,
    what: String,
) {
    assertTrue(
        actual = slotted.width == reference.width && slotted.height == reference.height,
        message = "$what: capture sizes differ",
    )
    var close = 0
    var worst = 0f
    for (y in 0 until slotted.height) {
        for (x in 0 until slotted.width) {
            val delta = channelDelta(a = slotted[x, y], b = reference[x, y])
            if (delta <= CLOSE_DELTA) {
                close++
            }
            worst = max(a = worst, b = delta)
        }
    }
    val total = slotted.width * slotted.height
    assertTrue(actual = close >= total * CLOSE_FRACTION, message = "$what: only $close of $total pixels within 3/255")
    assertTrue(actual = worst <= FAR_DELTA, message = "$what: worst channel delta ${worst * 255f}/255")
}
