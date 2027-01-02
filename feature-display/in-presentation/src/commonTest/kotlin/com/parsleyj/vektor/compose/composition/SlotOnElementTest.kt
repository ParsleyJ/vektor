package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals

/** A `TopOfGroup` slot goes inside the group it names; on a single element it goes just above it. */
@OptIn(ExperimentalTestApi::class)
class SlotOnElementTest {
    /**
     * On every kind of element, the slot paints like a template shape at [SLOT_MARK]: after a
     * single element's fill, stroke, markers and text and outside its own effects, or as the last
     * child of a group and under the group's effects. The element painted next covers both.
     */
    @Test
    fun top_of_group_paints_like_a_shape_in_its_place() =
        runComposeUiTest {
            var body by mutableStateOf(value = ELEMENTS.values.first())
            setContent {
                Row {
                    Canvas100(svg = document(body = body.replace(oldValue = SLOT_MARK, newValue = ""))) {
                        Slot(
                            key = "s",
                            placement = SlotPlacement.TopOfGroup(id = "tile"),
                            geometry = { SLOT_BOX },
                        ) { Fill(color = SlotBlue) }
                    }
                    TemplateCanvas(
                        svg = document(body = body.replace(oldValue = SLOT_MARK, newValue = SLOT_SHAPE)),
                        tag = "reference",
                    )
                }
            }
            for (element in ELEMENTS) {
                body = element.value
                waitForIdle()
                assertParity(slotted = pixels(tag = "c"), reference = pixels(tag = "reference"), what = element.key)
            }
        }

    /** `TopOfGroup` and `Above` on a single element are one place, so `order` decides, then the declaration. */
    @Test
    fun two_slots_on_one_element_follow_order() =
        runComposeUiTest {
            var topOrder by mutableStateOf(value = 1)
            setContent {
                Canvas100(
                    svg =
                        document(
                            body = ELEMENTS.getValue(key = "masked rect").replace(oldValue = SLOT_MARK, newValue = ""),
                        ),
                ) {
                    Slot(key = "top", placement = SlotPlacement.TopOfGroup(id = "tile"), geometry = {
                        SLOT_BOX
                    }, order = topOrder) { Fill(color = SlotBlue) }
                    Slot(key = "above", placement = SlotPlacement.Above(id = "tile"), geometry = {
                        SLOT_BOX
                    }) { Fill(color = Color.Yellow) }
                }
            }
            val expected = mapOf(1 to SlotBlue, 0 to Color.Yellow, -1 to Color.Yellow)
            for (entry in expected) {
                val color = entry.value
                topOrder = entry.key
                waitForIdle()
                // The parent group is half opaque over white.
                val blended =
                    Color(
                        red = (color.red + 1f) / 2f,
                        green = (color.green + 1f) / 2f,
                        blue =
                            (color.blue + 1f) / 2f,
                    )
                pixels(
                    tag = "c",
                ).assertColorAt(
                    x = 30f,
                    y = 30f,
                    expected = blended,
                    tolerance = TOLERANCE,
                    what = "order $topOrder against 0",
                )
            }
        }

