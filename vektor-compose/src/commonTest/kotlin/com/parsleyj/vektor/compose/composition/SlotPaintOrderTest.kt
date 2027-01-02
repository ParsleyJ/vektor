package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorSlotScope
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.compose.rememberVektorViewState
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.test.Test

/** An element slot paints at the element's place in the template's paint order. */
@OptIn(ExperimentalTestApi::class)
class SlotPaintOrderTest {
    /** The slot colour fills the element box, the element's own fill is absent, outside is untouched. */
    @Test
    fun element_slot_paints_in_element_box() =
        runComposeUiTest {
            setContent {
                SlottedCanvas(
                    svg = svg(body = """<rect id="tile" x="20" y="30" width="40" height="40" fill="#ff0000"/>"""),
                    tag = "c",
                )
            }
            waitForIdle()
            val px = pixels(tag = "c")
            px.assertColorAt(
                x = 40f,
                y = 50f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "inside the element box",
            )
            px.assertColorAt(x = 22f, y = 32f, expected = SlotBlue, tolerance = TOLERANCE, what = "near the box corner")
            px.assertColorAt(
                x = 10f,
                y = 10f,
                expected = Color.White,
                tolerance = TOLERANCE,
                what = "outside the element box",
            )
            px.assertColorAt(
                x = 65f,
                y = 50f,
                expected = Color.White,
                tolerance = TOLERANCE,
                what = "just right of the box",
            )
        }

    /** A template element painted earlier is under the slot, one painted later is over it. */
    @Test
    fun earlier_below_later_above() =
        runComposeUiTest {
            val doc =
                svg(
                    body = """
                    <rect x="10" y="10" width="80" height="80" fill="#00ff00"/>
                    <rect id="tile" x="30" y="30" width="40" height="40" fill="#ff0000"/>
                    <rect x="45" y="0" width="10" height="100" fill="#ff00ff"/>
                    """,
                )
            setContent { SlottedCanvas(svg = doc, tag = "c") }
            waitForIdle()
            val px = pixels(tag = "c")
            px.assertColorAt(
                x = 15f,
                y = 15f,
                expected = Color.Green,
                tolerance = TOLERANCE,
                what = "earlier rect outside the slot",
            )
            px.assertColorAt(
                x = 35f,
                y = 35f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "slot over the earlier rect",
            )
            px.assertColorAt(
                x = 50f,
                y = 50f,
                expected = Color.Magenta,
                tolerance = TOLERANCE,
                what = "later rect over the slot",
            )
        }

    /** A ring painted after the tile is drawn over the tile slot. */
    @Test
    fun ring_over_tile() =
        runComposeUiTest {
            val doc =
                svg(
                    body = """
                    <rect id="tile" x="20" y="20" width="60" height="60" fill="#ff0000"/>
                    <rect x="20" y="20" width="60" height="60" fill="none" stroke="#00ff00" stroke-width="8"/>
                    """,
                )
            setContent { SlottedCanvas(svg = doc, tag = "c") }
            waitForIdle()
            val px = pixels(tag = "c")
            px.assertColorAt(
                x = 50f,
                y = 50f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "tile inside the ring",
            )
            px.assertColorAt(
                x = 21f,
                y = 50f,
                expected = Color.Green,
                tolerance = TOLERANCE,
                what = "ring over the tile edge",
            )
        }

    /**
     * Opacity, a gradient fill with multiply blend, and a mask over the slot act on it as
     * on a template shape of the slot's colour in its place.
     */
    @Test
    fun overlap_matches_image_reference() =
        runComposeUiTest {
            val defs =
                """
                <defs>
                  <linearGradient id="shade" x1="0" y1="0" x2="1" y2="0">
                    <stop offset="0" stop-color="#ffffff"/><stop offset="1" stop-color="#202020"/>
                  </linearGradient>
                  <mask id="fade"><rect x="0" y="0" width="100" height="100" fill="#ffffff"/><rect x="0" y="0" width="100" height="20" fill="#808080"/></mask>
                </defs>
                """
            val over =
                """<rect x="0" y="0" width="100" height="100" fill="url(#shade)" style="mix-blend-mode:multiply"/>"""
            mountParity(
                slotted = svg(body = "$defs<g opacity=\"0.5\" mask=\"url(#fade)\">${tile()}</g>$over"),
                reference = svg(body = "$defs<g opacity=\"0.5\" mask=\"url(#fade)\">${tile(fill = SLOT_HEX)}</g>$over"),
            )
            assertParity(
                slotted = pixels(tag = "slotted"),
                reference = pixels(tag = "reference"),
                what = "opacity, mask and multiply gradient",
            )
        }

