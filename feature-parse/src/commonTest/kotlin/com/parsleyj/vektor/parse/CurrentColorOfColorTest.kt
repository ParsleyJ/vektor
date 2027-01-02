package com.parsleyj.vektor.parse

import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** `color="currentColor"` is the inherited colour. */
class CurrentColorOfColorTest {
    @Test
    fun `shapes and text draw the same as with an inherited color`() =
        runTest {
            val contents =
                listOf(
                    """<rect color="currentColor" fill="currentColor" width="9" height="9"/>""",
                    """<g color="currentColor"><rect fill="currentColor" stroke="currentColor" width="9" height="9"/></g>""",
                    """<text>a<tspan color="currentColor" fill="currentColor">b<tspan fill="currentColor">c</tspan></tspan></text>""",
                    """<rect style="color: blue; color: currentColor" fill="currentColor" width="9" height="9"/>""",
                )
            for (content in contents) {
                val expected =
                    drawingOf(
                        content =
                            content
                                .replace(
                                    oldValue = "color: currentColor",
                                    newValue = "color: red",
                                ).replace(oldValue = "color=\"currentColor\"", newValue = "color=\"red\""),
                    )
                assertEquals(expected = expected, actual = drawingOf(content = content), message = content)
            }
        }

    private suspend fun drawingOf(content: String): String =
        VektorParser.parse(xml = """<svg xmlns="http://www.w3.org/2000/svg" color="red">$content</svg>""").doc.drawing()
}
