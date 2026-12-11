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
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.test.Test

/** An element slot paints at the element's place in the template's paint order. */
@OptIn(ExperimentalTestApi::class)
class SlotPaintOrderTest {
    /** R1: the slot colour fills the element box, the element's own fill is absent, outside is untouched. */
    @Test
    fun element_slot_paints_in_element_box() =
        runComposeUiTest {
            setContent { SlottedCanvas(svg("""<rect id="photo" x="20" y="30" width="40" height="40" fill="#ff0000"/>"""), "c") }
            waitForIdle()
            val px = pixels("c")
            px.assertColorAt(40f, 50f, SlotBlue, TOLERANCE, "inside the element box")
            px.assertColorAt(22f, 32f, SlotBlue, TOLERANCE, "near the box corner")
            px.assertColorAt(10f, 10f, Color.White, TOLERANCE, "outside the element box")
            px.assertColorAt(65f, 50f, Color.White, TOLERANCE, "just right of the box")
        }

    /** R6: a template element painted earlier is under the slot, one painted later is over it. */
    @Test
    fun earlier_below_later_above() =
        runComposeUiTest {
            val doc =
                svg(
                    """
                    <rect x="10" y="10" width="80" height="80" fill="#00ff00"/>
                    <rect id="photo" x="30" y="30" width="40" height="40" fill="#ff0000"/>
                    <rect x="45" y="0" width="10" height="100" fill="#ff00ff"/>
                    """,
                )
            setContent { SlottedCanvas(doc, "c") }
            waitForIdle()
            val px = pixels("c")
            px.assertColorAt(15f, 15f, Color.Green, TOLERANCE, "earlier rect outside the slot")
            px.assertColorAt(35f, 35f, SlotBlue, TOLERANCE, "slot over the earlier rect")
            px.assertColorAt(50f, 50f, Color.Magenta, TOLERANCE, "later rect over the slot")
        }

    /** AC1, R6: a frame ring painted after the photo is drawn over the photo slot. */
    @Test
    fun frame_over_photo() =
        runComposeUiTest {
            val doc =
                svg(
                    """
                    <rect id="photo" x="20" y="20" width="60" height="60" fill="#ff0000"/>
                    <rect x="20" y="20" width="60" height="60" fill="none" stroke="#00ff00" stroke-width="8"/>
                    """,
                )
            setContent { SlottedCanvas(doc, "c") }
            waitForIdle()
            val px = pixels("c")
            px.assertColorAt(50f, 50f, SlotBlue, TOLERANCE, "photo inside the ring")
            px.assertColorAt(21f, 50f, Color.Green, TOLERANCE, "ring over the photo edge")
        }

    /**
     * R7: opacity, a gradient fill with multiply blend, and a mask over the slot act on it as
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
                slotted = svg("$defs<g opacity=\"0.5\" mask=\"url(#fade)\">${photo()}</g>$over"),
                reference = svg("$defs<g opacity=\"0.5\" mask=\"url(#fade)\">${photo(fill = SLOT_HEX)}</g>$over"),
            )
            assertParity(pixels("slotted"), pixels("reference"), "opacity, mask and multiply gradient")
        }

    /**
     * R8, AC4: a sticker below group `overlay` is under the group's content and over every
     * other template element; a slot on top of the group and one on top of the document are
     * over it.
     */
    @Test
    fun below_named_group_above_all_else() =
        runComposeUiTest {
            val doc =
                svg(
                    """
                    <rect id="base" x="0" y="0" width="100" height="100" fill="#00ff00"/>
                    <g id="overlay"><rect x="60" y="0" width="40" height="60" fill="#ff00ff"/></g>
                    """,
                )
            setContent {
                Canvas100(doc) {
                    Slot(
                        "sticker",
                        SlotPlacement.Below("overlay"),
                        geometry = { SlotGeometry(Rect(20f, 20f, 60f, 60f)) },
                    ) { Fill(SlotBlue) }
                    Slot(
                        "crown",
                        SlotPlacement.TopOfGroup("overlay"),
                        geometry = { SlotGeometry(Rect(80f, 0f, 20f, 20f)) },
                    ) { Fill(Color.Cyan) }
                    Slot("top", SlotPlacement.Top, geometry = { SlotGeometry(Rect(0f, 90f, 10f, 10f)) }) { Fill(Color.Yellow) }
                }
            }
            waitForIdle()
            val px = pixels("c")
            px.assertColorAt(40f, 70f, SlotBlue, TOLERANCE, "sticker over the base")
            px.assertColorAt(70f, 40f, Color.Magenta, TOLERANCE, "overlay over the sticker")
            px.assertColorAt(90f, 10f, Color.Cyan, TOLERANCE, "top-of-group slot over the overlay")
            px.assertColorAt(5f, 95f, Color.Yellow, TOLERANCE, "top slot over everything")
        }

