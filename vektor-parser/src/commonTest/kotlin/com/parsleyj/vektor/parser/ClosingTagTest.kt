package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val MANY = 100_000

/** One of each kind of element that can hold others; no name is open twice at once. */
private const val SOUND =
    "<svg><title>a</title><defs><linearGradient id='l'><stop offset='0'></stop></linearGradient></defs>" +
        "<style>rect{fill:red}</style><rect width='1'></rect><g display='none'><circle r='1'/></g>" +
        "<clipPath id='c'><path d='M0 0H1'/></clipPath><mask id='m'><rect width='2'/></mask>" +
        "<filter id='f'><feMerge><feMergeNode/></feMerge></filter><marker id='k'><path d='M0 0H2'/></marker>" +
        "<pattern id='p'><rect width='3'/></pattern><symbol id='s'><rect width='4'/></symbol>" +
        "<text>a<tspan>b</tspan>c<a>d</a></text><switch><ellipse rx='1' ry='1'/></switch><line x2='1'/></svg>"

/** Files whose closing tags do not match: nothing that can be read gets lost, and each fault is an Error. */
class ClosingTagTest {
    @Test
    fun `one wrong closing tag anywhere changes nothing but the errors`() =
        runTest {
            val closers = Regex("</[a-zA-Z]+>").findAll(SOUND).toList()
            for (closer in closers.dropLast(1)) {
                assertReadsAsSound(SOUND.replaceRange(closer.range, closer.value.dropLast(1) + "x>"), "a misspelt ${closer.value}")
                assertReadsAsSound(SOUND.replaceRange(closer.range, closer.value.uppercase()), "${closer.value} in upper case")
                assertReadsAsSound(SOUND.replaceRange(closer.range, closer.value.repeat(2)), "${closer.value} twice")
                assertReadsAsSound(SOUND.replaceRange(closer.range, "</svg>" + closer.value), "</svg> before ${closer.value}")
                assertReadsAsSound(SOUND.replaceRange(closer.range, closer.value + "</svg>"), "</svg> after ${closer.value}")
            }
        }

    @Test
    fun `a closing tag of no open element is skipped`() =
        runTest {
            assertReadsAs("<g><rect/></g><circle/>", "<g><rect/></g></g><circle/>", "skipping </g>: no element is left for it to close")
            assertReadsAs(
                "<g><path/><rect/></g><circle/>",
                "<g><path/></path><rect/></g><circle/>",
                "skipping </path>: no element is left for it to close",
            )
            assertReadsAs("<rect/>", "</><rect/>", "skipping </>: no element is left for it to close")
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
    fun `a misspelt closing tag ends the element that has none of its own`() =
        runTest {
            assertReadsAs(
                "<g><rect/></g><circle/>",
                "<g><rect/></gg><circle/>",
                "</gg> closes <g>, which has no closing tag of its own",
            )
        }

    @Test
    fun `tags in comments and character data do not count`() =
        runTest {
            val error = "</gg> closes <g>, which has no closing tag of its own"
            assertReadsAs("<g/><circle/>", "<g></gg><!-- </g> --><circle/>", error)
            assertReadsAs("<g/><desc><![CDATA[</g>]]></desc><circle/>", "<g></gg><desc><![CDATA[</g>]]></desc><circle/>", error)
        }

    @Test
    fun `a file that is cut off keeps what was read and gives one error`() =
        runTest {
            val whole = VektorParser.parse("<svg><g><g><rect/></g></g></svg>")
            for (cut in listOf(
                "<svg><g><g><rect/>",
                "<svg><g><g><rect>",
                "<svg><g><g><rect/></g>",
                "<svg><g><g><rect/></g></g>",
                "<svg><g><g><rect/></g></",
                "<svg><g><g><rect/></g></g></svg",
            )) {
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
                assertReadsAs(body.replace("@", ""), body.replace("@", "</p>"), "skipping </p>: no element is left for it to close")
            }
        }

    @Test
    fun `a style sheet goes on after a stray tag`() =
        runTest {
            val sheet = "<style>rect{fill:red}@circle{fill:blue}</style><rect/><circle/>"
            val expected = VektorParser.parse("<svg>${sheet.replace("@", "")}</svg>", css = CssPolicy.Inline)
            val result = VektorParser.parse("<svg>${sheet.replace("@", "</p>")}</svg>", css = CssPolicy.Inline)
            assertEquals(writeSvg(expected.doc), writeSvg(result.doc))
            assertEquals(listOf("skipping </p>: no element is left for it to close"), result.issues.map { it.message })
        }

    @Test
    fun `a second reading for a late style sheet reports each fault once`() =
        runTest {
            val svg = "<svg><text>a</text></p><g><style>text{fill:red}</style></svg>"
            assertEquals(
                listOf("skipping </p>: no element is left for it to close", "<g> is not closed before </svg>"),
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
            assertEquals(1, VektorParser.parse("<svg></svg></div></body></html>").issues.size)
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
            assertEquals(MANY, stray.issues.size)
            assertEquals(2, stray.doc.root.children.size)
            val open = VektorParser.parse("<svg><desc>${"<p>".repeat(MANY)}${"</q>".repeat(MANY)}</desc><rect/></svg>")
            assertEquals(MANY, open.issues.size)
            assertEquals(2, open.doc.root.children.size)
        }

    private suspend fun assertReadsAsSound(
        broken: String,
        fault: String,
    ) {
        val expected = VektorParser.parse(SOUND, css = CssPolicy.Inline)
        val result = VektorParser.parse(broken, css = CssPolicy.Inline)
        assertEquals(writeSvg(expected.doc), writeSvg(result.doc), fault)
        assertEquals(expected.issues.size + 1, result.issues.size, "$fault: ${result.issues.map { it.message }}")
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
