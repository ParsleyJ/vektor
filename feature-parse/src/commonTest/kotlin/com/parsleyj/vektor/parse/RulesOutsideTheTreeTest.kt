package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.LightSource
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

/** Style sheet rules reach the elements that are no nodes of the tree: gradient stops, filter primitives and text runs. */
class RulesOutsideTheTreeTest {
    @Test
    fun `a rule sets the colour and opacity of a stop`() =
        runTest {
            val expected = stops(body = """<stop stop-color="red" stop-opacity=".5"/>""")
            val declarations = "stop-color:red;stop-opacity:.5"
            for (selector in STOP_SELECTORS) {
                assertEquals(
                    expected = expected,
                    actual = stops(body = STOP, sheet = "$selector{$declarations}"),
                    message = selector,
                )
                assertEquals(
                    expected = expected,
                    actual = stops(body = STOP, late = "$selector{$declarations}"),
                    message = "$selector after the gradient",
                )
            }
            for (selector in listOf("rect", ".b", "g > stop", "stop + stop", "linearGradient + stop")) {
                assertEquals(
                    expected = stops(body = "<stop/>"),
                    actual = stops(body = STOP, sheet = "$selector{$declarations}"),
                    message = selector,
                )
            }
        }

    @Test
    fun `the declarations of a stop win as on other elements`() =
        runTest {
            val red = stops(body = """<stop stop-color="red"/>""")
            val cases =
                mapOf(
                    ".a{stop-color:red}" to """<stop class="a" stop-color="blue"/>""",
                    ".a{stop-color:blue}" to """<stop class="a" style="stop-color:red"/>""",
                    ".a{stop-color:red !important}" to """<stop class="a" style="stop-color:blue"/>""",
                    ".a{stop-color:blue !important}" to """<stop class="a" style="stop-color:red !important"/>""",
                    ".a{stop-color:red}stop{stop-color:blue}" to """<stop class="a"/>""",
                    ".a{stop-color:blue}.a{stop-color:red}" to """<stop class="a"/>""",
                    ".a{stop-color:red;stop-color:oops}" to """<stop class="a"/>""",
                )
            for (entry in cases) {
                assertEquals(expected = red, actual = stops(body = entry.value, sheet = entry.key), message = entry.key)
            }
        }

    @Test
    fun `a sibling or first child selector tells two stops apart`() =
        runTest {
            val two = """<stop/><stop offset="1"/>"""
            assertEquals(
                expected = stops(body = """<stop stop-color="red"/><stop offset="1"/>"""),
                actual = stops(body = two, sheet = "stop:first-child{stop-color:red}"),
            )
            assertEquals(
                expected = stops(body = """<stop/><stop offset="1" stop-color="red"/>"""),
                actual = stops(body = two, sheet = "stop+stop{stop-color:red}"),
            )
            assertEquals(
                expected = stops(body = "<stop/>"),
                actual = stops(body = "<title>x</title><stop/>", sheet = "stop:first-child{stop-color:red}"),
            )
        }

    @Test
    fun `currentColor of a stop takes the colour of a rule`() =
        runTest {
            val red = stops(body = """<stop stop-color="red"/>""")
            assertEquals(
                expected = red,
                actual = stops(body = """<stop class="a" stop-color="currentColor"/>""", sheet = ".a{color:red}"),
            )
            assertEquals(
                expected = red,
                actual = stops(body = """<stop class="a"/>""", sheet = ".a{color:red;stop-color:currentColor}"),
            )
            assertEquals(expected = red, actual = stops(body = """<stop style="color:red;stop-color:currentColor"/>"""))
            val expected = gradient(body = """<linearGradient color="red"/>""")
            assertEquals(
                expected = expected.color,
                actual = gradient(body = "<style>linearGradient{color:red}</style><linearGradient/>").color,
            )
            assertEquals(
                expected = expected.color,
                actual = gradient(body = """<radialGradient style="color:red"/>""").color,
            )
        }

    @Test
    fun `an unreadable value in a rule for a stop gives one issue`() =
        runTest {
            val sheet = "<style>stop{stop-color:oops;colour:red}</style>"
            assertEquals(
                expected = listOf(element = "could not parse stop-color: oops; ignoring the declaration"),
                actual =
                    VektorParser
                        .parse(
                            xml = "<svg>$sheet<linearGradient>$STOP</linearGradient></svg>",
                        ).issues
                        .map { it.message },
            )
            assertEquals(
                expected = listOf(element = "could not parse stop-color: oops; ignoring the declaration"),
                actual =
                    VektorParser
                        .parse(
                            xml = "<svg><linearGradient>$STOP</linearGradient>$sheet</svg>",
                        ).issues
                        .map { it.message },
            )
        }

