package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.write.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** How a `style` attribute and a style sheet rule split into declarations, and which declaration wins. */
class StyleDeclarationTest {
    /** @covers SVG11.6.12.01 */
    @Test
    fun `a style attribute and a rule split the same way`() =
        runTest {
            for (entry in SPLITS) {
                val expected = style(body = "<rect ${entry.value}/>")
                assertEquals(
                    expected = expected,
                    actual =
                        style(
                            body = "<rect style=\"${entry.key.replace(oldValue = "\"", newValue = "&quot;")}\"/>",
                        ),
                    message = "inline ${entry.key}",
                )
                assertEquals(
                    expected = expected,
                    actual = style(body = "<style><![CDATA[rect{${entry.key}}]]></style><rect/>"),
                    message = "rule ${entry.key}",
                )
            }
        }

    @Test
    fun `a line break ends a quote that was left open`() =
        runTest {
            val sheet = "rect{fill:red;cursor:'a\n;stroke:blue}rect{stroke-width:3}"
            assertEquals(
                expected = style(body = """<rect fill="red" stroke="blue" stroke-width="3"/>"""),
                actual = style(body = "<style>$sheet</style><rect/>"),
            )
        }

    @Test
    fun `a line break in a string of a style attribute is a space`() =
        runTest {
            val expected = style(body = """<rect font-family="'Open  Sans'" fill="red" stroke="blue"/>""")
            for (lineBreak in listOf("\n", "\r\n", "\r", "\t")) {
                assertEquals(
                    expected = expected,
                    actual = style(body = "<rect style=\"font-family:'Open$lineBreak Sans';fill:red;stroke:blue\"/>"),
                )
            }
        }

    @Test
    fun `a backslash before a line break continues the string`() =
        runTest {
            for (lineBreak in listOf("\n", "\r\n", "\r")) {
                val sheet = "rect{cursor:'a\\$lineBreak;b';fill:red}"
                assertEquals(
                    expected = style(body = """<rect fill="red"/>"""),
                    actual = style(body = "<style>$sheet</style><rect/>"),
                )
            }
        }

    @Test
    fun `an important declaration wins as css says`() =
        runTest {
            val drawings =
                listOf(
                    """<rect style="fill:red !important;fill:blue"/>""",
                    """<rect style="fill:blue !important;fill:red !important"/>""",
                    """<rect style="fill:red !important;fill:oops !important"/>""",
                    """<style>.a{fill:red !important;fill:blue}</style><rect class="a"/>""",
                    """<style>.a{fill:red !important}</style><rect class="a" style="fill:blue"/>""",
                    """<style>.a{fill:blue !important}</style><rect class="a" style="fill:red !important"/>""",
                    """<style>#i{fill:blue}.a{fill:red ! IMPORTANT}</style><rect class="a" id="i"/>""",
                    """<style>#i{fill:red !important}.a{fill:blue !important}</style><rect class="a" id="i"/>""",
                    """<style>.a{fill:blue !important}.a{fill:red !important}</style><rect class="a"/>""",
                    """<style>#i{fill:blue !important}</style><rect id="i" style="fill:red!important;fill:blue"/>""",
                )
            for (drawing in drawings) {
                assertEquals(
                    expected = style(body = """<rect fill="red"/>"""),
                    actual = style(body = drawing),
                    message = drawing,
                )
            }
            val moved =
                rect(
                    body = """<style>rect{x:9;transform:scale(9)}</style><rect style="x:3 !important;x:5;transform:scale(2) !important"/>""",
                )
            assertEquals(expected = 3f, actual = moved.x)
            assertEquals(expected = rect(body = """<rect transform="scale(2)"/>""").transform, actual = moved.transform)
        }

    /** @covers SVG11.6.4.08 */
    @Test
    fun `an important value in a presentation attribute is invalid`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect fill="red !important"/></svg>""")
            assertNull(
                actual =
                    assertIs<SvgRect>(
                        value =
                            result.doc.root.children
                                .single(),
                    ).style.fill,
            )
            assertEquals(
                expected =
                    listOf(
                        element = """could not parse fill="red !important"; treating as unset""",
                    ),
                actual =
                    result.issues.map {
                        it.message
                    },
            )
        }

    @Test
    fun `a written document holds the winning value without the important mark`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 9 9"><rect width="4" height="4" style="fill:#ff0000 !important;fill:blue"/></svg>""",
                )
            val written = writeSvg(doc = result.doc).svg
            assertTrue(actual = "fill=\"#ff0000\"" in written && "important" !in written, message = written)
        }

    @Test
    fun `nothing inside a data URI is read or quoted as a declaration or a rule`() =
        runTest {
            val rules = "rect{x:1}rect{fill:SECRET;stroke:red}"
            val sheets =
                listOf(
                    "@import url('data:text/css,$rules');rect{colour:red}",
                    "@import \"data:text/css,$rules\";rect{colour:red}",
                    "@namespace svg url('data:text/css,$rules');rect{colour:red}",
                    "@font-face{src:url('data:font/woff,$rules')}rect{colour:red}",
                    "circle{fill:url('data:text/plain,$rules')}rect{colour:red}",
                )
            for (sheet in sheets) {
                val drawing = "<style><![CDATA[$sheet]]></style><rect/>"
                assertEquals(
                    expected = listOf(element = "unknown style property 'colour'; skipped"),
                    actual = messages(body = drawing),
                    message = sheet,
                )
                assertEquals(expected = Style(), actual = style(body = drawing), message = sheet)
            }
            val value = "url('data:text/plain,a}rect{SECRET:1}')"
            assertEquals(
                expected =
                    listOf(
                        element = "could not parse fill: url('data:text/plain (${value.length} characters); ignoring the declaration",
                    ),
                actual = messages(body = "<style>rect{fill:$value}</style><rect/>"),
            )
        }

    @Test
    fun `an embedded drawing in a style attribute is one value`() =
        runTest {
            val embedded = """data:image/svg+xml;utf8,&lt;svg style="fill:red;font-family:SECRET NAME;fill:url(#SECRET)"/>"""
            for (value in listOf("url('$embedded')", "url($embedded)", "url('$embedded;fill:url(#SECRET)')")) {
                val drawing = """<text style="background:${value.replace(oldValue = "\"", newValue = "&quot;")}"/>"""
                assertEquals(
                    expected = listOf(element = "unknown style property 'background'; skipped"),
                    actual = messages(body = drawing),
                    message = value,
                )
            }
        }

    @Test
    fun `a data URI hides neither its length nor the names after it`() =
        runTest {
            val uri = "url(data:image/png;base64,iVBORw0KGgo=)"
            val style = "background:url('data:image/png;base64,AAAA') no-repeat;background-size:cover;colour:red;fill:$uri;stroke:nope"
            val expected =
                listOf(
                    "unknown style property 'background'; skipped",
                    "unknown style property 'background-size'; skipped",
                    "unknown style property 'colour'; skipped",
                    "could not parse fill: url(data:image/png (${uri.length} characters); ignoring the declaration",
                    "could not parse stroke: nope; ignoring the declaration",
                )
            assertEquals(expected = expected, actual = messages(body = """<rect style="$style"/>"""))
            val embedded = "circle{fill:url('data:image/svg+xml;utf8,a{b:c}')}"
            assertEquals(expected = expected, actual = messages(body = "<style>$embedded rect{$style}</style><rect/>"))
        }

    @Test
    fun `text after a data URI without its own quotes is not quoted`() =
        runTest {
            val styles =
                listOf(
                    "fill:data:image/png;base64,SECRET:1;SECRET:2",
                    "data:image/png;base64,SECRET:1",
                    "cursor:'data:a\nb;SECRET:1",
                    "';cursor:url(&quot;data:a';SECRET:1&quot;)",
                )
            for (style in styles) {
                for (body in listOf("""<rect style="$style"/>""", "<style>rect{$style}</style><rect/>")) {
                    val messages = messages(body = body)
                    assertTrue(
                        actual = messages.isNotEmpty() && messages.none { "SECRET" in it },
                        message = "$body gives $messages",
                    )
                }
            }
        }

    private suspend fun messages(body: String): List<String> =
        VektorParser.parse(xml = "<svg>$body</svg>").issues.map {
            it.message
        }

    private suspend fun rect(body: String): SvgRect =
        assertIs<SvgRect>(
            value =
                VektorParser
                    .parse(xml = "<svg>$body</svg>")
                    .doc.root.children
                    .single(),
        )

    private suspend fun style(body: String): Style = rect(body = body).style
}