    /**
     * A badge below group `overlay` is under the group's content and over every
     * other template element; a slot on top of the group and one on top of the document are
     * over it.
     */
    @Test
    fun below_named_group_above_all_else() =
        runComposeUiTest {
            val doc =
                svg(
                    body = """
                    <rect id="base" x="0" y="0" width="100" height="100" fill="#00ff00"/>
                    <g id="overlay"><rect x="60" y="0" width="40" height="60" fill="#ff00ff"/></g>
                    """,
                )
            setContent {
                Canvas100(svg = doc) {
                    Slot(
                        key = "badge",
                        placement = SlotPlacement.Below(id = "overlay"),
                        geometry = { SlotGeometry(box = Rect(x = 20f, y = 20f, width = 60f, height = 60f)) },
                    ) { Fill(color = SlotBlue) }
                    Slot(
                        key = "crown",
                        placement = SlotPlacement.TopOfGroup(id = "overlay"),
                        geometry = { SlotGeometry(box = Rect(x = 80f, y = 0f, width = 20f, height = 20f)) },
                    ) { Fill(color = Color.Cyan) }
                    Slot(key = "top", placement = SlotPlacement.Top, geometry = {
                        SlotGeometry(box = Rect(x = 0f, y = 90f, width = 10f, height = 10f))
                    }) { Fill(color = Color.Yellow) }
                }
            }
            waitForIdle()
            val px = pixels(tag = "c")
            px.assertColorAt(x = 40f, y = 70f, expected = SlotBlue, tolerance = TOLERANCE, what = "badge over the base")
            px.assertColorAt(
                x = 70f,
                y = 40f,
                expected = Color.Magenta,
                tolerance = TOLERANCE,
                what = "overlay over the badge",
            )
            px.assertColorAt(
                x = 90f,
                y = 10f,
                expected = Color.Cyan,
                tolerance = TOLERANCE,
                what = "top-of-group slot over the overlay",
            )
            px.assertColorAt(
                x = 5f,
                y = 95f,
                expected = Color.Yellow,
                tolerance = TOLERANCE,
                what = "top slot over everything",
            )
        }

    /** A runtime slot follows the state its geometry reads, and a null geometry hides it. */
    @Test
    fun runtime_slot_follows_geometry() =
        runComposeUiTest {
            var left by mutableIntStateOf(value = 10)
            setContent {
                Canvas100(
                    svg = svg(body = """<rect id="base" x="0" y="0" width="100" height="100" fill="#00ff00"/>"""),
                ) {
                    Slot(
                        key = "s",
                        placement = SlotPlacement.Above(id = "base"),
                        geometry = { SlotGeometry(box = Rect(x = left.toFloat(), y = 40f, width = 20f, height = 20f)) },
                    ) { Fill(color = SlotBlue) }
                }
            }
            waitForIdle()
            pixels(
                tag = "c",
            ).assertColorAt(
                x = 20f,
                y = 50f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "slot at its first position",
            )
            left = 60
            waitForIdle()
            val moved = pixels(tag = "c")
            moved.assertColorAt(
                x = 20f,
                y = 50f,
                expected = Color.Green,
                tolerance = TOLERANCE,
                what = "old position vacated",
            )
            moved.assertColorAt(
                x = 70f,
                y = 50f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "slot at its new position",
            )
        }

