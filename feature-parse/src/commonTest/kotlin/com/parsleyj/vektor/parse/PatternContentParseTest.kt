package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

/** The content of a `<pattern>` is read like the rest of the document: style sheet rules, conditional attributes, `data-*`. */
class PatternContentParseTest {
    @Test
    fun aRuleStylesPatternContent() =
        runTest {
            val expected =
                tile(content = """<g fill="red"><rect width="2" height="2" fill="red" transform="scale(2)"/></g>""")
            val content = """<g class="a"><rect class="a" width="1" height="1"/></g>"""
            for (rect in listOf(
                "rect",
                ".a .a",
                "#p rect",
                "pattern > g > rect",
                "defs pattern rect:first-child",
                "[width]",
            )) {
                val sheet = "g{fill:red}$rect{fill:red;width:2px;height:2px;transform:scale(2)}"
                assertEquals(expected = expected, actual = tile(content = content, sheet = sheet), message = rect)
                assertEquals(
                    expected = expected,
                    actual = tile(content = content, late = sheet),
                    message = "$rect after the pattern",
                )
            }
            assertEquals(
                expected = tile(content = content),
                actual = tile(content = content, sheet = "g + rect, pattern > rect, .b{fill:red}"),
            )
        }

    @Test
    fun theDeclarationsOfPatternContentWinAsOnOtherElements() =
        runTest {
            val red = tile(content = """<rect fill="red"/>""")
            assertEquals(
                expected = red,
                actual = tile(content = """<rect class="a" fill="blue"/>""", sheet = ".a{fill:red}"),
            )
            assertEquals(
                expected = red,
                actual = tile(content = """<rect class="a" style="fill:red"/>""", sheet = ".a{fill:blue}"),
            )
            assertEquals(
                expected = red,
                actual = tile(content = """<rect class="a" style="fill:blue"/>""", sheet = ".a{fill:red !important}"),
            )
            assertEquals(
                expected = red,
                actual = tile(content = """<rect class="a"/>""", sheet = "rect{fill:blue}", late = "rect{fill:red}"),
            )
        }

    @Test
    fun aRuleReachesAPatternInAPattern() =
        runTest {
            val inner = """<pattern id="q" width="1" height="1"><rect width="1" height="1"/></pattern>"""
            val expected =
                tile(
                    content = """<pattern id="q" width="1" height="1"><rect width="1" height="1" fill="red"/></pattern>""",
                )
            assertEquals(expected = expected, actual = tile(content = inner, sheet = "#p #q rect{fill:red}"))
        }

    @Test
    fun conditionalAttributesCountInPatternContent() =
        runTest {
            val rect = """<rect width="1" height="1"/>"""
            assertEquals(
                expected = tile(content = rect),
                actual = tile(content = """<circle systemLanguage="it"/>$rect"""),
            )
            assertEquals(
                expected = tile(content = "<g>$rect</g>"),
                actual = tile(content = """<switch><circle systemLanguage="it"/>$rect<circle/></switch>"""),
            )
        }

    @Test
    fun patternContentKeepsItsDataAttributes() =
        runTest {
            val shapes = pattern(content = """<g data-a="1"><rect data-b="2"/></g>""").tile
            assertEquals(expected = mapOf(pair = "a" to "1"), actual = shapes.single().data.toMap())
            assertNotEquals(illegal = tile(content = "<g><rect/></g>"), actual = describe(nodes = shapes))
        }
}

/** What the tile holds, without node ids, which differ in every parse. */
private suspend fun tile(
    content: String,
    sheet: String = "",
    late: String = "",
): String = describe(nodes = pattern(content = content, sheet = sheet, late = late).tile)

private suspend fun pattern(
    content: String,
    sheet: String = "",
    late: String = "",
): SvgPattern {
    val pattern = """<defs><pattern id="p" width="9" height="9">$content</pattern></defs>"""
    val doc = VektorParser.parse(xml = "<svg><style>$sheet</style>$pattern<style>$late</style></svg>").doc
    return assertIs<SvgPattern>(value = doc.getElementById(svgId = "p").let(block = ::assertNotNull))
}

private fun describe(nodes: List<SvgNode>): String = nodes.toString().replace(regex = NODE_ID, replacement = "")

private val NODE_ID = Regex(pattern = """NodeId\([^)]*\)""")
