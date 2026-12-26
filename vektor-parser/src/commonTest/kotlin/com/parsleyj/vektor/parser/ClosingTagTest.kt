package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val MANY = 100_000

/** Files whose closing tags do not match: nothing that can be read gets lost, and each fault is an Error. */
class ClosingTagTest {
    @Test
    fun `a closing tag of no open element is skipped`() =
        runTest {
            assertReadsAs("<g><rect/></g><circle/>", "<g><rect/></g></g><circle/>", "</g> closes no open element")
            assertReadsAs("<g><path/><rect/></g><circle/>", "<g><path/></path><rect/></g><circle/>", "</path> closes no open element")
            assertReadsAs("<rect/>", "</><rect/>", "</> closes no open element")
        }

    @Test
    fun `a closing tag ends the open elements inside its own`() =
        runTest {
            assertReadsAs("<g><rect/></g><circle/>", "<g><rect></g><circle/>", "<rect> is not closed before </g>")
            assertReadsAs(
                "<g><a><g><rect/></g></a></g>",
                "<g><a><g><rect/></g>",
                "<a> is not closed before </svg>",
                "<g> is not closed before </svg>",
            )
        }

    @Test
    fun `a misspelt closing tag loses nothing`() =
        runTest {
            assertReadsAs(
                "<g><rect/><circle/></g>",
                "<g><rect/></gg><circle/>",
                "</gg> closes no open element",
                "<g> is not closed before </svg>",
            )
        }

    @Test
    fun `a file that is cut off keeps what was read and gives one error`() =
        runTest {
            val whole = VektorParser.parse("<svg><g><g><rect/></g></g></svg>")
            for (cut in listOf("<svg><g><g><rect/>", "<svg><g><g><rect>", "<svg><g><g><rect/></g>", "<svg><g><g><rect/></g></g>")) {
                val result = VektorParser.parse(cut)
                assertEquals(writeSvg(whole.doc), writeSvg(result.doc), cut)
                assertEquals(listOf(Severity.Error), result.issues.map { it.severity }, cut)
            }
            val issue = VektorParser.parse("<svg>\n<g>\n<rect/>").issues.single()
            assertEquals("reached end of input without closing <g>", issue.message)
            assertEquals(3, issue.source?.line)
        }

    @Test
    fun `every reader of child elements goes on after a stray tag`() =
        runTest {
            val bodies =
                listOf(
                    "<defs><linearGradient id='a'><stop offset='0'/>@<stop offset='1'/></linearGradient></defs>",
                    "<defs><pattern id='a'><rect/>@<circle/></pattern></defs>",
                    "<filter id='a'><feOffset dx='1'/>@<feOffset dx='2'/></filter>",
                    "<filter id='a'><feMerge><feMergeNode/>@<feMergeNode in='SourceAlpha'/></feMerge></filter>",
                    "<filter id='a'><feComponentTransfer><feFuncR/>@<feFuncG type='gamma'/></feComponentTransfer></filter>",
                    "<filter id='a'><feDiffuseLighting>@<fePointLight x='1'/></feDiffuseLighting></filter>",
                    "<text>a<tspan>b</tspan>@<tspan>c</tspan></text>",
                    "<text><tspan>a@b</tspan></text>",
                    "<title>a@b</title>",
                    "<switch><g/>@<rect/></switch>",
                    "<clipPath id='a'><rect/>@<circle/></clipPath>",
                    "<rect><title>a</title>@</rect><circle/>",
                )
            for (body in bodies) {
                assertReadsAs(body.replace("@", ""), body.replace("@", "</p>"), "</p> closes no open element")
            }
        }

    @Test
    fun `a style sheet goes on after a stray tag`() =
        runTest {
            val sheet = "<style>rect{fill:red}@circle{fill:blue}</style><rect/><circle/>"
            val expected = VektorParser.parse("<svg>${sheet.replace("@", "")}</svg>", css = CssPolicy.Inline)
            val result = VektorParser.parse("<svg>${sheet.replace("@", "</p>")}</svg>", css = CssPolicy.Inline)
            assertEquals(writeSvg(expected.doc), writeSvg(result.doc))
            assertEquals(listOf("</p> closes no open element"), result.issues.map { it.message })
        }

    @Test
    fun `a second reading for a late style sheet reports each fault once`() =
        runTest {
            val svg = "<svg><text>a</text></p><g><style>text{fill:red}</style></svg>"
            assertEquals(
                listOf("</p> closes no open element", "<g> is not closed before </svg>"),
                VektorParser.parse(svg, css = CssPolicy.Inline).issues.map { it.message },
            )
        }

    @Test
    fun `an element after the root is an error`() =
        runTest {
            for (root in listOf("<svg><g></svg>", "<svg/>")) {
                val issue = VektorParser.parse("$root\n<!-- end -->\n<rect/><circle/>").issues.last()
                assertEquals("skipping <rect> and what follows it: the file goes on after </svg>", issue.message)
                assertEquals(Severity.Error, issue.severity)
                assertEquals(3, issue.source?.line)
            }
            assertEquals(emptyList(), VektorParser.parse("<svg></svg>\n<!-- end --> text\n").issues)
        }

    @Test
    fun `strict refuses a file with a stray tag or without an end`() =
        runTest {
            for (svg in listOf("<svg></g></svg>", "<svg><g></svg>", "<svg><g>", "<svg/><g/>")) {
                assertFailsWith<IllegalArgumentException>(svg) { VektorParser.parse(svg, strict = true) }
            }
        }

    @Test
    fun `many stray and many missing closing tags are read in one pass`() =
        runTest {
            val stray = VektorParser.parse("<svg>${"<g>".repeat(100)}${"</p>".repeat(MANY)}<rect/></svg>")
            assertEquals(MANY + 100, stray.issues.size)
            val open = VektorParser.parse("<svg><desc>${"<p>".repeat(MANY)}${"</q>".repeat(MANY)}</desc><rect/></svg>")
            assertEquals(2 * MANY, open.issues.size)
            assertEquals(2, open.doc.root.children.size)
        }

    private suspend fun assertReadsAs(
        sound: String,
        broken: String,
        vararg errors: String,
    ) {
        val expected = VektorParser.parse("<svg>$sound</svg>")
        val result = VektorParser.parse("<svg>$broken</svg>")
        assertEquals(writeSvg(expected.doc), writeSvg(result.doc), broken)
        assertEquals(expected.issues.map { it.message } + errors, result.issues.map { it.message }, broken)
        assertEquals(errors.size, result.issues.count { it.severity == Severity.Error }, broken)
    }
}
