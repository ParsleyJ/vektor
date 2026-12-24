package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.style.Style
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
            val result = VektorParser.parse(svg(nested("g", MAX_LEVELS - 2, """<rect id="deepest"/>""")))
            assertEquals(emptyList(), result.issues)
            assertNotNull(result.doc.getElementById("deepest"))
        }

    @Test
    fun `an element past the last level is skipped and the rest of the file is read`() =
        runTest {
            val deep = nested("g", MAX_LEVELS - 1, """<g id="lost"><rect/></g><rect id="lostToo"/>""")
            val result = VektorParser.parse(svg("""$deep<rect id="after"/>$deep<rect id="last"/>"""))
            val issue = result.issues.single()
            assertEquals(Severity.Error, issue.severity)
            assertTrue("$MAX_LEVELS" in issue.message, issue.message)
            assertNotNull(issue.source)
            assertNull(result.doc.getElementById("lost"))
            assertNull(result.doc.getElementById("lostToo"))
            assertNotNull(result.doc.getElementById("after"))
            assertNotNull(result.doc.getElementById("last"))
        }

    @Test
    fun `nested text runs count as levels`() =
        runTest {
            val fits = VektorParser.parse(svg("<text>${nested("tspan", MAX_LEVELS - 2, "x")}</text>"))
            assertEquals(emptyList(), fits.issues)
            val tooDeep = VektorParser.parse(svg("<text>${nested("tspan", MAX_LEVELS - 1, "x")}</text>"))
            assertEquals(listOf(Severity.Error), tooDeep.issues.map { it.severity })
        }

    @Test
    fun `nested css blocks past the last level are skipped and later rules are read`() =
        runTest {
            val blocks = "@media screen{".repeat(MAX_LEVELS + 1) + "rect{fill:red}" + "}".repeat(MAX_LEVELS + 1)
            val result = VektorParser.parse(svg("<style>$blocks rect{opacity:.5}</style><rect id=\"r\"/>"))
            assertEquals(listOf(Severity.Error), result.issues.map { it.severity })
            val style = rectStyle(result)
            assertNull(style.fill)
            assertEquals(0.5f, style.opacity)
        }

    @Test
    fun `strict parsing refuses a file that is nested too deep`() =
        runTest {
            assertFailsWith<IllegalArgumentException> {
                VektorParser.parse(svg(nested("g", MAX_LEVELS, "")), strict = true)
            }
        }

    @Test
    fun `deep content that no reader descends into is not an error`() =
        runTest {
            val deep = nested("b", MAX_LEVELS * 2, "x")
            val result = VektorParser.parse(svg("<title>$deep</title><metadata>$deep</metadata><unknown>$deep</unknown>"))
            assertEquals(listOf(Severity.Info), result.issues.map { it.severity })
        }
}

private fun svg(body: String): String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 9 9">$body</svg>"""

private fun nested(
    element: String,
    levels: Int,
    content: String,
): String = "<$element>".repeat(levels) + content + "</$element>".repeat(levels)

private fun rectStyle(result: ParseResult): Style = assertIs<SvgRect>(result.doc.getElementById("r")).style
