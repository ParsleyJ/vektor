package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotClipping
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import kotlin.test.Test
import kotlin.test.assertEquals

/** With [com.parsleyj.vektor.compose.SlotClipping.Template] the template clips a slot like a raster image there. */
@OptIn(ExperimentalTestApi::class)
class SlotClipTest {
    /** The element's clip path, an ancestor clip path and an ancestor mask all clip the slot. */
    @Test
    fun element_and_ancestor_clip_and_mask_apply() =
        runComposeUiTest {
            val defs =
                """
                <defs>
                  <clipPath id="own"><circle cx="50" cy="50" r="35"/></clipPath>
                  <clipPath id="band"><rect x="0" y="25" width="100" height="60"/></clipPath>
                  <mask id="left"><rect x="0" y="0" width="70" height="100" fill="#ffffff"/></mask>
                </defs>
                """
            mountParity(
                slotted =
                    svg(
                        body = "$defs<g clip-path=\"url(#band)\" mask=\"url(#left)\">${tile(
                            attributes = "clip-path=\"url(#own)\"",
                        )}</g>",
                    ),
                reference =
                    svg(
                        body = "$defs<g clip-path=\"url(#band)\" mask=\"url(#left)\">${tile(
                            attributes = "clip-path=\"url(#own)\"",
                            fill = SLOT_HEX,
                        )}</g>",
                    ),
            )
            val slotted = pixels(tag = "slotted")
            assertParity(
                slotted = slotted,
                reference = pixels(tag = "reference"),
                what = "element clip, ancestor clip and mask",
            )
            slotted.assertColorAt(
                x = 50f,
                y = 50f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "inside every clip",
            )
            slotted.assertColorAt(
                x = 50f,
                y = 20f,
                expected = Color.White,
                tolerance = TOLERANCE,
                what = "outside the ancestor clip",
            )
            slotted.assertColorAt(
                x = 80f,
                y = 50f,
                expected = Color.White,
                tolerance = TOLERANCE,
                what = "outside the ancestor mask",
            )
            slotted.assertColorAt(
                x = 18f,
                y = 30f,
                expected = Color.White,
                tolerance = TOLERANCE,
                what = "outside the element clip",
            )
        }

    /** Along a diagonal clip edge the slot's anti-aliasing matches a template shape under the same clip. */
    @Test
    fun clip_edge_aa_matches_template() =
        runComposeUiTest {
            val defs = """<defs><clipPath id="diag"><path d="M10 10 L90 10 L10 90 Z"/></clipPath></defs>"""
            mountParity(
                slotted = svg(body = "$defs${tile(attributes = "clip-path=\"url(#diag)\"")}"),
                reference = svg(body = "$defs${tile(attributes = "clip-path=\"url(#diag)\"", fill = SLOT_HEX)}"),
            )
            assertParity(
                slotted = pixels(tag = "slotted"),
                reference = pixels(tag = "reference"),
                what = "diagonal clip edge",
            )
        }

    /** With only a rectangular clip the box corner is fully slot-coloured; no rounding of its own. */
    @Test
    fun no_own_rounding() =
        runComposeUiTest {
            setContent { SlottedCanvas(svg = svg(body = tile()), tag = "c") }
            waitForIdle()
            val px = pixels(tag = "c")
            px.assertColorAt(
                x = 10.5f,
                y = 10.5f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "top-left box corner",
            )
            px.assertColorAt(
                x = 89.5f,
                y = 89.5f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "bottom-right box corner",
            )
            px.assertColorAt(
                x = 9.5f,
                y = 9.5f,
                expected = Color.White,
                tolerance = TOLERANCE,
                what = "just outside the corner",
            )
        }

    /** A clip with one rounded corner, one notch and two square corners shapes the slot exactly like a template shape. */
    @Test
    fun irregular_corners_exact() =
        runComposeUiTest {
            val defs =
                """
                <defs><clipPath id="irregular">
                  <path d="M30 10 L90 10 L90 70 L70 70 L70 90 L10 90 L10 30 A20 20 0 0 1 30 10 Z"/>
                </clipPath></defs>
                """
            mountParity(
                slotted = svg(body = "$defs${tile(attributes = "clip-path=\"url(#irregular)\"")}"),
                reference = svg(body = "$defs${tile(attributes = "clip-path=\"url(#irregular)\"", fill = SLOT_HEX)}"),
            )
            val slotted = pixels(tag = "slotted")
            assertParity(slotted = slotted, reference = pixels(tag = "reference"), what = "irregular corners")
            slotted.assertColorAt(
                x = 80f,
                y = 80f,
                expected = Color.White,
                tolerance = TOLERANCE,
                what = "inside the notch",
            )
            slotted.assertColorAt(
                x = 12f,
                y = 12f,
                expected = Color.White,
                tolerance = TOLERANCE,
                what = "outside the rounded corner",
            )
            slotted.assertColorAt(x = 88f, y = 12f, expected = SlotBlue, tolerance = TOLERANCE, what = "square corner")
        }

    /** Content larger than the box is clipped to the box. */
    @Test
    fun oversized_content_is_clipped_to_the_box() =
        runComposeUiTest {
            setContent {
                SlottedCanvas(
                    svg = svg(body = """<rect id="tile" x="40" y="40" width="20" height="20" fill="#ff0000"/>"""),
                    tag = "c",
                    content = { Box(modifier = Modifier.requiredSize(size = 1000.dp).background(color = SlotBlue)) },
                )
            }
            waitForIdle()
            val px = pixels(tag = "c")
            px.assertColorAt(
                x = 50f,
                y = 50f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "content inside the box",
            )
            px.assertColorAt(
                x = 5f,
                y = 5f,
                expected = Color.White,
                tolerance = TOLERANCE,
                what = "oversized content outside the box",
            )
        }

    /** With `None` the element's clip is lifted and the box clip is gone, so the slot shows past both. */
    @Test
    fun clipping_none_shows_overflow() =
        runComposeUiTest {
            val defs = """<defs><clipPath id="own"><circle cx="50" cy="50" r="35"/></clipPath></defs>"""
            setContent {
                SlottedCanvas(
                    svg = svg(body = "$defs${tile(attributes = "clip-path=\"url(#own)\"")}"),
                    tag = "none",
                    clipping = SlotClipping.None,
                    content = { Box(modifier = Modifier.requiredSize(size = 1000.dp).background(color = SlotBlue)) },
                )
            }
            waitForIdle()
            val none = pixels(tag = "none")
            none.assertColorAt(
                x = 12f,
                y = 12f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "None lifts the element clip",
            )
            none.assertColorAt(
                x = 5f,
                y = 5f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "None has no box clip",
            )
        }

    /**
     * Beside an unclipped slot, a `Template` slot keeps its clip. `Vektor` does not clip
     * its drawing to its own bounds, for template content and `None` slots alike, so overflow
     * that should stay inside the canvas needs a host `clipToBounds`; inside it the overflow
     * still shows.
     */
    @Test
    fun clipping_none_overflow_stays_inside_a_clipped_host() =
        runComposeUiTest {
            val defs = """<defs><clipPath id="own"><circle cx="50" cy="50" r="35"/></clipPath></defs>"""
            val document = svg(body = "$defs${tile(attributes = "clip-path=\"url(#own)\"")}")
            setContent {
                Row {
                    SlottedCanvas(svg = document, tag = "template")
                    Box(modifier = Modifier.clipToBounds()) {
                        SlottedCanvas(
                            svg = document,
                            tag = "none",
                            clipping = SlotClipping.None,
                            content = {
                                Box(
                                    modifier = Modifier.requiredSize(size = 1000.dp).background(color = SlotBlue),
                                )
                            },
                        )
                    }
                }
            }
            waitForIdle()
            val template = pixels(tag = "template")
            template.assertColorAt(
                x = 50f,
                y = 50f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "Template slot inside its clip",
            )
            template.assertColorAt(
                x = 12f,
                y = 12f,
                expected = Color.White,
                tolerance = TOLERANCE,
                what = "Template slot outside its clip",
            )
            val none = pixels(tag = "none")
            none.assertColorAt(
                x = 12f,
                y = 12f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "None lifts the element clip",
            )
            none.assertColorAt(
                x = 5f,
                y = 5f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "None has no box clip",
            )
        }

    /** Lifting an ancestor clip frees the slot and keeps clipping its siblings. */
    @Test
    fun clipping_none_keeps_clipping_siblings() =
        runComposeUiTest {
            val defs = """<defs><clipPath id="band"><rect x="0" y="25" width="100" height="50"/></clipPath></defs>"""
            val sibling = """<rect x="0" y="0" width="100" height="100" fill="#00ff00"/>"""
            setContent {
                SlottedCanvas(
                    svg = svg(body = "$defs<g clip-path=\"url(#band)\">$sibling${tile()}</g>"),
                    tag = "c",
                    clipping = SlotClipping.None,
                    content = { Box(modifier = Modifier.requiredSize(size = 1000.dp).background(color = SlotBlue)) },
                )
            }
            waitForIdle()
            val px = pixels(tag = "c")
            px.assertColorAt(x = 5f, y = 5f, expected = SlotBlue, tolerance = TOLERANCE, what = "slot escapes the band")
            px.assertColorAt(
                x = 50f,
                y = 50f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "slot over the sibling",
            )
        }

    /** A filter around the clip makes it unliftable; one warning, and the clip stays. */
    @Test
    fun unliftable_clip_warns_once() =
        runComposeUiTest {
            val defs =
                """
                <defs>
                  <clipPath id="band"><rect x="0" y="25" width="100" height="50"/></clipPath>
                  <filter id="blur"><feGaussianBlur stdDeviation="1"/></filter>
                </defs>
                """
            val sibling = """<rect x="0" y="0" width="100" height="100" fill="#00ff00"/>"""
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Box(modifier = Modifier.requiredSize(size = 100.dp)) {
                    Vektor(
                        svg =
                            svg(
                                body = "$defs<g clip-path=\"url(#band)\" filter=\"url(#blur)\">$sibling${tile()}</g>",
                            ),
                        modifier = Modifier.fillMaxSize(),
                        onIssue = { issues += it },
                    ) {
                        Slot(
                            key = "tile",
                            placement = SlotPlacement.Element(id = "tile"),
                            clipping = SlotClipping.None,
                        ) {
                            Box(modifier = Modifier.fillMaxSize().background(color = SlotBlue))
                        }
                    }
                }
            }
            waitForIdle()
            val warnings = issues.filter { it.severity == Severity.Warning && "filter encloses" in it.message }
            assertEquals(expected = 1, actual = warnings.size, message = "one unliftable-clip warning; got $issues")
        }
}

/** Colour tolerance for solid-fill pixel checks. */
private const val TOLERANCE: Float = 3f / 255f

/** The tile element the slot replaces, with extra [attributes]. */
private fun tile(
    attributes: String = "",
    fill: String = "#ff0000",
): String = """<rect id="tile" x="10" y="10" width="80" height="80" fill="$fill" $attributes/>"""

/** A 100×100-viewBox document around [body]. */
private fun svg(body: String): String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">$body</svg>"""
