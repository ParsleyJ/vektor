package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.compose.SlotClipping
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.set
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A slot under a transform that has no inverse is left out, and says so once. */
@OptIn(ExperimentalTestApi::class)
class SlotCollapsedGroupTest {
    /** Whatever its placement, the slot is not measured, has no geometry, takes no input and warns once. */
    @Test
    fun every_placement_in_a_collapsed_group_is_left_out() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val measured = mutableListOf<SlotPlacement>()
            var taps = 0
            val viewState = VektorViewState()
            // Each placement, also the key of its slot, with the id it names.
            val placements =
                mapOf(
                    SlotPlacement.Element("photo") to "photo",
                    SlotPlacement.Below("photo") to "photo",
                    SlotPlacement.Above("photo") to "photo",
                    SlotPlacement.TopOfGroup("photo") to "photo",
                    SlotPlacement.TopOfGroup("flat") to "flat",
                )
            setContent {
                Box(Modifier.size(100.dp).testTag("c")) {
                    Vektor(svg = COLLAPSED, modifier = Modifier.fillMaxSize(), viewState = viewState, onIssue = { issues += it }) {
                        for (placement in placements.keys) {
                            Slot(placement, placement, geometry = { SLOT_BOX }) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .testTag("$placement")
                                        .onSizeChanged { measured += placement }
                                        .clickable { taps++ },
                                )
                            }
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("c").performTouchInput { click(Offset.Zero) }
            waitForIdle()

            assertEquals(emptyList(), measured, "slots measured")
            assertEquals(0, taps, "a tap where the group collapses to")
            for (placement in placements.keys) {
                onNodeWithTag("$placement").assertIsNotDisplayed()
                assertNull(viewState.slotBounds(placement), "bounds of the slot $placement")
            }
            assertEquals(
                placements.map { entry ->
                    "slot '${entry.key}' names element id '${entry.value}', but inside element id 'flat' " +
                        "the transform has no inverse; it places nothing"
                },
                issues.map { issue -> issue.message },
            )
        }

    /**
     * When an edit gives the group a transform with an inverse, the slot appears with the state its
     * content had, and takes input; when the group collapses again it goes, without a second warning.
     */
    @Test
    fun the_slot_comes_back_with_the_group() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var document by mutableStateOf(VektorParser.parse(COLLAPSED).doc)
            val states = mutableSetOf<Any>()
            var taps = 0
            setContent {
                Box(Modifier.size(100.dp).testTag("c")) {
                    Vektor(document = document, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        Slot("photo", SlotPlacement.Element("photo")) {
                            states += remember { Any() }
                            Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { taps++ }) { Fill(SlotBlue) }
                        }
                    }
                }
            }
            val scales = listOf(0f, 1f, 0f, 0.5f)
            for (round in scales.indices) {
                val scale = scales[round]
                document = document.set("flat", Attributes.Transform, Affine.scale(scale, scale))
                waitForIdle()
                onNodeWithTag("c").performTouchInput { click(Offset(width * scale / 2f, height * scale / 2f)) }
                waitForIdle()

                if (scale == 0f) {
                    pixels("c").assertColorAt(0.5f, 0.5f, pixels("c").at(99f, 99f), TOLERANCE, "round $round: nothing painted")
                } else {
                    pixels("c").assertColorAt(50f * scale, 50f * scale, SlotBlue, TOLERANCE, "round $round: slot at scale $scale")
                }
                assertEquals((round + 1) / 2, taps, "taps after round $round")
            }
            assertEquals(1, states.size, "the content keeps its state")
            assertEquals(1, issues.size, "one warning; got $issues")
        }

    /** A group without an id is named as such, and a scale in one direction only collapses it too. */
    @Test
    fun a_collapsed_group_without_an_id_is_reported() =
        runComposeUiTest {
            assertEquals(
                listOf(
                    "slot 'photo' names element id 'photo', but inside an element without an id the transform has no inverse; it places nothing",
                ),
                messagesFor("""<g transform="rotate(30) scale(1 0) rotate(20)"><g id="inner">$PHOTO</g></g>""", SlotClipping.Template),
            )
        }

    /** A transform whose inverse has a coefficient too large for a Float collapses the group too, and is named by id. */
    @Test
    fun a_transform_whose_inverse_overflows_is_reported() =
        runComposeUiTest {
            assertEquals(
                listOf(
                    "slot 'photo' names element id 'photo', but inside element id 'tiny' the transform has no inverse; it places nothing",
                ),
                messagesFor("""<g id="tiny" transform="matrix(1e-39 0 0 1e10 0 0)">$PHOTO</g>""", SlotClipping.Template),
            )
        }

    @Test
    fun an_overflowing_inverse_is_reported_under_a_non_unit_fit() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(3f)) {
                    Box(Modifier.size(100.dp)) {
                        Vektor(
                            svg = document("""<g id="tiny" transform="matrix(1e-39 0 0 1e10 0 0)">$PHOTO</g>"""),
                            modifier = Modifier.fillMaxSize(),
                            onIssue = { issues += it },
                        ) {
                            Slot("photo", SlotPlacement.Element("photo")) { Fill(SlotBlue) }
                        }
                    }
                }
            }
            waitForIdle()
            assertEquals(
                listOf(
                    "slot 'photo' names element id 'photo', but inside element id 'tiny' the transform has no inverse; it places nothing",
                ),
                issues.map { it.message },
            )
        }

    /** The clip that a filter keeps on an unclipped slot does not matter while the slot is left out: one warning, not two. */
    @Test
    fun an_unclipped_slot_warns_once() =
        runComposeUiTest {
            val messages =
                messagesFor(
                    """<filter id="blur"><feGaussianBlur stdDeviation="2"/></filter><clipPath id="c"><rect width="50" height="50"/></clipPath>
                    <g id="flat" transform="scale(0)" filter="url(#blur)" clip-path="url(#c)">$PHOTO<rect width="9" height="9"/></g>""",
                    SlotClipping.None,
                )
            assertTrue("no inverse" in messages.single(), "$messages")
        }

    /** A canvas without a size is not a collapsed group: no warning, and the slot is there once the canvas grows. */
    @Test
    fun an_empty_canvas_does_not_warn() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var side by mutableStateOf(0.dp)
            val viewState = VektorViewState()
            setContent {
                Box(Modifier.size(side)) {
                    Vektor(svg = document(PHOTO), modifier = Modifier.fillMaxSize(), viewState = viewState, onIssue = { issues += it }) {
                        Slot("photo", SlotPlacement.Element("photo")) { Fill(SlotBlue) }
                    }
                }
            }
            waitForIdle()
            assertEquals(emptyList(), issues)
            side = 100.dp
            waitForIdle()
            assertNotNull(viewState.slotBounds("photo"))
            assertEquals(emptyList(), issues)
        }
}

private const val TOLERANCE: Float = 3f / 255f
private const val PHOTO = """<rect id="photo" x="20" y="20" width="60" height="60" fill="#ff0000"/>"""
private const val COLLAPSED =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><g id="flat" transform="scale(0)">$PHOTO</g></svg>"""
private val SLOT_BOX = SlotGeometry(Rect(20f, 20f, 60f, 60f))

private fun document(body: String): String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">$body</svg>"""

/** The messages of the issues that a slot replacing `photo` in [body] reports. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.messagesFor(
    body: String,
    clipping: SlotClipping,
): List<String> {
    val issues = mutableListOf<SvgIssue>()
    setContent {
        Box(Modifier.size(100.dp)) {
            Vektor(svg = document(body), modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                Slot("photo", SlotPlacement.Element("photo"), clipping = clipping) { Fill(SlotBlue) }
            }
        }
    }
    waitForIdle()
    return issues.map { issue -> issue.message }
}
