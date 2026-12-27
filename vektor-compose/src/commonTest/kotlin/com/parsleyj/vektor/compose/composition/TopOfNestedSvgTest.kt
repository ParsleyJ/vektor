package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals

/** A `TopOfGroup` slot on a viewport element goes into its child frame, like a shape that is its last child. */
@OptIn(ExperimentalTestApi::class)
class TopOfNestedSvgTest {
    @Test
    fun top_of_an_svg_without_a_view_box() = parity(CASES.getValue("svg"))

    @Test
    fun top_of_an_svg_with_a_view_box() = parity(CASES.getValue("svg with viewBox"))

    @Test
    fun top_of_an_svg_that_clips() = parity(CASES.getValue("svg that clips"))

    @Test
    fun top_of_a_replaced_svg_names_the_replacing_slot() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Vektor(svg = document(CASES.getValue("svg with viewBox").replace(MARK, "")), onIssue = { issues += it }) {
                    Slot("a", SlotPlacement.Element("photo")) { Fill(SlotBlue) }
                    Slot("top", SlotPlacement.TopOfGroup("photo"), geometry = { BOX }) { Fill(SlotBlue) }
                }
            }
            waitForIdle()
            assertEquals(
                listOf("slot 'top' names element id 'photo', which is replaced by slot 'a'; it places nothing"),
                issues.map { it.message },
            )
        }

    /** On a `<use>` the slot has the frame of the `<use>`: no `viewBox` scales it, the viewport's clip cuts it. */
    @Test
    fun top_of_a_use_of_a_symbol() =
        runComposeUiTest {
            val template =
                """<symbol id="sym" viewBox="0 0 20 20"><rect width="1" height="1" fill="#ff0000"/></symbol>""" +
                    """<use id="photo" href="#sym" x="10" y="10" width="9" height="9"/>"""
            setContent {
                Row {
                    Canvas100(document(template)) {
                        Slot("s", SlotPlacement.TopOfGroup("photo"), geometry = { BOX }) { Fill(SlotBlue) }
                    }
                    TemplateCanvas(document("""$template<rect x="14" y="14" width="5" height="5" fill="$SLOT_HEX"/>"""), "reference")
                }
            }
            waitForIdle()
            assertParity(pixels("c"), pixels("reference"), "use")
        }

    private fun parity(body: String) =
        runComposeUiTest {
            var shown by mutableStateOf(body)
            setContent {
                Row {
                    Canvas100(document(shown.replace(MARK, ""))) {
                        Slot("s", SlotPlacement.TopOfGroup("photo"), geometry = { BOX }) { Fill(SlotBlue) }
                    }
                    TemplateCanvas(document(shown.replace(MARK, SHAPE)), "reference")
                }
            }
            waitForIdle()
            assertParity(pixels("c"), pixels("reference"), "nested")
        }
}

private const val MARK = "{slot}"
private const val SHAPE = """<rect x="4" y="4" width="10" height="10" fill="$SLOT_HEX"/>"""
private val BOX = SlotGeometry(Rect(4f, 4f, 10f, 10f))

private val CASES: Map<String, String> =
    mapOf(
        "svg" to """<svg id="photo" x="10" y="10" width="80" height="80"><rect width="18" height="18" fill="#ff0000"/>{slot}</svg>""",
        "svg with viewBox" to
            """<svg id="photo" x="10" y="10" width="80" height="80" viewBox="0 0 20 20"><rect width="18" height="18" fill="#ff0000"/>{slot}</svg>""",
        "svg that clips" to
            """<svg id="photo" x="10" y="10" width="9" height="9"><rect width="18" height="18" fill="#ff0000"/>{slot}</svg>""",
    )

private fun document(body: String): String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">$body</svg>"""
