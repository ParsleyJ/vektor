package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.LightSource
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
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
            val expected = stops("""<stop stop-color="red" stop-opacity=".5"/>""")
            val declarations = "stop-color:red;stop-opacity:.5"
            for (selector in STOP_SELECTORS) {
                assertEquals(expected, stops(STOP, sheet = "$selector{$declarations}"), selector)
                assertEquals(expected, stops(STOP, late = "$selector{$declarations}"), "$selector after the gradient")
            }
            for (selector in listOf("rect", ".b", "g > stop", "stop + stop", "linearGradient + stop")) {
                assertEquals(stops("<stop/>"), stops(STOP, sheet = "$selector{$declarations}"), selector)
            }
        }

    @Test
    fun `the declarations of a stop win as on other elements`() =
        runTest {
            val red = stops("""<stop stop-color="red"/>""")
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
                assertEquals(red, stops(entry.value, sheet = entry.key), entry.key)
            }
        }

    @Test
    fun `a sibling or first child selector tells two stops apart`() =
        runTest {
            val two = """<stop/><stop offset="1"/>"""
            assertEquals(stops("""<stop stop-color="red"/><stop offset="1"/>"""), stops(two, sheet = "stop:first-child{stop-color:red}"))
            assertEquals(stops("""<stop/><stop offset="1" stop-color="red"/>"""), stops(two, sheet = "stop+stop{stop-color:red}"))
            assertEquals(stops("<stop/>"), stops("<title>x</title><stop/>", sheet = "stop:first-child{stop-color:red}"))
        }

    @Test
    fun `currentColor of a stop takes the colour of a rule`() =
        runTest {
            val red = stops("""<stop stop-color="red"/>""")
            assertEquals(red, stops("""<stop class="a" stop-color="currentColor"/>""", sheet = ".a{color:red}"))
            assertEquals(red, stops("""<stop class="a"/>""", sheet = ".a{color:red;stop-color:currentColor}"))
            assertEquals(red, stops("""<stop style="color:red;stop-color:currentColor"/>"""))
            val expected = gradient("""<linearGradient color="red"/>""")
            assertEquals(expected.color, gradient("<style>linearGradient{color:red}</style><linearGradient/>").color)
            assertEquals(expected.color, gradient("""<radialGradient style="color:red"/>""").color)
        }

    @Test
    fun `an unreadable value in a rule for a stop gives one issue`() =
        runTest {
            val sheet = "<style>stop{stop-color:oops;colour:red}</style>"
            assertEquals(
                listOf("could not parse stop-color: oops; ignoring the declaration"),
                VektorParser.parse("<svg>$sheet<linearGradient>$STOP</linearGradient></svg>").issues.map { it.message },
            )
            assertEquals(
                listOf("could not parse stop-color: oops; ignoring the declaration"),
                VektorParser.parse("<svg><linearGradient>$STOP</linearGradient>$sheet</svg>").issues.map { it.message },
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
                        .substringAfter('<')
                        .substringBefore('/')
                        .substringBefore('>')
                val expected = primitives("<filter>${entry.key}</filter>")
                assertNotEquals(primitives("<filter>${entry.value}</filter>"), expected)
                for (selector in listOf(tag, "filter > $tag", "g $tag", "feOffset + $tag")) {
                    val filter = "<g><filter><feOffset/>${entry.value}</filter></g>"
                    assertEquals(expected, primitives("<style>$selector{$declarations}</style>$filter").drop(1), selector)
                }
                val styled = entry.value.replaceFirst(tag, "$tag style=\"$declarations\"")
                assertEquals(expected, primitives("<filter>$styled</filter>"), styled)
            }
        }

    @Test
    fun `a rule sets the style of a text run`() =
        runTest {
            val expected = runs("""<tspan fill="red">x</tspan>""")
            for (selector in listOf("tspan", ".a", "text > tspan", "svg .a", "tspan:first-child")) {
                assertEquals(expected, runs("""<tspan class="a">x</tspan>""", "$selector{fill:red}"), selector)
            }
            assertEquals(runs("""<textPath fill="red">x</textPath>"""), runs("<textPath>x</textPath>", "textPath{fill:red}"))
            assertEquals(
                runs("""<tspan><tspan fill="red">x</tspan></tspan><tspan fill="blue">y</tspan>"""),
                runs("<tspan><tspan>x</tspan></tspan><tspan>y</tspan>", "tspan tspan{fill:red}text > tspan + tspan{fill:blue}"),
            )
        }

    /** The stops of a gradient that holds [body], with currentColor left as it is. */
    private suspend fun stops(
        body: String,
        sheet: String = "",
        late: String = "",
    ): List<Any> {
        val group = """<g id="g"><defs><linearGradient id="l">$body</linearGradient></defs></g>"""
        return gradient("<style>$sheet</style>$group<style>$late</style>").stops
    }

    private suspend fun gradient(body: String): SvgGradient = assertIs<SvgGradient>(nodes(body).first { it is SvgGradient })

    private suspend fun primitives(body: String): List<FilterPrimitive> =
        assertIs<SvgFilter>(nodes(body).first { it is SvgFilter }).primitives.toList()

    private suspend fun runs(
        body: String,
        sheet: String = "",
    ): List<SvgTextRun> = assertIs<SvgText>(nodes("<style>$sheet</style><text>$body</text>").last()).runs.toList()

    private suspend fun nodes(body: String): List<SvgNode> = descendants(VektorParser.parse("<svg>$body</svg>").doc.root)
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
        listOf(node) + node.children.flatMap(::descendants)
    } else {
        listOf(node)
    }