    /**
     * The slot takes the taps on its whole box, the element's own clip included; the
     * element painted over it takes its own, and a tap beside it reaches the slot below.
     */
    @Test
    fun taps_reach_the_slot_and_pass_beside_it() =
        runComposeUiTest {
            val taps = mutableListOf<String>()
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(
                        svg = TAPPED,
                        modifier = Modifier.fillMaxSize(),
                        inputTargets = setOf(element = "next"),
                        onInputTarget = { tap -> taps += tap.id },
                    ) {
                        Slot(key = "under", placement = SlotPlacement.Element(id = "under")) {
                            Box(
                                modifier =
                                    Modifier.fillMaxSize().clickable {
                                        taps +=
                                            "under"
                                    },
                            )
                        }
                        Slot(key = "s", placement = SlotPlacement.TopOfGroup(id = "tile"), geometry = { SLOT_BOX }) {
                            Box(modifier = Modifier.fillMaxSize().clickable { taps += "slot" })
                        }
                    }
                }
            }
            waitForIdle()
            tap(x = 22f, y = 22f)
            tap(x = 55f, y = 55f)
            tap(x = 80f, y = 20f)
            assertEquals(expected = listOf("slot", "next", "under"), actual = taps)
        }

    /**
     * What `<use>` draws again has its slot at the original only, group and single element alike.
     * The `<use>` itself holds a slot like what it draws: a group in its own frame, a single
     * element in its parent's.
     */
    @Test
    fun a_use_copy_has_no_slot_of_the_original() =
        runComposeUiTest {
            setContent {
                Canvas100(svg = DRAWN_TWICE) {
                    Slot(key = "group", placement = SlotPlacement.TopOfGroup(id = "group"), geometry = {
                        SlotGeometry(box = Rect(x = 0f, y = 0f, width = 10f, height = 10f))
                    }) { Fill(color = SlotBlue) }
                    Slot(key = "rect", placement = SlotPlacement.TopOfGroup(id = "rect"), geometry = {
                        SlotGeometry(box = Rect(x = 50f, y = 0f, width = 10f, height = 10f))
                    }) { Fill(color = SlotBlue) }
                    Slot(key = "group use", placement = SlotPlacement.TopOfGroup(id = "group-use"), geometry = {
                        SlotGeometry(box = Rect(x = 20f, y = 0f, width = 10f, height = 10f))
                    }) {
                        Fill(color = SlotBlue)
                    }
                    Slot(key = "rect use", placement = SlotPlacement.TopOfGroup(id = "rect-use"), geometry = {
                        SlotGeometry(box = Rect(x = 70f, y = 50f, width = 10f, height = 10f))
                    }) {
                        Fill(color = SlotBlue)
                    }
                }
            }
            waitForIdle()
            val px = pixels(tag = "c")
            px.assertColorAt(x = 5f, y = 5f, expected = SlotBlue, tolerance = TOLERANCE, what = "slot on the group")
            px.assertColorAt(x = 5f, y = 55f, expected = Color.Red, tolerance = TOLERANCE, what = "copy of the group")
            px.assertColorAt(x = 55f, y = 5f, expected = SlotBlue, tolerance = TOLERANCE, what = "slot on the rect")
            px.assertColorAt(x = 55f, y = 55f, expected = Color.Red, tolerance = TOLERANCE, what = "copy of the rect")
            px.assertColorAt(
                x = 25f,
                y = 55f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "slot on the use of the group",
            )
            px.assertColorAt(
                x = 75f,
                y = 55f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "slot on the use of the rect",
            )
        }

    /** An id that exists but paints nothing and an id that does not exist each say so, once. */
    @Test
    fun an_element_that_is_not_painted_places_nothing_and_warns() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(svg = UNPAINTED, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        for (id in listOf("off", "defined", "nowhere")) {
                            Slot(
                                key = id,
                                placement = SlotPlacement.TopOfGroup(id = id),
                                geometry = { SLOT_BOX },
                            ) { Fill(color = SlotBlue) }
                        }
                    }
                }
            }
            waitForIdle()
            assertEquals(
                expected =
                    listOf(
                        "slot 'off' names element id 'off', which is not in the painted tree; it places nothing",
                        "slot 'defined' names element id 'defined', which is not in the painted tree; it places nothing",
                        "slot 'nowhere' names element id 'nowhere', which does not exist; it places nothing",
                    ),
                actual = issues.map { issue -> issue.message },
            )
        }

    @Test
    fun warnings_wait_in_declaration_order_for_pictures() =
        runComposeUiTest {
            val gate = CompletableDeferred<Unit>()
            val issues = mutableListOf<SvgIssue>()
            val ids = listOf("off", "zulu", "alpha", "november", "bravo", "mike", "charlie", "defined")
            val svg =
                UNPAINTED.replace(
                    oldValue = "</svg>",
                    newValue = """<image href="waiting" width="1" height="1"/></svg>""",
                )
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(
                        svg = svg,
                        modifier = Modifier.fillMaxSize(),
                        assetResolver =
                            AssetResolver {
                                gate.await()
                                null
                            },
                        onIssue = { issues += it },
                    ) {
                        for (id in ids) {
                            Slot(
                                key = id,
                                placement = SlotPlacement.TopOfGroup(id = id),
                                geometry = { SLOT_BOX },
                            ) { Fill(color = SlotBlue) }
                        }
                    }
                }
            }
            waitForIdle()
            assertEquals(expected = emptyList(), actual = issues)
            gate.complete(value = Unit)
            waitForIdle()
            assertEquals(
                expected = ids,
                actual =
                    issues.mapNotNull { issue ->
                        ids.firstOrNull { id -> issue.message.startsWith(prefix = "slot '$id' ") }
                    },
            )
        }
}

private const val TOLERANCE: Float = 3f / 255f

/** Where the slot is expected in the paint order of an element of [ELEMENTS]. */
private const val SLOT_MARK = "{slot}"
private const val SLOT_SHAPE = """<rect x="20" y="20" width="40" height="40" fill="$SLOT_HEX"/>"""
private val SLOT_BOX = SlotGeometry(box = Rect(x = 20f, y = 20f, width = 40f, height = 40f))

