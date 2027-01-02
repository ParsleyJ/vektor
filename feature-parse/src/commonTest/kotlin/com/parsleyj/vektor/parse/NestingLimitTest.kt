package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The root `<svg>` is the first level. */
private const val MAX_LEVELS = 256

/**
 * The parser reads 256 levels of nesting. What is deeper is skipped, the rest
 * of the file is read, and the document carries one Error issue about it.
 */
class NestingLimitTest {
    @Test
    fun `the last level is read without an issue`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        svg(
                            body = nested(element = "g", levels = MAX_LEVELS - 2, content = """<rect id="deepest"/>"""),
                        ),
                )
            assertEquals(expected = emptyList(), actual = result.issues)
            assertNotNull(actual = result.doc.getElementById(svgId = "deepest"))
        }

    @Test
    fun `an element past the last level is skipped and the rest of the file is read`() =
        runTest {
            val deep =
                nested(
                    element = "g",
                    levels = MAX_LEVELS - 1,
                    content = """<g id="lost"><rect/></g><rect id="lostToo"/>""",
                )
            val result = VektorParser.parse(xml = svg(body = """$deep<rect id="after"/>$deep<rect id="last"/>"""))
            val issue = result.issues.single()
            assertEquals(expected = Severity.Error, actual = issue.severity)
            assertTrue(actual = "$MAX_LEVELS" in issue.message, message = issue.message)
            assertNotNull(actual = issue.source)
            assertNull(actual = result.doc.getElementById(svgId = "lost"))
            assertNull(actual = result.doc.getElementById(svgId = "lostToo"))
            assertNotNull(actual = result.doc.getElementById(svgId = "after"))
            assertNotNull(actual = result.doc.getElementById(svgId = "last"))
        }

    @Test
    fun `nested text runs count as levels`() =
        runTest {
            val fits =
                VektorParser.parse(
                    xml =
                        svg(
                            body = "<text>${nested(element = "tspan", levels = MAX_LEVELS - 2, content = "x")}</text>",
                        ),
                )
            assertEquals(expected = emptyList(), actual = fits.issues)
            val tooDeep =
                VektorParser.parse(
                    xml =
                        svg(
                            body = "<text>${nested(element = "tspan", levels = MAX_LEVELS - 1, content = "x")}</text>",
                        ),
                )
            assertEquals(expected = listOf(element = Severity.Error), actual = tooDeep.issues.map { it.severity })
        }

    @Test
    fun `nested css blocks past the last level are skipped and later rules are read`() =
        runTest {
            val blocks = "@media screen{".repeat(n = MAX_LEVELS + 1) + "rect{fill:red}" + "}".repeat(n = MAX_LEVELS + 1)
            val result = VektorParser.parse(xml = svg(body = "<style>$blocks rect{opacity:.5}</style><rect id=\"r\"/>"))
            assertEquals(expected = listOf(element = Severity.Error), actual = result.issues.map { it.severity })
            val style = rectStyle(result = result)
            assertNull(actual = style.fill)
            assertEquals(expected = 0.5f, actual = style.opacity)
        }

    @Test
    fun `strict parsing refuses a file that is nested too deep`() =
        runTest {
            assertFailsWith<IllegalArgumentException> {
                VektorParser.parse(
                    xml = svg(body = nested(element = "g", levels = MAX_LEVELS, content = "")),
                    strict = true,
                )
            }
        }

    @Test
    fun `deep content that no reader descends into is not an error`() =
        runTest {
            val deep = nested(element = "b", levels = MAX_LEVELS * 2, content = "x")
            val result =
                VektorParser.parse(
                    xml = svg(body = "<title>$deep</title><metadata>$deep</metadata><unknown>$deep</unknown>"),
                )
            assertEquals(expected = listOf(element = Severity.Info), actual = result.issues.map { it.severity })
        }
}

private fun svg(body: String): String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 9 9">$body</svg>"""

private fun nested(
    element: String,
    levels: Int,
    content: String,
): String = "<$element>".repeat(n = levels) + content + "</$element>".repeat(n = levels)

private fun rectStyle(result: ParseResult): Style =
    assertIs<SvgRect>(value = result.doc.getElementById(svgId = "r")).style