    /** R2: a runtime slot follows the state its geometry reads, and a null geometry hides it. */
    @Test
    fun runtime_slot_follows_geometry() =
        runComposeUiTest {
            var left by mutableIntStateOf(10)
            setContent {
                Canvas100(svg("""<rect id="base" x="0" y="0" width="100" height="100" fill="#00ff00"/>""")) {
                    Slot(
                        "s",
                        SlotPlacement.Above("base"),
                        geometry = { SlotGeometry(Rect(left.toFloat(), 40f, 20f, 20f)) },
                    ) { Fill(SlotBlue) }
                }
            }
            waitForIdle()
            pixels("c").assertColorAt(20f, 50f, SlotBlue, TOLERANCE, "slot at its first position")
            left = 60
            waitForIdle()
            val moved = pixels("c")
            moved.assertColorAt(20f, 50f, Color.Green, TOLERANCE, "old position vacated")
            moved.assertColorAt(70f, 50f, SlotBlue, TOLERANCE, "slot at its new position")
        }

    /** R10: slots at one placement paint by ascending order, ties by declaration, across recompositions. */
    @Test
    fun ties_by_order_then_declaration_stable_across_recomposition() =
        runComposeUiTest {
            var unrelated by mutableIntStateOf(0)
            setContent {
                Canvas100(svg("""<rect id="base" x="0" y="0" width="100" height="100" fill="#00ff00"/>""")) {
                    check(unrelated >= 0)
                    val box = { SlotGeometry(Rect(10f, 10f, 80f, 80f)) }
                    Slot("late", SlotPlacement.Above("base"), geometry = box, order = 5) { Fill(Color.Red) }
                    Slot("first", SlotPlacement.Above("base"), geometry = box) { Fill(SlotBlue) }
                    Slot("second", SlotPlacement.Above("base"), geometry = box) { Fill(Color.Yellow) }
                }
            }
            waitForIdle()
            pixels("c").assertColorAt(50f, 50f, Color.Red, TOLERANCE, "highest order on top")
            unrelated++
            waitForIdle()
            pixels("c").assertColorAt(50f, 50f, Color.Red, TOLERANCE, "unchanged after recomposition")
        }

    /** R10: with equal orders the later declaration paints over the earlier one. */
    @Test
    fun equal_order_keeps_declaration_order() =
        runComposeUiTest {
            setContent {
                Canvas100(svg("""<rect id="base" x="0" y="0" width="100" height="100" fill="#00ff00"/>""")) {
                    val box = { SlotGeometry(Rect(10f, 10f, 80f, 80f)) }
                    Slot("first", SlotPlacement.Above("base"), geometry = box) { Fill(SlotBlue) }
                    Slot("second", SlotPlacement.Above("base"), geometry = box) { Fill(Color.Yellow) }
                }
            }
            waitForIdle()
            pixels("c").assertColorAt(50f, 50f, Color.Yellow, TOLERANCE, "later declaration on top")
        }

    /** AC2, R7: a multiply gutter gradient across the photo shades it as it shades a template shape. */
    @Test
    fun gutter_shading_over_photo() =
        runComposeUiTest {
            val gutter =
                """
                <defs><linearGradient id="gutter" x1="0" y1="0" x2="1" y2="0">
                  <stop offset="0" stop-color="#ffffff"/><stop offset="0.5" stop-color="#404040"/><stop offset="1" stop-color="#ffffff"/>
                </linearGradient></defs>
                """
            val band = """<rect x="40" y="0" width="20" height="100" fill="url(#gutter)" style="mix-blend-mode:multiply"/>"""
            mountParity(
                slotted = svg("$gutter${photo()}$band"),
                reference = svg("$gutter${photo(fill = SLOT_HEX)}$band"),
            )
            assertParity(pixels("slotted"), pixels("reference"), "gutter shading")
        }
}

/** Colour tolerance for solid-fill pixel checks. */
private const val TOLERANCE: Float = 3f / 255f

/** The photo element the slot replaces, crossing the page middle. */
private fun photo(fill: String = "#ff0000"): String = """<rect id="photo" x="10" y="10" width="80" height="80" fill="$fill"/>"""

/** A 100×100-viewBox document around [body]. */
private fun svg(body: String): String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">$body</svg>"""

/** A 100.dp white canvas tagged `c` showing [svg] with the [slots] declared over it. */
@Composable
internal fun Canvas100(
    svg: String,
    viewState: VektorViewState = rememberVektorViewState(),
    slots: @Composable VektorSlotScope.() -> Unit,
) {
    Box(Modifier.size(100.dp).testTag("c").background(Color.White)) {
        Vektor(svg = svg, modifier = Modifier.fillMaxSize(), viewState = viewState, slots = slots)
    }
}

/** Slot content: a box filled with [color]. */
@Composable
internal fun Fill(color: Color) {
    Box(Modifier.fillMaxSize().background(color))
}
