package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parse.VektorParser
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
                val filled =
                    listOf(
                        "top",
                        "mid",
                        "low",
                        "next",
                    ).filter { style(drawing = drawing, id = it).fill != null }
                assertEquals(expected = entry.value, actual = filled.joinToString(separator = " "), message = entry.key)
            }
        }

    /** The steps fit the nested groups in more ways than can be tried one by one. */
    @Test
    fun `a selector with many steps is matched in a deep tree`() =
        runTest {
            val steps = List(size = 60) { "g" }
            for (selector in listOf(
                steps.joinToString(
                    separator = " ",
                ),
                steps.chunked(size = 2).joinToString(separator = " ") {
                    it.joinToString(separator = " > ")
                },
            )) {
                val sheet = "<style>.a $selector rect{fill:red}g $selector rect{stroke:red}</style>"
                val drawing = "<svg>$sheet${"<g>".repeat(n = 200)}<rect id=\"r\"/>${"</g>".repeat(n = 200)}</svg>"
                assertEquals(
                    expected = style(drawing = """<svg><rect id="r" stroke="red"/></svg>""", id = "r"),
                    actual = style(drawing = drawing, id = "r"),
                    message = selector,
                )
            }
        }

    @Test
    fun `sibling steps and first child count every element and work on ancestors too`() =
        runTest {
            for (entry in SIBLING_MATCHES) {
                val drawing = "<svg><style>${entry.key}{fill:red}</style>$SIBLINGS</svg>"
                val filled =
                    listOf("one", "two", "three", "four").filter {
                        style(drawing = drawing, id = it).fill !=
                            null
                    }
                assertEquals(expected = entry.value, actual = filled.joinToString(separator = " "), message = entry.key)
            }
        }

    @Test
    fun `a comma or bracket in the quotes of an attribute selector is part of the value`() =
        runTest {
            for (value in listOf("a,b", "a]b", "a, .c", "[a] > b")) {
                val red = style(drawing = """<svg><rect id="r" fill="red"/></svg>""", id = "r")
                for (selector in listOf("""rect[data-x="$value"]""", """circle, [data-x='$value'], g""")) {
                    assertEquals(
                        expected = red,
                        actual =
                            style(
                                drawing = """<svg><style>$selector{fill:red}</style><rect id="r" data-x="$value"/></svg>""",
                                id = "r",
                            ),
                        message = selector,
                    )
                }
            }
        }

    private suspend fun style(
        drawing: String,
        id: String,
    ): Style = assertIs<SvgRect>(value = VektorParser.parse(xml = drawing).doc.getElementById(svgId = id)).style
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

private const val SIBLINGS =
    """<g><g class="a"><title>t</title><rect id="one"/><circle/><rect id="two"/><rect id="three"/></g>
       <g class="b"><rect id="four"/></g></g>"""

/** Selectors, and the ids of the elements in [SIBLINGS] that they match. */
private val SIBLING_MATCHES =
    mapOf(
        ".a + .b > rect" to "four",
        ".a + .b rect" to "four",
        ".b + .a rect" to "",
        ".a:first-child + g rect" to "four",
        "g > g:first-child > rect" to "one two three",
        "svg > g:first-child rect" to "",
        "style + g rect" to "one two three four",
        "rect:first-child" to "four",
        "title + rect" to "one",
        "circle + rect + rect" to "three",
        "* + rect" to "one two three",
    )