    /** Slots at one placement paint by ascending order, ties by declaration, across recompositions. */
    @Test
    fun ties_by_order_then_declaration_stable_across_recomposition() =
        runComposeUiTest {
            var unrelated by mutableIntStateOf(value = 0)
            setContent {
                Canvas100(
                    svg = svg(body = """<rect id="base" x="0" y="0" width="100" height="100" fill="#00ff00"/>"""),
                ) {
                    check(value = unrelated >= 0)
                    val box = { SlotGeometry(box = Rect(x = 10f, y = 10f, width = 80f, height = 80f)) }
                    Slot(
                        key = "late",
                        placement = SlotPlacement.Above(id = "base"),
                        geometry = box,
                        order = 5,
                    ) { Fill(color = Color.Red) }
                    Slot(
                        key = "first",
                        placement = SlotPlacement.Above(id = "base"),
                        geometry = box,
                    ) { Fill(color = SlotBlue) }
                    Slot(
                        key = "second",
                        placement = SlotPlacement.Above(id = "base"),
                        geometry = box,
                    ) { Fill(color = Color.Yellow) }
                }
            }
            waitForIdle()
            pixels(
                tag = "c",
            ).assertColorAt(
                x = 50f,
                y = 50f,
                expected = Color.Red,
                tolerance = TOLERANCE,
                what = "highest order on top",
            )
            unrelated++
            waitForIdle()
            pixels(
                tag = "c",
            ).assertColorAt(
                x = 50f,
                y = 50f,
                expected = Color.Red,
                tolerance = TOLERANCE,
                what = "unchanged after recomposition",
            )
        }

    /** With equal orders the later declaration paints over the earlier one. */
    @Test
    fun equal_order_keeps_declaration_order() =
        runComposeUiTest {
            setContent {
                Canvas100(
                    svg = svg(body = """<rect id="base" x="0" y="0" width="100" height="100" fill="#00ff00"/>"""),
                ) {
                    val box = { SlotGeometry(box = Rect(x = 10f, y = 10f, width = 80f, height = 80f)) }
                    Slot(
                        key = "first",
                        placement = SlotPlacement.Above(id = "base"),
                        geometry = box,
                    ) { Fill(color = SlotBlue) }
                    Slot(
                        key = "second",
                        placement = SlotPlacement.Above(id = "base"),
                        geometry = box,
                    ) { Fill(color = Color.Yellow) }
                }
            }
            waitForIdle()
            pixels(
                tag = "c",
            ).assertColorAt(
                x = 50f,
                y = 50f,
                expected = Color.Yellow,
                tolerance = TOLERANCE,
                what = "later declaration on top",
            )
        }

    /** A multiply gradient across the tile shades it as it shades a template shape. */
    @Test
    fun band_shading_over_tile() =
        runComposeUiTest {
            val shade =
                """
                <defs><linearGradient id="shade" x1="0" y1="0" x2="1" y2="0">
                  <stop offset="0" stop-color="#ffffff"/><stop offset="0.5" stop-color="#404040"/><stop offset="1" stop-color="#ffffff"/>
                </linearGradient></defs>
                """
            val band = """<rect x="40" y="0" width="20" height="100" fill="url(#shade)" style="mix-blend-mode:multiply"/>"""
            mountParity(
                slotted = svg(body = "$shade${tile()}$band"),
                reference = svg(body = "$shade${tile(fill = SLOT_HEX)}$band"),
            )
            assertParity(
                slotted = pixels(tag = "slotted"),
                reference = pixels(tag = "reference"),
                what = "band shading",
            )
        }
}

/** Colour tolerance for solid-fill pixel checks. */
private const val TOLERANCE: Float = 3f / 255f

/** The tile element the slot replaces, crossing the board middle. */
private fun tile(fill: String = "#ff0000"): String =
    """<rect id="tile" x="10" y="10" width="80" height="80" fill="$fill"/>"""

/** A 100×100-viewBox document around [body]. */
private fun svg(body: String): String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">$body</svg>"""

/** A 100.dp white canvas tagged `c` showing [svg] with the [slots] declared over it. */
@Composable
internal fun Canvas100(
    svg: String,
    viewState: VektorViewState = rememberVektorViewState(),
    slots: @Composable VektorSlotScope.() -> Unit,
) {
    Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "c").background(color = Color.White)) {
        Vektor(svg = svg, modifier = Modifier.fillMaxSize(), viewState = viewState, slots = slots)
    }
}

/** Slot content: a box filled with [color]. */
@Composable
internal fun Fill(color: Color) {
    Box(modifier = Modifier.fillMaxSize().background(color = color))
}
