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
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import kotlin.test.Test
import kotlin.test.assertEquals

/** With [com.parsleyj.vektor.compose.SlotClipping.Template] the template clips a slot like a raster image there. */
@OptIn(ExperimentalTestApi::class)
class SlotClipTest {
    /** R17: the element's clip path, an ancestor clip path and an ancestor mask all clip the slot. */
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
                slotted = svg("$defs<g clip-path=\"url(#band)\" mask=\"url(#left)\">${photo("clip-path=\"url(#own)\"")}</g>"),
                reference = svg("$defs<g clip-path=\"url(#band)\" mask=\"url(#left)\">${photo("clip-path=\"url(#own)\"", SLOT_HEX)}</g>"),
            )
            val slotted = pixels("slotted")
            assertParity(slotted, pixels("reference"), "element clip, ancestor clip and mask")
            slotted.assertColorAt(50f, 50f, SlotBlue, TOLERANCE, "inside every clip")
            slotted.assertColorAt(50f, 20f, Color.White, TOLERANCE, "outside the ancestor clip")
            slotted.assertColorAt(80f, 50f, Color.White, TOLERANCE, "outside the ancestor mask")
            slotted.assertColorAt(18f, 30f, Color.White, TOLERANCE, "outside the element clip")
        }

    /** R19: along a diagonal clip edge the slot's anti-aliasing matches a template shape under the same clip. */
    @Test
    fun clip_edge_aa_matches_template() =
        runComposeUiTest {
            val defs = """<defs><clipPath id="diag"><path d="M10 10 L90 10 L10 90 Z"/></clipPath></defs>"""
            mountParity(
                slotted = svg("$defs${photo("clip-path=\"url(#diag)\"")}"),
                reference = svg("$defs${photo("clip-path=\"url(#diag)\"", SLOT_HEX)}"),
            )
            assertParity(pixels("slotted"), pixels("reference"), "diagonal clip edge")
        }

    /** R20: with only a rectangular clip the box corner is fully slot-coloured; no rounding of its own. */
    @Test
    fun no_own_rounding() =
        runComposeUiTest {
            setContent { SlottedCanvas(svg(photo()), "c") }
            waitForIdle()
            val px = pixels("c")
            px.assertColorAt(10.5f, 10.5f, SlotBlue, TOLERANCE, "top-left box corner")
            px.assertColorAt(89.5f, 89.5f, SlotBlue, TOLERANCE, "bottom-right box corner")
            px.assertColorAt(9.5f, 9.5f, Color.White, TOLERANCE, "just outside the corner")
        }

    /** AC3: a clip with one rounded corner, one notch and two square corners shapes the slot exactly like a template shape. */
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
                slotted = svg("$defs${photo("clip-path=\"url(#irregular)\"")}"),
                reference = svg("$defs${photo("clip-path=\"url(#irregular)\"", SLOT_HEX)}"),
            )
            val slotted = pixels("slotted")
            assertParity(slotted, pixels("reference"), "irregular corners")
            slotted.assertColorAt(80f, 80f, Color.White, TOLERANCE, "inside the notch")
            slotted.assertColorAt(12f, 12f, Color.White, TOLERANCE, "outside the rounded corner")
            slotted.assertColorAt(88f, 12f, SlotBlue, TOLERANCE, "square corner")
        }

    /** R17, R20: content larger than the box is clipped to the box. */
    @Test
    fun oversized_content_is_clipped_to_the_box() =
        runComposeUiTest {
            setContent {
                SlottedCanvas(
                    svg("""<rect id="photo" x="40" y="40" width="20" height="20" fill="#ff0000"/>"""),
                    "c",
                    content = { Box(Modifier.requiredSize(1000.dp).background(SlotBlue)) },
                )
            }
            waitForIdle()
            val px = pixels("c")
            px.assertColorAt(50f, 50f, SlotBlue, TOLERANCE, "content inside the box")
            px.assertColorAt(5f, 5f, Color.White, TOLERANCE, "oversized content outside the box")
        }

    /** R18: with `None` the element's clip is lifted and the box clip is gone, so the slot shows past both. */
    @Test
    fun clipping_none_shows_overflow() =
        runComposeUiTest {
            val defs = """<defs><clipPath id="own"><circle cx="50" cy="50" r="35"/></clipPath></defs>"""
            setContent {
                SlottedCanvas(
                    svg("$defs${photo("clip-path=\"url(#own)\"")}"),
                    "none",
                    clipping = SlotClipping.None,
                    content = { Box(Modifier.requiredSize(1000.dp).background(SlotBlue)) },
                )
            }
            waitForIdle()
            val none = pixels("none")
            none.assertColorAt(12f, 12f, SlotBlue, TOLERANCE, "None lifts the element clip")
            none.assertColorAt(5f, 5f, SlotBlue, TOLERANCE, "None has no box clip")
        }

    /**
     * R17, R18: beside an unclipped slot, a `Template` slot keeps its clip. `Vektor` does not clip
     * its drawing to its own bounds, for template content and `None` slots alike, so overflow
     * that should stay inside the canvas needs a host `clipToBounds`; inside it the overflow
     * still shows.
     */
    @Test
    fun clipping_none_overflow_stays_inside_a_clipped_host() =
        runComposeUiTest {
            val defs = """<defs><clipPath id="own"><circle cx="50" cy="50" r="35"/></clipPath></defs>"""
            val document = svg("$defs${photo("clip-path=\"url(#own)\"")}")
            setContent {
                Row {
                    SlottedCanvas(document, "template")
                    Box(Modifier.clipToBounds()) {
                        SlottedCanvas(
                            document,
                            "none",
                            clipping = SlotClipping.None,
                            content = { Box(Modifier.requiredSize(1000.dp).background(SlotBlue)) },
                        )
                    }
                }
            }
            waitForIdle()
            val template = pixels("template")
            template.assertColorAt(50f, 50f, SlotBlue, TOLERANCE, "Template slot inside its clip")
            template.assertColorAt(12f, 12f, Color.White, TOLERANCE, "Template slot outside its clip")
            val none = pixels("none")
            none.assertColorAt(12f, 12f, SlotBlue, TOLERANCE, "None lifts the element clip")
            none.assertColorAt(5f, 5f, SlotBlue, TOLERANCE, "None has no box clip")
        }

    /** R18: lifting an ancestor clip frees the slot and keeps clipping its siblings. */
    @Test
    fun clipping_none_keeps_clipping_siblings() =
        runComposeUiTest {
            val defs = """<defs><clipPath id="band"><rect x="0" y="25" width="100" height="50"/></clipPath></defs>"""
            val sibling = """<rect x="0" y="0" width="100" height="100" fill="#00ff00"/>"""
            setContent {
                SlottedCanvas(
                    svg("$defs<g clip-path=\"url(#band)\">$sibling${photo()}</g>"),
                    "c",
                    clipping = SlotClipping.None,
                    content = { Box(Modifier.requiredSize(1000.dp).background(SlotBlue)) },
                )
            }
            waitForIdle()
            val px = pixels("c")
            px.assertColorAt(5f, 5f, SlotBlue, TOLERANCE, "slot escapes the band")
            px.assertColorAt(50f, 50f, SlotBlue, TOLERANCE, "slot over the sibling")
        }

    /** R18: a filter around the clip makes it unliftable; one warning, and the clip stays. */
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
                Box(Modifier.requiredSize(100.dp)) {
                    Vektor(
                        svg = svg("$defs<g clip-path=\"url(#band)\" filter=\"url(#blur)\">$sibling${photo()}</g>"),
                        modifier = Modifier.fillMaxSize(),
                        onIssue = { issues += it },
                    ) {
                        Slot(key = "photo", placement = SlotPlacement.Element("photo"), clipping = SlotClipping.None) {
                            Box(Modifier.fillMaxSize().background(SlotBlue))
                        }
                    }
                }
            }
            waitForIdle()
            val warnings = issues.filter { it.severity == Severity.Warning && "filter encloses" in it.message }
            assertEquals(1, warnings.size, "one unliftable-clip warning; got $issues")
        }
}

/** Colour tolerance for solid-fill pixel checks. */
private const val TOLERANCE: Float = 3f / 255f

/** The photo element the slot replaces, with extra [attributes]. */
private fun photo(
    attributes: String = "",
    fill: String = "#ff0000",
): String = """<rect id="photo" x="10" y="10" width="80" height="80" fill="$fill" $attributes/>"""

/** A 100×100-viewBox document around [body]. */
private fun svg(body: String): String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">$body</svg>"""
