package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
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
            val expected = tile("""<g fill="red"><rect width="2" height="2" fill="red" transform="scale(2)"/></g>""")
            val content = """<g class="a"><rect class="a" width="1" height="1"/></g>"""
            for (rect in listOf("rect", ".a .a", "#p rect", "pattern > g > rect", "defs pattern rect:first-child", "[width]")) {
                val sheet = "g{fill:red}$rect{fill:red;width:2px;height:2px;transform:scale(2)}"
                assertEquals(expected, tile(content, sheet = sheet), rect)
                assertEquals(expected, tile(content, late = sheet), "$rect after the pattern")
            }
            assertEquals(tile(content), tile(content, sheet = "g + rect, pattern > rect, .b{fill:red}"))
        }

    @Test
    fun theDeclarationsOfPatternContentWinAsOnOtherElements() =
        runTest {
            val red = tile("""<rect fill="red"/>""")
            assertEquals(red, tile("""<rect class="a" fill="blue"/>""", sheet = ".a{fill:red}"))
            assertEquals(red, tile("""<rect class="a" style="fill:red"/>""", sheet = ".a{fill:blue}"))
            assertEquals(red, tile("""<rect class="a" style="fill:blue"/>""", sheet = ".a{fill:red !important}"))
            assertEquals(red, tile("""<rect class="a"/>""", sheet = "rect{fill:blue}", late = "rect{fill:red}"))
        }

    @Test
    fun aRuleReachesAPatternInAPattern() =
        runTest {
            val inner = """<pattern id="q" width="1" height="1"><rect width="1" height="1"/></pattern>"""
            val expected = tile("""<pattern id="q" width="1" height="1"><rect width="1" height="1" fill="red"/></pattern>""")
            assertEquals(expected, tile(inner, sheet = "#p #q rect{fill:red}"))
        }

    @Test
    fun conditionalAttributesCountInPatternContent() =
        runTest {
            val rect = """<rect width="1" height="1"/>"""
            assertEquals(tile(rect), tile("""<circle systemLanguage="it"/>$rect"""))
            assertEquals(
                tile("<g>$rect</g>"),
                tile("""<switch><circle systemLanguage="it"/>$rect<circle/></switch>"""),
            )
        }

    @Test
    fun patternContentKeepsItsDataAttributes() =
        runTest {
            val shapes = pattern("""<g data-a="1"><rect data-b="2"/></g>""").tile
            assertEquals(mapOf("a" to "1"), shapes.single().data.toMap())
            assertNotEquals(tile("<g><rect/></g>"), describe(shapes))
        }
}

/** What the tile holds, without node ids, which differ in every parse. */
private suspend fun tile(
    content: String,
    sheet: String = "",
    late: String = "",
): String = describe(pattern(content, sheet, late).tile)

private suspend fun pattern(
    content: String,
    sheet: String = "",
    late: String = "",
): SvgPattern {
    val pattern = """<defs><pattern id="p" width="9" height="9">$content</pattern></defs>"""
    val doc = VektorParser.parse("<svg><style>$sheet</style>$pattern<style>$late</style></svg>").doc
    return assertIs<SvgPattern>(doc.getElementById("p").let(::assertNotNull))
}

private fun describe(nodes: List<SvgNode>): String = nodes.toString().replace(NODE_ID, "")

private val NODE_ID = Regex("""NodeId\([^)]*\)""")