private const val PNG =
    "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4z8CAFWEXHbQSACj/P8Fu7N9hAAAAAElFTkSuQmCC"

/** Elements with the id `tile`, by name, each with [SLOT_MARK] where its slot is painted. */
private val ELEMENTS: Map<String, String> =
    mapOf(
        "rect" to
            """<rect id="tile" x="10" y="10" width="40" height="40" fill="#ff0000" stroke="#000000" stroke-width="4"/>{slot}""",
        "masked rect" to
            """<rect id="tile" x="10" y="10" width="40" height="40" fill="#ff0000" mask="url(#fade)"/>{slot}""",
        "rect with every effect" to
            """<rect id="tile" x="10" y="10" width="40" height="40" fill="#ff0000" mask="url(#fade)" filter="url(#blur)"
                clip-path="url(#left)" opacity="0.4" transform="rotate(10)" style="mix-blend-mode:multiply"/>{slot}""",
        "path with markers" to
            """<path id="tile" d="M10 10H50V50" fill="#ff0000" stroke="#000000" stroke-width="4" marker-end="url(#dot)"/>{slot}""",
        "image" to """<image id="tile" x="10" y="10" width="40" height="40" href="$PNG"/>{slot}""",
        "blended image" to
            """<image id="tile" x="10" y="10" width="40" height="40" href="$PNG" style="mix-blend-mode:multiply"/>{slot}""",
        "text" to """<text id="tile" x="10" y="40" font-size="30">Ab<tspan fill="#ff0000">cd</tspan></text>{slot}""",
        "group" to """<g id="tile"><rect x="10" y="10" width="50" height="50" fill="#ff0000"/>{slot}</g>""",
        "group with every effect" to
            """<g id="tile" mask="url(#fade)" clip-path="url(#left)" opacity="0.4" transform="translate(3 3)"><rect
                x="10" y="10" width="50" height="50" fill="#ff0000"/>{slot}</g>""",
    )

/**
 * [body] inside a moved, clipped and half-opaque group, with a green bar painted after it.
 */
private fun document(body: String): String =
    """
    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
      <defs>
        <mask id="fade" maskUnits="userSpaceOnUse" x="0" y="0" width="100" height="100">
          <rect width="100" height="100" fill="#808080"/>
        </mask>
        <filter id="blur"><feGaussianBlur stdDeviation="2"/></filter>
        <clipPath id="left"><rect width="35" height="100"/></clipPath>
        <clipPath id="window"><rect y="25" width="100" height="75"/></clipPath>
        <marker id="dot" markerUnits="userSpaceOnUse" markerWidth="20" markerHeight="20" refX="10" refY="10">
          <rect width="20" height="20" fill="#ff00ff"/>
        </marker>
      </defs>
      <g opacity="0.5" transform="translate(5 0)" clip-path="url(#window)">
        $body
        <rect x="45" width="10" height="100" fill="#00ff00"/>
      </g>
    </svg>
    """

/** `tile`, clipped to a circle, over `under`, with the disc `next` painted after it. */
private const val TAPPED =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <clipPath id="round"><circle cx="40" cy="40" r="20"/></clipPath>
  <rect id="under" width="100" height="100" fill="#888888"/>
  <rect id="tile" x="20" y="20" width="40" height="40" fill="#ff0000" clip-path="url(#round)"/>
  <circle id="next" cx="55" cy="55" r="5" fill="#00ff00"/>
</svg>"""

/** A group and a rect, each drawn again 50 units lower by a `<use>`. */
private const val DRAWN_TWICE =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <g id="group"><rect width="40" height="40" fill="#ff0000"/></g>
  <use id="group-use" href="#group" y="50"/>
  <rect id="rect" x="50" width="40" height="40" fill="#ff0000"/>
  <use id="rect-use" href="#rect" y="50"/>
</svg>"""

private const val UNPAINTED =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <defs><rect id="defined" width="40" height="40"/></defs>
  <rect id="off" width="40" height="40" display="none"/>
</svg>"""

/** Taps the point ([x], [y]) of the 100×100 viewBox on the node tagged `canvas`. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.tap(
    x: Float,
    y: Float,
) {
    onNodeWithTag(testTag = "canvas").performTouchInput {
        click(
            position =
                Offset(
                    x = width * x / 100f,
                    y =
                        height * y / 100f,
                ),
        )
    }
    waitForIdle()
}
