package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.SvgIssue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * What `Vektor` with SVG text shows and reports when the text changes. Until the new text is
 * parsed the previous drawing stays, and no slot is reported for not fitting it.
 */
@OptIn(ExperimentalTestApi::class)
internal class TextChangeTest {
    @Test
    fun `a slot added with a text appears with it and is created once`() =
        runComposeUiTest {
            var template by mutableStateOf(Template(EMPTY, "right"))
            val issues = mutableListOf<SvgIssue>()
            var created = 0
            setContent {
                Canvas {
                    val shown = template
                    Vektor(shown.text, Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        if (shown.text != EMPTY) {
                            Slot(key = "s", placement = SlotPlacement.Element(shown.target)) {
                                remember { created++ }
                                Fill(SlotBlue)
                            }
                        }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            template = Template(GREEN, "right")
            assertEquals(listOf(NO_SLOT_ON_WHITE, SLOT_ON_GREEN), frames().distinct())
            assertEquals(emptyList(), issues.map { it.message })
            assertEquals(1, created, "creations of the slot's state")
        }

    @Test
    fun `a slot whose element the new text does not have either warns once and only after the parse`() =
        runComposeUiTest {
            var text by mutableStateOf(RED)
            var target by mutableStateOf("left")
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Canvas {
                    Vektor(text, Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        Slot(key = "s", placement = SlotPlacement.Element(target)) { Fill(SlotBlue) }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            text = GREEN
            target = "elsewhere"
            assertEquals(listOf("red, slot nowhere"), frames(1))
            assertEquals(emptyList(), issues.map { it.message }, "issues on the previous drawing")
            assertEquals(listOf("green, slot nowhere"), frames().distinct())
            assertEquals(listOf(missing("s", "elsewhere")), issues.map { it.message })
        }

    @Test
    fun `texts that change on every frame give no warning and end with the last one`() =
        runComposeUiTest {
            var template by mutableStateOf(Template(RED, "left"))
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Canvas {
                    val shown = template
                    Vektor(shown.text, Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        Slot(key = "s", placement = SlotPlacement.Element(shown.target)) { Fill(SlotBlue) }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            repeat(3) {
                template = Template(GREEN, "right")
                frames(1)
                template = Template(RED, "left")
                frames(1)
            }
            assertEquals(SLOT_ON_RED, frames().last())
            assertEquals(emptyList(), issues.map { it.message })
        }

    @Test
    fun `a document inside a slot reports its own slots while the outer text is not parsed yet`() =
        runComposeUiTest {
            var text by mutableStateOf(RED)
            val inner = VektorParser.parse(RED).doc
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Canvas {
                    val shown = text
                    Vektor(shown, Modifier.fillMaxSize()) {
                        Slot(key = "outer", placement = SlotPlacement.Element("left")) {
                            Vektor(inner, Modifier.fillMaxSize(), onIssue = { issues += it }) {
                                if (shown != RED) {
                                    Slot(key = "inner", placement = SlotPlacement.Element("elsewhere")) { Fill(SlotBlue) }
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            text = RED.replace("#ff0000", "#00ff00")
            assertEquals(listOf("red, slot nowhere"), frames(1))
            assertEquals(listOf(missing("inner", "elsewhere")), issues.map { it.message }, "issues on the previous outer drawing")
            assertEquals("green, slot nowhere", frames().last())
            assertEquals(listOf(missing("inner", "elsewhere")), issues.map { it.message })
        }

    @Test
    fun `slots that change without the text apply on the next frame`() =
        runComposeUiTest {
            var target by mutableStateOf("left")
            setContent {
                Canvas {
                    Vektor(BOTH, Modifier.fillMaxSize()) {
                        Slot(key = "s", placement = SlotPlacement.Element(target)) { Fill(SlotBlue) }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            assertEquals(listOf(SLOT_ON_RED), frames(1))
            target = "right"
            assertEquals(listOf("red, slot right"), frames(1))
        }

    @Test
    fun `a change of strict alone keeps the drawing and its slot on every frame`() =
        runComposeUiTest {
            var isStrict by mutableStateOf(value = false)
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Canvas {
                    Vektor(RED, Modifier.fillMaxSize(), strict = isStrict, onIssue = { issues += it }) {
                        Slot(key = "s", placement = SlotPlacement.Element("left")) { Fill(SlotBlue) }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            isStrict = true
            assertEquals(listOf(SLOT_ON_RED), frames().distinct())
            assertEquals(emptyList(), issues.map { it.message })
        }

    @Test
    fun `the state of a slot survives an edit of the text that keeps its element`() =
        runComposeUiTest {
            var text by mutableStateOf(RED)
            var created = 0
            setContent {
                Canvas {
                    Vektor(text, Modifier.fillMaxSize()) {
                        Slot(key = "s", placement = SlotPlacement.Element("left")) {
                            remember { created++ }
                            Fill(SlotBlue)
                        }
                    }
                }
            }
            waitForIdle()
            text = BOTH
            waitForIdle()
            text = RED.replace("#ff0000", "#00ff00")
            waitForIdle()
            assertEquals(1, created, "creations of the slot's state")
            assertEquals("green, slot left", frame())
        }

    @Test
    fun `the issues of a parse come once`() =
        runComposeUiTest {
            var template by mutableStateOf(Template(RED, "left"))
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Canvas {
                    val shown = template
                    Vektor(shown.text, Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        Slot(key = "s", placement = SlotPlacement.Element(shown.target)) { Fill(SlotBlue) }
                    }
                }
            }
            waitForIdle()
            template = Template(GREEN.replace("</svg>", "<foreignObject/></svg>"), "right")
            waitForIdle()
            template = template.copy(target = "elsewhere")
            waitForIdle()
            template = template.copy(target = "right")
            waitForIdle()
            assertEquals(1, issues.count { "foreignObject" in it.message }, "issues of the parse in ${issues.map { it.message }}")
        }

    @Test
    fun `a text that fails in strict mode throws and leaves the previous drawing`() =
        runComposeUiTest {
            var text by mutableStateOf(RED)
            setContent {
                Canvas {
                    Vektor(text, Modifier.fillMaxSize(), strict = true) {
                        Slot(key = "s", placement = SlotPlacement.Element("left")) { Fill(SlotBlue) }
                    }
                }
            }
            waitForIdle()
            text = "<notsvg/>"
            assertFailsWith<IllegalArgumentException> { waitForIdle() }
            assertEquals(SLOT_ON_RED, frame())
        }
}

/** An SVG text and the id of the element its slot is on. */
private data class Template(
    val text: String,
    val target: String,
)

/** The warning for the slot with [key] on [element], which its document does not have. */
private fun missing(
    key: String,
    element: String,
): String = "slot '$key' names element id '$element', which does not exist; it places nothing"

/** What each of the next [count] frames shows; see [frame]. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.frames(count: Int = 6): List<String> =
    List(count) {
        mainClock.advanceTimeByFrame()
        frame()
    }

/** The colour of the template on screen and the side its blue slot is on. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.frame(): String {
    val image = pixels(CANVAS)
    val template = listOf("red" to Color.Red, "green" to Color.Green, "white" to Color.White).filter { image.isAt(50f, it.second) }
    val slot = listOf("left" to 20f, "right" to 80f).filter { image.isAt(it.second, SlotBlue) }
    return template.joinToString { it.first } + ", slot " + slot.joinToString { it.first }.ifEmpty { "nowhere" }
}

private fun PixelMap.isAt(
    x: Float,
    color: Color,
): Boolean = channelDelta(at(x, 50f), color) <= TOLERANCE

/** A white 100.dp square tagged [CANVAS] around [content]. */
@Composable
private fun Canvas(content: @Composable () -> Unit) {
    Box(Modifier.size(100.dp).testTag(CANVAS).background(Color.White)) { content() }
}

private const val CANVAS = "c"

private const val TOLERANCE = 0.05f

private const val SLOT_ON_RED = "red, slot left"

private const val SLOT_ON_GREEN = "green, slot right"

private const val NO_SLOT_ON_WHITE = "white, slot nowhere"

private const val LEFT = """<rect id="left" y="30" width="40" height="40"/>"""

private const val RIGHT = """<rect id="right" x="60" y="30" width="40" height="40"/>"""

private const val SVG = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">"""

/** A red template whose only element with an id is on the left. */
private const val RED = """$SVG<rect width="100" height="100" fill="#ff0000"/>$LEFT</svg>"""

/** A green template whose only element with an id is on the right. */
private const val GREEN = """$SVG<rect width="100" height="100" fill="#00ff00"/>$RIGHT</svg>"""

/** A red template with both elements. */
private const val BOTH = """$SVG<rect width="100" height="100" fill="#ff0000"/>$RIGHT$LEFT</svg>"""

private const val EMPTY = "$SVG</svg>"
