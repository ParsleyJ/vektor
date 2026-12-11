package com.parsleyj.vektor.compose.composition

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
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
