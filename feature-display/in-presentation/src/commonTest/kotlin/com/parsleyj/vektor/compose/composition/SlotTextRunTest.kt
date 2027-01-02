package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A slot replacing a real `<text>` run, in each layout the renderer has: horizontal, vertical,
 * on a path, right to left, and in a family nobody resolves. Checked against the slot's
 * projected box (`slotBounds`), not against the pixels it paints:
 *
 * - the blue slot content fills that box;
 * - away from the box every pixel matches the template with the run removed, and that area
 *   holds visible ink of the sibling `Keep` text;
 * - a transparent replacement matches the template without the run on the whole canvas, so
 *   no ink of the replaced run survives, inside the box or out.
 */
@OptIn(ExperimentalTestApi::class)
class SlotTextRunTest {
    @Test
    fun horizontal_run_slot() = assertRunReplaced(run = """<text id="tile" x="10" y="70" font-size="16">Label</text>""")

    @Test
    fun vertical_run_slot() =
        assertRunReplaced(run = """<text id="tile" x="80" y="35" writing-mode="tb" font-size="12">Vert</text>""")

    @Test
    fun path_run_slot() =
        assertRunReplaced(
            run =
                """<defs><path id="curve" d="M10 90 Q50 55 90 90"/></defs>""" +
                    """<text id="tile" font-size="10"><textPath xlink:href="#curve">On the curve</textPath></text>""",
        )

    @Test
    fun rtl_run_slot() =
        assertRunReplaced(run = """<text id="tile" x="90" y="70" direction="rtl" font-size="16">שלום abc</text>""")

    @Test
    fun missing_font_run_slot() =
        assertRunReplaced(
            run = """<text id="tile" x="10" y="70" font-family="NoSuchFace" font-size="16">Label</text>""",
        )

    private fun assertRunReplaced(run: String) =
        runComposeUiTest {
            val viewState = VektorViewState()
            setContent {
                Row {
                    RunCanvas(
                        svg = document(run = run),
                        tag = "slotted",
                        viewState = viewState,
                    ) { Fill(color = SlotBlue) }
                    RunCanvas(svg = document(run = run), tag = "transparent", viewState = VektorViewState()) {}
                    RunCanvas(
                        svg = document(run = ""),
                        tag = "without-run",
                        viewState = VektorViewState(),
                        content = null,
                    )
                }
            }
            waitForIdle()
            val slotted = pixels(tag = "slotted")
            val transparent = pixels(tag = "transparent")
            val withoutRun = pixels(tag = "without-run")
            val box = viewState.slotBounds(key = "tile").let(block = ::assertNotNull)

            assertSamePixels(expected = withoutRun, actual = transparent)
            var blueInBox = 0
            var compared = 0
            var siblingInk = 0
            for (y in 0 until slotted.height) {
                for (x in 0 until slotted.width) {
                    if (inside(box = box, x = x, y = y, margin = -MARGIN)) {
                        assertTrue(
                            actual = channelDelta(a = slotted[x, y], b = SlotBlue) <= BLUE_TOLERANCE,
                            message = "pixel ($x, $y) inside the projected box $box is slot content",
                        )
                        blueInBox++
                    }
                    if (!inside(box = box, x = x, y = y, margin = MARGIN)) {
                        assertEquals(
                            expected = withoutRun[x, y],
                            actual = slotted[x, y],
                            message = "pixel ($x, $y) away from the projected box $box",
                        )
                        compared++
                        if (channelDelta(a = withoutRun[x, y], b = Color.White) > INK_THRESHOLD) {
                            siblingInk++
                        }
                    }
                }
            }
            val total = slotted.width * slotted.height
            assertTrue(actual = blueInBox > 0, message = "the projected box $box has an interior")
            assertTrue(
                actual = siblingInk >= MIN_SIBLING_INK,
                message = "sibling ink away from the box: $siblingInk px",
            )
            assertTrue(
                actual = compared > total / MIN_COMPARED_FRACTION,
                message = "compared $compared of $total px, box $box",
            )
        }
}

/** A white 100.dp canvas tagged [tag] showing [svg], with `tile` replaced by [content] when given. */
@Composable
private fun RunCanvas(
    svg: String,
    tag: String,
    viewState: VektorViewState,
    content: (@Composable () -> Unit)?,
) {
    Box(modifier = Modifier.size(size = CANVAS_DP.dp).testTag(tag = tag).background(color = Color.White)) {
        Vektor(svg = svg, modifier = Modifier.fillMaxSize(), viewState = viewState) {
            if (content != null) {
                Slot(key = "tile", placement = SlotPlacement.Element(id = "tile"), content = content)
            }
        }
    }
}

/** Whether pixel ([x], [y]) has its centre in [box] grown by [margin] px on every side (shrunk when negative). */
private fun inside(
    box: Rect,
    x: Int,
    y: Int,
    margin: Int,
): Boolean {
    val centreX = x + PIXEL_CENTRE
    val centreY = y + PIXEL_CENTRE
    return centreX >= box.x - margin && centreX <= box.right + margin && centreY >= box.y - margin &&
        centreY <= box.bottom + margin
}

private fun assertSamePixels(
    expected: PixelMap,
    actual: PixelMap,
) {
    for (y in 0 until expected.height) {
        for (x in 0 until expected.width) {
            assertEquals(
                expected = expected[x, y],
                actual = actual[x, y],
                message = "transparent replacement, pixel ($x, $y)",
            )
        }
    }
}

private fun document(run: String): String =
    """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 100 100">""" +
        """<text x="5" y="33" font-size="14" fill="#000000">Keep</text>$run</svg>"""

private const val CANVAS_DP = 100
private const val PIXEL_CENTRE = 0.5f

/** Pixels within this distance of the projected box edge are antialiased and left unchecked. */
private const val MARGIN = 2
private const val BLUE_TOLERANCE = 0.02f
private const val INK_THRESHOLD = 0.5f
private const val MIN_SIBLING_INK = 20

/** The compared area must exceed `1 / MIN_COMPARED_FRACTION` of the canvas. */
private const val MIN_COMPARED_FRACTION = 4
