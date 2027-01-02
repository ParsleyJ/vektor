package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.write.writeSvg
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
            val closers = Regex(pattern = "</[a-zA-Z]+>").findAll(input = SOUND).toList()
            for (closer in closers.dropLast(n = 1)) {
                assertReadsAsSound(
                    broken =
                        SOUND.replaceRange(
                            range = closer.range,
                            replacement =
                                closer.value.dropLast(n = 1) + "x>",
                        ),
                    fault = "a misspelt ${closer.value}",
                )
                assertReadsAsSound(
                    broken = SOUND.replaceRange(range = closer.range, replacement = closer.value.uppercase()),
                    fault = "${closer.value} in upper case",
                )
                assertReadsAsSound(
                    broken = SOUND.replaceRange(range = closer.range, replacement = closer.value.repeat(n = 2)),
                    fault = "${closer.value} twice",
                )
                assertReadsAsSound(
                    broken =
                        SOUND.replaceRange(
                            range = closer.range,
                            replacement =
                                "</svg>" + closer.value,
                        ),
                    fault = "</svg> before ${closer.value}",
                )
                assertReadsAsSound(
                    broken =
                        SOUND.replaceRange(
                            range = closer.range,
                            replacement =
                                closer.value + "</svg>",
                        ),
                    fault = "</svg> after ${closer.value}",
                )
            }
        }

    @Test
    fun `a closing tag of no open element is skipped`() =
        runTest {
            assertReadsAs(
                sound = "<g><rect/></g><circle/>",
                broken = "<g><rect/></g></g><circle/>",
                "skipping </g>: no element is left for it to close",
            )
            assertReadsAs(
                sound = "<g><path/><rect/></g><circle/>",
                broken = "<g><path/></path><rect/></g><circle/>",
                "skipping </path>: no element is left for it to close",
            )
            assertReadsAs(sound = "<rect/>", broken = "</><rect/>", "skipping </>: no element is left for it to close")
        }

    @Test
    fun `a closing tag ends the open elements inside its own`() =
        runTest {
            assertReadsAs(
                sound = "<g><rect/></g><circle/>",
                broken = "<g><rect></g><circle/>",
                "<rect> is not closed before </g>",
            )
            assertReadsAs(
                sound = "<g><a><g><rect/></g></a></g>",
                broken = "<g><a><g><rect/></g>",
                "<a> is not closed before </svg>",
                "<g> is not closed before </svg>",
            )
        }

    @Test
    fun `a misspelt closing tag ends the element that has none of its own`() =
        runTest {
            assertReadsAs(
                sound = "<g><rect/></g><circle/>",
                broken = "<g><rect/></gg><circle/>",
                "</gg> closes <g>, which has no closing tag of its own",
            )
        }

    @Test
    fun `tags in comments and character data do not count`() =
        runTest {
            val error = "</gg> closes <g>, which has no closing tag of its own"
            assertReadsAs(sound = "<g/><circle/>", broken = "<g></gg><!-- </g> --><circle/>", error)
            assertReadsAs(
                sound = "<g/><desc><![CDATA[</g>]]></desc><circle/>",
                broken = "<g></gg><desc><![CDATA[</g>]]></desc><circle/>",
                error,
            )
        }

    @Test
    fun `a file that is cut off keeps what was read and gives one error`() =
        runTest {
            val whole = VektorParser.parse(xml = "<svg><g><g><rect/></g></g></svg>")
            for (cut in listOf(
                "<svg><g><g><rect/>",
                "<svg><g><g><rect>",
                "<svg><g><g><rect/></g>",
                "<svg><g><g><rect/></g></g>",
                "<svg><g><g><rect/></g></",
                "<svg><g><g><rect/></g></g></svg",
            )) {
                val result = VektorParser.parse(xml = cut)
                assertEquals(expected = writeSvg(doc = whole.doc), actual = writeSvg(doc = result.doc), message = cut)
                assertEquals(
                    expected = listOf(element = Severity.Error),
                    actual = result.issues.map { it.severity },
                    message = cut,
                )
            }
            val issue = VektorParser.parse(xml = "<svg>\n<g>\n<rect/>").issues.single()
            assertEquals(expected = "reached end of input without closing <g>", actual = issue.message)
            assertEquals(expected = 3, actual = issue.source?.line)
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
                assertReadsAs(
                    sound = body.replace(oldValue = "@", newValue = ""),
                    broken = body.replace(oldValue = "@", newValue = "</p>"),
                    "skipping </p>: no element is left for it to close",
                )
            }
        }

    @Test
    fun `a style sheet goes on after a stray tag`() =
        runTest {
            val sheet = "<style>rect{fill:red}@circle{fill:blue}</style><rect/><circle/>"
            val expected =
                VektorParser.parse(
                    xml = "<svg>${sheet.replace(oldValue = "@", newValue = "")}</svg>",
                    css = CssPolicy.Inline,
                )
            val result =
                VektorParser.parse(
                    xml = "<svg>${sheet.replace(oldValue = "@", newValue = "</p>")}</svg>",
                    css = CssPolicy.Inline,
                )
            assertEquals(expected = writeSvg(doc = expected.doc), actual = writeSvg(doc = result.doc))
            assertEquals(
                expected =
                    listOf(
                        element = "skipping </p>: no element is left for it to close",
                    ),
                actual =
                    result.issues.map {
                        it.message
                    },
            )
        }

    @Test
    fun `a second reading for a late style sheet reports each fault once`() =
        runTest {
            val svg = "<svg><text>a</text></p><g><style>text{fill:red}</style></svg>"
            assertEquals(
                expected =
                    listOf(
                        "skipping </p>: no element is left for it to close",
                        "<g> is not closed before </svg>",
                    ),
                actual = VektorParser.parse(xml = svg, css = CssPolicy.Inline).issues.map { it.message },
            )
        }

    @Test
    fun `an element after the root is an error`() =
        runTest {
            for (root in listOf("<svg><g></svg>", "<svg/>")) {
                val issue = VektorParser.parse(xml = "$root\n<!-- end -->\n<rect/><circle/>").issues.last()
                assertEquals(
                    expected = "skipping <rect> and what follows it: the file goes on after </svg>",
                    actual = issue.message,
                )
                assertEquals(expected = Severity.Error, actual = issue.severity)
                assertEquals(expected = 3, actual = issue.source?.line)
            }
            assertEquals(
                expected = emptyList(),
                actual = VektorParser.parse(xml = "<svg></svg>\n<!-- end --> text\n").issues,
            )
            assertEquals(expected = 1, actual = VektorParser.parse(xml = "<svg></svg></div></body></html>").issues.size)
        }

    @Test
    fun `strict refuses a file with a stray tag or without an end`() =
        runTest {
            for (svg in listOf("<svg></g></svg>", "<svg><g></svg>", "<svg><g>", "<svg/><g/>")) {
                assertFailsWith<IllegalArgumentException>(
                    message = svg,
                ) { VektorParser.parse(xml = svg, strict = true) }
            }
        }

    @Test
    fun `many stray and many missing closing tags are read in one pass`() =
        runTest {
            val stray = VektorParser.parse(xml = "<svg>${"<g>".repeat(n = 100)}${"</p>".repeat(n = MANY)}<rect/></svg>")
            assertEquals(expected = MANY, actual = stray.issues.size)
            assertEquals(expected = 2, actual = stray.doc.root.children.size)
            val open =
                VektorParser.parse(
                    xml = "<svg><desc>${"<p>".repeat(n = MANY)}${"</q>".repeat(n = MANY)}</desc><rect/></svg>",
                )
            assertEquals(expected = MANY, actual = open.issues.size)
            assertEquals(expected = 2, actual = open.doc.root.children.size)
        }

    private suspend fun assertReadsAsSound(
        broken: String,
        fault: String,
    ) {
        val expected = VektorParser.parse(xml = SOUND, css = CssPolicy.Inline)
        val result = VektorParser.parse(xml = broken, css = CssPolicy.Inline)
        assertEquals(expected = writeSvg(doc = expected.doc), actual = writeSvg(doc = result.doc), message = fault)
        assertEquals(
            expected = expected.issues.size + 1,
            actual = result.issues.size,
            message = "$fault: ${result.issues.map { it.message }}",
        )
    }

    private suspend fun assertReadsAs(
        sound: String,
        broken: String,
        vararg errors: String,
    ) {
        val expected = VektorParser.parse(xml = "<svg>$sound</svg>")
        val result = VektorParser.parse(xml = "<svg>$broken</svg>")
        assertEquals(expected = writeSvg(doc = expected.doc), actual = writeSvg(doc = result.doc), message = broken)
        assertEquals(
            expected =
                expected.issues.map {
                    it.message
                } + errors,
            actual = result.issues.map { it.message },
            message = broken,
        )
        assertEquals(
            expected = errors.size,
            actual = result.issues.count { it.severity == Severity.Error },
            message = broken,
        )
    }
}