    @Test
    fun `a rule sets the colours of a filter primitive`() =
        runTest {
            val light = "<fePointLight/>"
            val forms =
                mapOf(
                    """<feFlood flood-color="red" flood-opacity=".5"/>""" to "<feFlood/>",
                    """<feDropShadow flood-color="red" flood-opacity=".5"/>""" to "<feDropShadow/>",
                    """<feDiffuseLighting lighting-color="red">$light</feDiffuseLighting>""" to
                        "<feDiffuseLighting>$light</feDiffuseLighting>",
                    """<feSpecularLighting lighting-color="red">$light</feSpecularLighting>""" to
                        "<feSpecularLighting>$light</feSpecularLighting>",
                )
            val declarations = "flood-color:red;flood-opacity:.5;lighting-color:red"
            for (entry in forms) {
                val tag =
                    entry.value
                        .substringAfter(delimiter = '<')
                        .substringBefore(delimiter = '/')
                        .substringBefore(delimiter = '>')
                val expected = primitives(body = "<filter>${entry.key}</filter>")
                assertNotEquals(illegal = primitives(body = "<filter>${entry.value}</filter>"), actual = expected)
                for (selector in listOf(tag, "filter > $tag", "g $tag", "feOffset + $tag")) {
                    val filter = "<g><filter><feOffset/>${entry.value}</filter></g>"
                    assertEquals(
                        expected = expected,
                        actual = primitives(body = "<style>$selector{$declarations}</style>$filter").drop(n = 1),
                        message = selector,
                    )
                }
                val styled = entry.value.replaceFirst(oldValue = tag, newValue = "$tag style=\"$declarations\"")
                assertEquals(
                    expected = expected,
                    actual = primitives(body = "<filter>$styled</filter>"),
                    message = styled,
                )
            }
        }

    @Test
    fun `a rule sets the style of a text run`() =
        runTest {
            val expected = runs(body = """<tspan fill="red">x</tspan>""")
            for (selector in listOf("tspan", ".a", "text > tspan", "svg .a", "tspan:first-child")) {
                assertEquals(
                    expected = expected,
                    actual = runs(body = """<tspan class="a">x</tspan>""", sheet = "$selector{fill:red}"),
                    message = selector,
                )
            }
            assertEquals(
                expected = runs(body = """<textPath fill="red">x</textPath>"""),
                actual = runs(body = "<textPath>x</textPath>", sheet = "textPath{fill:red}"),
            )
            assertEquals(
                expected = runs(body = """<tspan><tspan fill="red">x</tspan></tspan><tspan fill="blue">y</tspan>"""),
                actual =
                    runs(
                        body = "<tspan><tspan>x</tspan></tspan><tspan>y</tspan>",
                        sheet = "tspan tspan{fill:red}text > tspan + tspan{fill:blue}",
                    ),
            )
        }

    /** The stops of a gradient that holds [body], with currentColor left as it is. */
    private suspend fun stops(
        body: String,
        sheet: String = "",
        late: String = "",
    ): List<Any> {
        val group = """<g id="g"><defs><linearGradient id="l">$body</linearGradient></defs></g>"""
        return gradient(body = "<style>$sheet</style>$group<style>$late</style>").stops
    }

    private suspend fun gradient(body: String): SvgGradient =
        assertIs<SvgGradient>(
            value =
                nodes(body = body).first {
                    it is SvgGradient
                },
        )

    private suspend fun primitives(body: String): List<FilterPrimitive> =
        assertIs<SvgFilter>(value = nodes(body = body).first { it is SvgFilter }).primitives.toList()

    private suspend fun runs(
        body: String,
        sheet: String = "",
    ): List<SvgTextRun> =
        assertIs<SvgText>(value = nodes(body = "<style>$sheet</style><text>$body</text>").last()).runs.toList()

    private suspend fun nodes(body: String): List<SvgNode> =
        descendants(node = VektorParser.parse(xml = "<svg>$body</svg>").doc.root)
}

private const val STOP = """<stop class="a" id="s" data-x="1"/>"""

private val STOP_SELECTORS =
    listOf(
        "stop",
        ".a",
        "#s",
        "[data-x]",
        "stop:first-child",
        "linearGradient stop",
        "linearGradient > .a",
        "#g .a",
        "#l > .a",
        "svg g defs linearGradient stop",
    )

private fun descendants(node: SvgNode): List<SvgNode> =
    if (node is SvgContainer) {
        listOf(element = node) + node.children.flatMap(transform = ::descendants)
    } else {
        listOf(element = node)
    }