/** Style texts, and the attributes that set the same. */
private val SPLITS =
    mapOf(
        "fill:red;stroke:blue;;" to """fill="red" stroke="blue"""",
        "cursor:url(data:image/png;base64,AAAA);fill:red" to """fill="red"""",
        "cursor:url('x;fill:blue');fill:red" to """fill="red"""",
        "fill:red;cursor:url(data:image/svg+xml;utf8,a;fill:url(#X))" to """fill="red"""",
        "fill:url(#a;b)" to """fill="url(#a;b)"""",
        "font-family:'A;B:C';fill:red" to """font-family="'A;B:C'" fill="red"""",
        "font-family:\"A';B\";fill:red" to """font-family='"A&apos;;B"' fill="red"""",
        "font-family:'a\\';fill:blue';fill:red" to """font-family="'a\';fill:blue'" fill="red"""",
        "cursor:url(it's.png);fill:red" to """fill="red"""",
        "cursor:url(a\\).png;fill:blue);fill:red" to """fill="red"""",
        "fill:red !important" to """fill="red"""",
        "fill:red!important;stroke:blue ! IMPORTANT" to """fill="red" stroke="blue"""",
        "FILL:red;Stroke-Width:2" to """fill="red" stroke-width="2"""",
        "fill:red;cursor:'a;stroke:blue" to """fill="red"""",
        "fill:red;stroke:rgb(1,2;stroke-width:3" to """fill="red"""",
        "fill:red;/* ; stroke:blue */stroke-width:2" to """fill="red" stroke-width="2"""",
        "/* don't */fill:red/* a */;stroke/**/:blue" to """fill="red" stroke="blue"""",
        "cursor:url('/*');fill:red;cursor:'*/'" to """fill="red"""",
        "cursor:url(http://a/*.png);fill:red;/* a */stroke-width:2" to """fill="red" stroke-width="2"""",
        "fill:red;/* open" to """fill="red"""",
        "background:url(http://x/a_(1.png);fill:red" to """fill="red"""",
        "background:url(a(b);mask:url(c(d)e);fill:red" to """fill="red"""",
        "grid:[a;fill:red;b];stroke:blue" to """stroke="blue"""",
        "/**/grid:['a;fill:red;b'];stroke:blue" to """stroke="blue"""",
        "cursor:xurl(a'b);fill:red;c:d');stroke:blue" to """stroke="blue"""",
        "cursor:x-url(a'b);fill:red;c:d');stroke:blue" to """stroke="blue"""",
    )
