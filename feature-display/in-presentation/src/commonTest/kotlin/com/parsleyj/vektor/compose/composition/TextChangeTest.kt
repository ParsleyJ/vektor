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
import com.parsleyj.vektor.compose.TestVektorParser
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.document.SvgIssue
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
            var template by mutableStateOf(value = Template(text = EMPTY, target = "right"))
            val issues = mutableListOf<SvgIssue>()
            var created = 0
            setContent {
                Canvas {
                    val shown = template
                    Vektor(svg = shown.text, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        if (shown.text != EMPTY) {
                            Slot(key = "s", placement = SlotPlacement.Element(id = shown.target)) {
                                remember { created++ }
                                Fill(color = SlotBlue)
                            }
                        }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            template = Template(text = GREEN, target = "right")
            assertEquals(expected = listOf(NO_SLOT_ON_WHITE, SLOT_ON_GREEN), actual = frames().distinct())
            assertEquals(expected = emptyList(), actual = issues.map { it.message })
            assertEquals(expected = 1, actual = created, message = "creations of the slot's state")
        }

    @Test
    fun `a slot whose element the new text does not have either warns once and only after the parse`() =
        runComposeUiTest {
            var text by mutableStateOf(value = RED)
            var target by mutableStateOf(value = "left")
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Canvas {
                    Vektor(svg = text, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        Slot(key = "s", placement = SlotPlacement.Element(id = target)) { Fill(color = SlotBlue) }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            text = GREEN
            target = "elsewhere"
            assertEquals(expected = listOf(element = "red, slot nowhere"), actual = frames(count = 1))
            assertEquals(
                expected = emptyList(),
                actual = issues.map { it.message },
                message = "issues on the previous drawing",
            )
            assertEquals(expected = listOf(element = "green, slot nowhere"), actual = frames().distinct())
            assertEquals(
                expected = listOf(element = missing(key = "s", element = "elsewhere")),
                actual = issues.map { it.message },
            )
        }

    @Test
    fun `texts that change on every frame give no warning and end with the last one`() =
        runComposeUiTest {
            var template by mutableStateOf(value = Template(text = RED, target = "left"))
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Canvas {
                    val shown = template
                    Vektor(svg = shown.text, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        Slot(key = "s", placement = SlotPlacement.Element(id = shown.target)) { Fill(color = SlotBlue) }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            repeat(times = 3) {
                template = Template(text = GREEN, target = "right")
                frames(count = 1)
                template = Template(text = RED, target = "left")
                frames(count = 1)
            }
            assertEquals(expected = SLOT_ON_RED, actual = frames().last())
            assertEquals(expected = emptyList(), actual = issues.map { it.message })
        }

    @Test
    fun `a document inside a slot reports its own slots while the outer text is not parsed yet`() =
        runComposeUiTest {
            var text by mutableStateOf(value = RED)
            val inner = TestVektorParser.parse(xml = RED).doc
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Canvas {
                    val shown = text
                    Vektor(svg = shown, modifier = Modifier.fillMaxSize()) {
                        Slot(key = "outer", placement = SlotPlacement.Element(id = "left")) {
                            Vektor(document = inner, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                                if (shown != RED) {
                                    Slot(
                                        key = "inner",
                                        placement = SlotPlacement.Element(id = "elsewhere"),
                                    ) { Fill(color = SlotBlue) }
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            text = RED.replace(oldValue = "#ff0000", newValue = "#00ff00")
            assertEquals(expected = listOf(element = "red, slot nowhere"), actual = frames(count = 1))
            assertEquals(
                expected =
                    listOf(
                        element = missing(key = "inner", element = "elsewhere"),
                    ),
                actual =
                    issues.map {
                        it.message
                    },
                message = "issues on the previous outer drawing",
            )
            assertEquals(expected = "green, slot nowhere", actual = frames().last())
            assertEquals(
                expected =
                    listOf(
                        element = missing(key = "inner", element = "elsewhere"),
                    ),
                actual =
                    issues.map {
                        it.message
                    },
            )
        }

    @Test
    fun `slots that change without the text apply on the next frame`() =
        runComposeUiTest {
            var target by mutableStateOf(value = "left")
            setContent {
                Canvas {
                    Vektor(svg = BOTH, modifier = Modifier.fillMaxSize()) {
                        Slot(key = "s", placement = SlotPlacement.Element(id = target)) { Fill(color = SlotBlue) }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            assertEquals(expected = listOf(element = SLOT_ON_RED), actual = frames(count = 1))
            target = "right"
            assertEquals(expected = listOf(element = "red, slot right"), actual = frames(count = 1))
        }

    @Test
    fun `a change of strict alone keeps the drawing and its slot on every frame`() =
        runComposeUiTest {
            var isStrict by mutableStateOf(value = false)
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Canvas {
                    Vektor(
                        svg = RED,
                        modifier = Modifier.fillMaxSize(),
                        strict = isStrict,
                        onIssue = { issues += it },
                    ) {
                        Slot(key = "s", placement = SlotPlacement.Element(id = "left")) { Fill(color = SlotBlue) }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            isStrict = true
            assertEquals(expected = listOf(element = SLOT_ON_RED), actual = frames().distinct())
            assertEquals(expected = emptyList(), actual = issues.map { it.message })
        }

    @Test
    fun `the state of a slot survives an edit of the text that keeps its element`() =
        runComposeUiTest {
            var text by mutableStateOf(value = RED)
            var created = 0
            setContent {
                Canvas {
                    Vektor(svg = text, modifier = Modifier.fillMaxSize()) {
                        Slot(key = "s", placement = SlotPlacement.Element(id = "left")) {
                            remember { created++ }
                            Fill(color = SlotBlue)
                        }
                    }
                }
            }
            waitForIdle()
            text = BOTH
            waitForIdle()
            text = RED.replace(oldValue = "#ff0000", newValue = "#00ff00")
            waitForIdle()
            assertEquals(expected = 1, actual = created, message = "creations of the slot's state")
            assertEquals(expected = "green, slot left", actual = frame())
        }

    @Test
    fun `the issues of a parse come once`() =
        runComposeUiTest {
            var template by mutableStateOf(value = Template(text = RED, target = "left"))
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Canvas {
                    val shown = template
                    Vektor(svg = shown.text, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        Slot(key = "s", placement = SlotPlacement.Element(id = shown.target)) { Fill(color = SlotBlue) }
                    }
                }
            }
            waitForIdle()
            template =
                Template(
                    text = GREEN.replace(oldValue = "</svg>", newValue = "<foreignObject/></svg>"),
                    target = "right",
                )
            waitForIdle()
            template = template.copy(target = "elsewhere")
            waitForIdle()
            template = template.copy(target = "right")
            waitForIdle()
            assertEquals(
                expected = 1,
                actual =
                    issues.count {
                        "foreignObject" in it.message
                    },
                message = "issues of the parse in ${issues.map { it.message }}",
            )
        }

    @Test
    fun `a text that fails in strict mode throws and leaves the previous drawing`() =
        runComposeUiTest {
            var text by mutableStateOf(value = RED)
            setContent {
                Canvas {
                    Vektor(svg = text, modifier = Modifier.fillMaxSize(), strict = true) {
                        Slot(key = "s", placement = SlotPlacement.Element(id = "left")) { Fill(color = SlotBlue) }
                    }
                }
            }
            waitForIdle()
            text = "<notsvg/>"
            assertFailsWith<IllegalArgumentException> { waitForIdle() }
            assertEquals(expected = SLOT_ON_RED, actual = frame())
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
    List(size = count) {
        mainClock.advanceTimeByFrame()
        frame()
    }

/** The colour of the template on screen and the side its blue slot is on. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.frame(): String {
    val image = pixels(tag = CANVAS)
    val template =
        listOf("red" to Color.Red, "green" to Color.Green, "white" to Color.White).filter {
            image.isAt(x = 50f, color = it.second)
        }
    val slot = listOf("left" to 20f, "right" to 80f).filter { image.isAt(x = it.second, color = SlotBlue) }
    return template.joinToString { it.first } + ", slot " + slot.joinToString { it.first }.ifEmpty { "nowhere" }
}

private fun PixelMap.isAt(
    x: Float,
    color: Color,
): Boolean = channelDelta(a = at(x = x, y = 50f), b = color) <= TOLERANCE

/** A white 100.dp square tagged [CANVAS] around [content]. */
@Composable
private fun Canvas(content: @Composable () -> Unit) {
    Box(modifier = Modifier.size(size = 100.dp).testTag(tag = CANVAS).background(color = Color.White)) { content() }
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
