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
import com.parsleyj.vektor.compose.TestVektorParser
import com.parsleyj.vektor.compose.SlotClipping
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.set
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
                    SlotPlacement.Element(id = "tile") to "tile",
                    SlotPlacement.Below(id = "tile") to "tile",
                    SlotPlacement.Above(id = "tile") to "tile",
                    SlotPlacement.TopOfGroup(id = "tile") to "tile",
                    SlotPlacement.TopOfGroup(id = "flat") to "flat",
                )
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "c")) {
                    Vektor(svg = COLLAPSED, modifier = Modifier.fillMaxSize(), viewState = viewState, onIssue = {
                        issues +=
                            it
                    }) {
                        for (placement in placements.keys) {
                            Slot(key = placement, placement = placement, geometry = { SLOT_BOX }) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .testTag(tag = "$placement")
                                            .onSizeChanged { measured += placement }
                                            .clickable { taps++ },
                                )
                            }
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "c").performTouchInput { click(position = Offset.Zero) }
            waitForIdle()

            assertEquals(expected = emptyList(), actual = measured, message = "slots measured")
            assertEquals(expected = 0, actual = taps, message = "a tap where the group collapses to")
            for (placement in placements.keys) {
                onNodeWithTag(testTag = "$placement").assertIsNotDisplayed()
                assertNull(actual = viewState.slotBounds(key = placement), message = "bounds of the slot $placement")
            }
            assertEquals(
                expected =
                    placements.map { entry ->
                        "slot '${entry.key}' names element id '${entry.value}', but inside element id 'flat' " +
                            "the transform has no inverse; it places nothing"
                    },
                actual = issues.map { issue -> issue.message },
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
            var document by mutableStateOf(value = TestVektorParser.parse(xml = COLLAPSED).doc)
            val states = mutableSetOf<Any>()
            var taps = 0
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "c")) {
                    Vektor(document = document, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        Slot(key = "tile", placement = SlotPlacement.Element(id = "tile")) {
                            states += remember { Any() }
                            Box(
                                modifier =
                                    Modifier.fillMaxSize().clickable(
                                        interactionSource = null,
                                        indication = null,
                                    ) {
                                        taps++
                                    },
                            ) { Fill(color = SlotBlue) }
                        }
                    }
                }
            }
            val scales = listOf(0f, 1f, 0f, 0.5f)
            for (round in scales.indices) {
                val scale = scales[round]
                document =
                    document.set(
                        svgId = "flat",
                        attr = Attributes.Transform,
                        value = Affine.scale(sx = scale, sy = scale),
                    )
                waitForIdle()
                onNodeWithTag(testTag = "c").performTouchInput {
                    click(
                        position =
                            Offset(
                                x = width * scale / 2f,
                                y =
                                    height * scale / 2f,
                            ),
                    )
                }
                waitForIdle()

                if (scale == 0f) {
                    pixels(
                        tag = "c",
                    ).assertColorAt(
                        x = 0.5f,
                        y = 0.5f,
                        expected = pixels(tag = "c").at(x = 99f, y = 99f),
                        tolerance = TOLERANCE,
                        what = "round $round: nothing painted",
                    )
                } else {
                    pixels(
                        tag = "c",
                    ).assertColorAt(
                        x = 50f * scale,
                        y = 50f * scale,
                        expected = SlotBlue,
                        tolerance = TOLERANCE,
                        what = "round $round: slot at scale $scale",
                    )
                }
                assertEquals(expected = (round + 1) / 2, actual = taps, message = "taps after round $round")
            }
            assertEquals(expected = 1, actual = states.size, message = "the content keeps its state")
            assertEquals(expected = 1, actual = issues.size, message = "one warning; got $issues")
        }

    /** A group without an id is named as such, and a scale in one direction only collapses it too. */
    @Test
    fun a_collapsed_group_without_an_id_is_reported() =
        runComposeUiTest {
            assertEquals(
                expected =
                    listOf(
                        element = "slot 'tile' names element id 'tile', but inside an element without an id the transform has no inverse; it places nothing",
                    ),
                actual =
                    messagesFor(
                        body = """<g transform="rotate(30) scale(1 0) rotate(20)"><g id="inner">$PICTURE</g></g>""",
                        clipping = SlotClipping.Template,
                    ),
            )
        }

    /** A transform whose inverse has a coefficient too large for a Float collapses the group too, and is named by id. */
    @Test
    fun a_transform_whose_inverse_overflows_is_reported() =
        runComposeUiTest {
            assertEquals(
                expected =
                    listOf(
                        element = "slot 'tile' names element id 'tile', but inside element id 'tiny' the transform has no inverse; it places nothing",
                    ),
                actual =
                    messagesFor(
                        body = """<g id="tiny" transform="matrix(1e-39 0 0 1e10 0 0)">$PICTURE</g>""",
                        clipping = SlotClipping.Template,
                    ),
            )
        }

    @Test
    fun an_overflowing_inverse_is_reported_under_a_non_unit_fit() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            setContent {
                CompositionLocalProvider(value = LocalDensity provides Density(density = 3f)) {
                    Box(modifier = Modifier.size(size = 100.dp)) {
                        Vektor(
                            svg =
                                document(
                                    body = """<g id="tiny" transform="matrix(1e-39 0 0 1e10 0 0)">$PICTURE</g>""",
                                ),
                            modifier = Modifier.fillMaxSize(),
                            onIssue = { issues += it },
                        ) {
                            Slot(
                                key = "tile",
                                placement = SlotPlacement.Element(id = "tile"),
                            ) { Fill(color = SlotBlue) }
                        }
                    }
                }
            }
            waitForIdle()
            assertEquals(
                expected =
                    listOf(
                        element = "slot 'tile' names element id 'tile', but inside element id 'tiny' the transform has no inverse; it places nothing",
                    ),
                actual = issues.map { it.message },
            )
        }

    /** The clip that a filter keeps on an unclipped slot does not matter while the slot is left out: one warning, not two. */
    @Test
    fun an_unclipped_slot_warns_once() =
        runComposeUiTest {
            val messages =
                messagesFor(
                    body = """<filter id="blur"><feGaussianBlur stdDeviation="2"/></filter><clipPath id="c"><rect width="50" height="50"/></clipPath>
                    <g id="flat" transform="scale(0)" filter="url(#blur)" clip-path="url(#c)">$PICTURE<rect width="9" height="9"/></g>""",
                    clipping = SlotClipping.None,
                )
            assertTrue(actual = "no inverse" in messages.single(), message = "$messages")
        }

    /** A canvas without a size is not a collapsed group: no warning, and the slot is there once the canvas grows. */
    @Test
    fun an_empty_canvas_does_not_warn() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var side by mutableStateOf(value = 0.dp)
            val viewState = VektorViewState()
            setContent {
                Box(modifier = Modifier.size(size = side)) {
                    Vektor(
                        svg =
                            document(
                                body = PICTURE,
                            ),
                        modifier = Modifier.fillMaxSize(),
                        viewState = viewState,
                        onIssue = {
                            issues +=
                                it
                        },
                    ) {
                        Slot(key = "tile", placement = SlotPlacement.Element(id = "tile")) { Fill(color = SlotBlue) }
                    }
                }
            }
            waitForIdle()
            assertEquals(expected = emptyList(), actual = issues)
            side = 100.dp
            waitForIdle()
            assertNotNull(actual = viewState.slotBounds(key = "tile"))
            assertEquals(expected = emptyList(), actual = issues)
        }
}

private const val TOLERANCE: Float = 3f / 255f
private const val PICTURE = """<rect id="tile" x="20" y="20" width="60" height="60" fill="#ff0000"/>"""
private const val COLLAPSED =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><g id="flat" transform="scale(0)">$PICTURE</g></svg>"""
private val SLOT_BOX = SlotGeometry(box = Rect(x = 20f, y = 20f, width = 60f, height = 60f))

private fun document(body: String): String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">$body</svg>"""

/** The messages of the issues that a slot replacing `tile` in [body] reports. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.messagesFor(
    body: String,
    clipping: SlotClipping,
): List<String> {
    val issues = mutableListOf<SvgIssue>()
    setContent {
        Box(modifier = Modifier.size(size = 100.dp)) {
            Vektor(svg = document(body = body), modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                Slot(
                    key = "tile",
                    placement = SlotPlacement.Element(id = "tile"),
                    clipping = clipping,
                ) { Fill(color = SlotBlue) }
            }
        }
    }
    waitForIdle()
    return issues.map { issue -> issue.message }
}
