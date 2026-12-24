package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.style.Style
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Which elements a selector with several steps matches. */
class SelectorMatchingTest {
    @Test
    fun `descendant and child steps mix`() =
        runTest {
            for (entry in MATCHES) {
                val drawing = "<svg><style>${entry.key}{fill:red}</style>$TREE</svg>"
                val filled = listOf("top", "mid", "low", "next").filter { style(drawing, it).fill != null }
                assertEquals(entry.value, filled.joinToString(" "), entry.key)
            }
        }

    /** The steps fit the nested groups in more ways than can be tried one by one. */
    @Test
    fun `a selector with many steps is matched in a deep tree`() =
        runTest {
            val steps = List(60) { "g" }
            for (selector in listOf(steps.joinToString(" "), steps.chunked(2).joinToString(" ") { it.joinToString(" > ") })) {
                val sheet = "<style>.a $selector rect{fill:red}g $selector rect{stroke:red}</style>"
                val drawing = "<svg>$sheet${"<g>".repeat(200)}<rect id=\"r\"/>${"</g>".repeat(200)}</svg>"
                assertEquals(style("""<svg><rect id="r" stroke="red"/></svg>""", "r"), style(drawing, "r"), selector)
            }
        }

    private suspend fun style(
        drawing: String,
        id: String,
    ): Style = assertIs<SvgRect>(VektorParser.parse(drawing).doc.getElementById(id)).style
}

private const val TREE =
    """<g class="a"><g class="b"><g class="a"><rect id="top"/><g class="c"><rect id="mid"/><g class="b"><g class="c">
       <rect id="low"/><rect id="next"/></g></g></g></g></g></g>"""

/** Selectors, and the ids of the elements in [TREE] that they match. */
private val MATCHES =
    mapOf(
        ".a rect" to "top mid low next",
        ".a > rect" to "top",
        ".c > rect" to "mid low next",
        ".b > .c > rect" to "low next",
        ".a > .c > rect" to "mid",
        ".b .a > .c rect" to "mid low next",
        ".a > .b .c > rect" to "mid low next",
        ".a .b > .c > rect" to "low next",
        ".b > .a .b > .c rect" to "low next",
        ".b > .a > .c > .b > .c > rect" to "low next",
        ".c > .b .a rect" to "",
        ".a > .b > .c rect" to "",
        "svg > .a > .b > .a > rect" to "top",
        "svg > .b rect" to "",
        ".a > .c > rect + rect" to "",
        ".b > .c > rect + rect" to "next",
        ".a .c .c > rect:first-child" to "low",
    )
