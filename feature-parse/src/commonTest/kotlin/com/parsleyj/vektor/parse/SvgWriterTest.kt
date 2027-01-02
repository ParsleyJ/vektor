package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.page
import com.parsleyj.vektor.document.model.pages
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.write.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The document's tree with every `NodeId` blanked: parses mint fresh ids (ADR-0027 §5). */
internal fun SvgDocument.structure(): String =
    root.toString().replace(regex = Regex(pattern = "NodeId\\(raw=-?\\d+\\)"), replacement = "NodeId")

internal data class RoundTrip(
    val original: SvgDocument,
    val written: String,
    val reparsed: SvgDocument,
)

/** Parse [xml], write it, and parse the output again. The drawing and the text of a second write must be the same. */
internal suspend fun roundTrip(xml: String): RoundTrip {
    val first = VektorParser.parse(xml = xml).doc
    val written = writeSvg(doc = first)
    assertEquals(expected = emptyList(), actual = written.issues, message = "unexpected writer issues")
    val second = VektorParser.parse(xml = written.svg).doc
    assertEquals(expected = first.drawing(), actual = second.drawing(), message = written.svg)
    assertEquals(expected = written, actual = writeSvg(doc = second))
    return RoundTrip(original = first, written = written.svg, reparsed = second)
}

private val TEMPLATE =
    """
    <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"
         width="200" height="100mm" viewBox="0 0 200 100" preserveAspectRatio="xMinYMax slice">
      <title>Card &amp; co</title>
      <style>.accent { stroke: #00ff00; stroke-width: 3 }</style>
      <defs>
        <linearGradient id="grad" x1="0%" x2="100%" gradientTransform="rotate(45)" spreadMethod="reflect">
          <stop offset="0" stop-color="red"/>
          <stop offset="1" stop-color="blue" stop-opacity="0.25"/>
        </linearGradient>
        <radialGradient id="rad" xlink:href="#grad" cx="50%" r="40%" gradientUnits="userSpaceOnUse"/>
        <clipPath id="clip" clipPathUnits="objectBoundingBox"><rect x="0" y="0" width="1" height="1"/></clipPath>
        <mask id="m" maskUnits="userSpaceOnUse" x="-10%" width="120%"><circle cx="5" cy="5" r="5" fill="white"/></mask>
        <symbol id="sym" viewBox="0 0 10 10"><path d="M0 0 L10 10 Q5 5 0 10 A 2 3 30 1 0 4 4 C1 2 3 4 5 6 Z"/></symbol>
      </defs>
      <g id="layer" transform="translate(10 20) scale(2)" opacity="0.5" data-panel="1">
        <rect id="image-1" class="accent" x="1" y="2" width="30" height="40" rx="4"
              fill="url(#grad) #ff0000" clip-path="url(#clip)" data-slot="image" data-hint="fill &quot;all&quot;"/>
        <circle cx="5" cy="6" r="7" fill="currentColor" color="#123456" stroke-dasharray="1 2 3" mask="url(#m)"/>
        <ellipse cx="1" cy="2" rx="3" fill-rule="evenodd" visibility="hidden"/>
        <line x1="0" y1="0" x2="1.5" y2="-2.25" stroke="black" stroke-linecap="round" stroke-linejoin="bevel"/>
        <polygon points="0,0 10,0 5,8" fill="none" display="none"/>
        <polyline points="1,1 2,3" shape-rendering="crispEdges" stroke-opacity="0.75"/>
        <use id="u" xlink:href="#sym" x="3" y="4" width="10" height="10"/>
        <image xlink:href="image.png" x="1" y="1" width="20" height="10" preserveAspectRatio="none"/>
        <a xlink:href="https://example.com/?a=1&amp;b=2"><rect width="1" height="1"/></a>
      </g>
      <text id="text-title" x="10 20 30" y="50" font-family="Inter, sans-serif" font-size="12" font-weight="bold"
            font-style="italic" text-anchor="middle">Hello <tspan dy="-2" fill="red">big</tspan> world</text>
    </svg>
    """.trimIndent()

class SvgWriterTest {
    @Test
    fun `a template parses back to an equal document`() =
        runTest {
            val result = roundTrip(xml = TEMPLATE)
            assertEquals(expected = result.original.structure(), actual = result.reparsed.structure())
        }

    @Test
    fun `data attributes are written in document order`() =
        runTest {
            val written = roundTrip(xml = """<svg><rect id="r" data-z="1" data-a="2" data-m="3"/></svg>""").written
            assertTrue(actual = """data-z="1" data-a="2" data-m="3"""" in written, message = written)
        }

    @Test
    fun `a data attribute set through the edit API is written`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg><rect id="image-1" width="1" height="1" data-panel="1"/></svg>""",
                    ).doc
            val edited = doc.set(svgId = "image-1", attr = Attributes.data(name = "panel"), value = "4")
            val written = writeSvg(doc = edited).svg
            assertTrue(actual = """data-panel="4"""" in written, message = written)
            assertEquals(expected = edited.structure(), actual = VektorParser.parse(xml = written).doc.structure())
        }

    @Test
    fun `ids transforms and styles are written as attributes`() =
        runTest {
            val written =
                roundTrip(
                    xml = """<svg><g id="layer" transform="translate(10 20)" style="fill: #ff0000; stroke-width: 2"/></svg>""",
                ).written
            assertTrue(
                actual =
                    """<g id="layer" transform="matrix(1 0 0 1 10 20)" fill="#ff0000" stroke-width="2"/>""" in written,
                message = written,
            )
        }

    @Test
    fun `nested translations use nonzero coordinates and preserve implicit size`() =
        runTest {
            val result =
                roundTrip(
                    xml = """<svg viewBox="0 0 100 80">
                        <svg x="5" y="-3" width="50" height="40" viewBox="0 0 10 10">
                            <svg x="4" transform="translate(-4 2)" overflow="visible"><circle r="1"/></svg>
                        </svg>
                    </svg>""",
                )
            assertTrue(
                actual =
                    """<svg x="5" y="-3" width="50" height="40" viewBox="0 0 10 10"><svg y="2" overflow="visible">""" in
                        result.written,
                message = result.written,
            )
            assertFalse(actual = "transform=" in result.written, message = result.written)
            assertEquals(expected = result.original.structure(), actual = result.reparsed.structure())
        }

    @Test
    fun `only the matrix moves outside a transformed page or mask viewport`() =
        runTest {
            val result =
                roundTrip(
                    xml = """<svg viewBox="0 0 100 80">
                        <mask id="m"><svg width="10" height="10" transform="scale(3)"><rect width="4" height="4"/></svg></mask>
                        <clipPath id="c"><circle r="10"/></clipPath>
                        <svg id="p" x="5" width="20" height="10" transform="scale(2)" overflow="visible"
                             clip-path="url(#c)" mask="url(#m)" data-page="front" data-note="a">
                            <rect width="1" height="2"/>
                        </svg>
                    </svg>""",
                )
            val page =
                """<g transform="matrix(2 0 0 2 10 0)"><svg id="p" width="20" height="10" """ +
                    """clip-path="url(#c)" mask="url(#m)" overflow="visible" data-page="front" data-note="a">"""
            assertTrue(actual = page in result.written, message = result.written)
            assertTrue(
                actual =
                    """<mask id="m"><g transform="matrix(3 0 0 3 0 0)"><svg width="10" height="10">""" in result.written,
                message = result.written,
            )
            assertEquals(
                expected = "p",
                actual =
                    result.reparsed.pages
                        .single()
                        .id,
            )
            assertEquals(
                expected =
                    result.original
                        .page(key = "front")
                        .root.viewBox,
                actual =
                    result.reparsed
                        .page(key = "front")
                        .root.viewBox,
            )
        }

    @Test
    fun `alpha multiplies inherited fill opacity and local stroke opacity independently`() =
        runTest {
            val result =
                roundTrip(
                    xml = """<svg fill-opacity="0.5" stroke-opacity="0.75">
                        <g><rect width="1" height="1" fill="#ff000033" stroke="rgba(0,255,0,0.5)" stroke-opacity="0.25"/></g>
                    </svg>""",
                )
            val paint = """fill="#ff0000" stroke="#00ff00" fill-opacity="0.1" stroke-opacity="0.125""""
            assertTrue(actual = paint in result.written, message = result.written)
        }

    @Test
    fun `alpha taken from a group colour reaches the children through the opacity they need`() =
        runTest {
            val result =
                roundTrip(
                    xml = """<svg><g fill="rgba(255, 0, 0, 0.5)" fill-opacity="0.5">
                        <circle id="both" r="1"/>
                        <circle id="colour" r="1" fill="rgba(0, 0, 255, 0.25)"/>
                        <circle id="opaque" r="1" fill="lime"/>
                        <circle id="opacity" r="1" fill-opacity="0.25"/>
                        <text>a<tspan fill="blue">b</tspan></text>
                    </g></svg>""",
                )
            val group =
                """<g fill="#ff0000" fill-opacity="0.25"><circle id="both" cx="0" cy="0" r="1"/>""" +
                    """<circle id="colour" cx="0" cy="0" r="1" fill="#0000ff" fill-opacity="0.125"/>""" +
                    """<circle id="opaque" cx="0" cy="0" r="1" fill="#00ff00" fill-opacity="0.5"/>""" +
                    """<circle id="opacity" cx="0" cy="0" r="1" fill-opacity="0.125"/>""" +
                    """<text>a<tspan fill="#0000ff" fill-opacity="0.5">b</tspan></text></g>"""
            assertTrue(actual = group in result.written, message = result.written)
        }

    @Test
    fun `a colour keeps its alpha where an opacity property would change the drawing`() =
        runTest {
            val result =
                roundTrip(
                    xml = """<svg><defs><g id="used">
                            <circle id="inherits" r="1" fill="#ff000080"/>
                            <circle id="own" r="1" fill="rgba(255, 0, 0, 0.5)" fill-opacity="1"/>
                        </g>
                        <g id="context" fill="#ff000080" fill-opacity="1"><circle r="1" fill="context-fill" fill-opacity="0.5"/></g></defs>
                        <use href="#context"/>
                        <g id="around" fill="#ff000080">
                            <use id="copy" href="#used" x="0" y="0" stroke="#ff000080" fill-opacity="0.5"/>
                        </g>
                        <circle id="fallback" r="1" fill="url(#none) #ff000080"/>
                        <circle id="current" r="1" fill="currentColor" color="#ff000080"/>
                        <circle id="fraction" r="1" fill="currentColor" color="rgba(50%, 0%, 0%, 0.5)"/>
                    </svg>""",
                )
            for (element in listOf(
                """<circle id="inherits" cx="0" cy="0" r="1" fill="#ff000080"/>""",
                """<circle id="own" cx="0" cy="0" r="1" fill="#ff0000" fill-opacity="0.5"/>""",
                """<g id="context" fill="#ff000080" fill-opacity="1">""",
                """<g id="around" fill="#ff000080">""",
                """<use id="copy" xlink:href="#used" x="0" y="0" stroke="#ff000080" fill-opacity="0.5"/>""",
                """<circle id="fallback" cx="0" cy="0" r="1" fill="url(#none) #ff000080"/>""",
                """<circle id="current" cx="0" cy="0" r="1" fill="currentColor" color="#ff000080"/>""",
                """<circle id="fraction" cx="0" cy="0" r="1" fill="currentColor" color="rgba(127.5, 0, 0, 0.5)"/>""",
            )) {
                assertTrue(actual = element in result.written, message = "$element\n${result.written}")
            }
        }

    @Test
    fun `writeSvg keeps currentColor on the outer element and bakes no color into it`() =
        runTest {
            val result =
                roundTrip(
                    xml = """<svg xmlns="http://www.w3.org/2000/svg" width="100" height="50">
                        <g fill="currentColor" color="red"><rect width="50" height="50" color="blue"/></g>
                        <text fill="currentColor" color="red" y="40" x="55" font-size="40"><tspan color="blue">A</tspan></text>
                    </svg>""",
                )
            assertTrue(actual = """fill="currentColor"""" in result.written, message = result.written)
            assertTrue(actual = """color="#ff0000"""" in result.written, message = result.written)
            assertFalse(actual = """fill="#ff0000"""" in result.written, message = result.written)
            assertFalse(actual = """fill="#0000ff"""" in result.written, message = result.written)
        }

    @Test
    fun `a colour with fractional channels is written without alpha`() =
        runTest {
            val result =
                roundTrip(
                    xml = """<svg><linearGradient id="g"><stop offset="0" stop-color="rgba(50%, 0%, 0%, 0.5)" stop-opacity="0.5"/></linearGradient>
                        <circle r="1" fill="rgb(50%, 0%, 100%)" stroke="rgba(50%, 0%, 0%, 0.5)"/>
                    </svg>""",
                )
            val circle = """r="1" fill="rgb(127.5, 0, 255)" stroke="rgb(127.5, 0, 0)" stroke-opacity="0.5"/>"""
            assertTrue(actual = circle in result.written, message = result.written)
            assertTrue(
                actual = """stop-color="rgb(127.5, 0, 0)" stop-opacity="0.25"""" in result.written,
                message = result.written,
            )
        }

    @Test
    fun `a transformed nested svg keeps its transform when a use names it`() =
        runTest {
            val result =
                roundTrip(
                    xml = """<svg viewBox="0 0 100 80"><svg id="a" width="9" height="9" transform="scale(2)"><circle r="1"/></svg>
                        <svg id="b" x="3" width="9" height="9"><circle r="1"/></svg><use href="#a" x="20"/><use href="#b" x="40"/>
                    </svg>""",
                )
            assertTrue(
                actual =
                    """<svg id="a" width="9" height="9" transform="matrix(2 0 0 2 0 0)">""" in result.written,
                message = result.written,
            )
            assertTrue(
                actual = """<svg id="b" x="3" width="9" height="9">""" in result.written,
                message = result.written,
            )
            assertEquals(expected = result.original.structure(), actual = result.reparsed.structure())
        }

    @Test
    fun `gradient stops combine alpha with stop opacity and keep currentColor deferred`() =
        runTest {
            val result =
                roundTrip(
                    xml = """<svg><radialGradient id="g" color="#11223344">
                        <stop offset="0" stop-color="#00ff0033" stop-opacity="0.5"/>
                        <stop offset="1" stop-color="currentColor"/>
                    </radialGradient></svg>""",
                )
            assertTrue(
                actual = """stop-color="#00ff00" stop-opacity="0.1"""" in result.written,
                message = result.written,
            )
            assertTrue(actual = """color="#11223344"""" in result.written, message = result.written)
            assertTrue(
                actual = """stop-color="currentColor" stop-opacity="1"""" in result.written,
                message = result.written,
            )
        }

    @Test
    fun `a pattern keeps its attributes and its tile`() =
        runTest {
            val trip =
                roundTrip(
                    xml =
                        """<svg viewBox="0 0 100 50"><defs>""" +
                            """<pattern id="p" x="5%" y="1" width="10" height="8" patternUnits="userSpaceOnUse" """ +
                            """patternContentUnits="objectBoundingBox" patternTransform="rotate(30)">""" +
                            """<g fill="red"><rect width="0.5" height="0.5"/><text y="1">a</text></g></pattern>""" +
                            """<pattern id="q" href="#p" width="20"/><pattern id="empty"/></defs>""" +
                            """<rect width="40" height="40" fill="url(#p) blue" stroke="url(#q)"/></svg>""",
                )
            assertEquals(
                expected = trip.original.structure(),
                actual = trip.reparsed.structure(),
                message = trip.written,
            )
        }

    @Test
    fun `alpha inside a pattern becomes an opacity as it does outside`() =
        runTest {
            val trip =
                roundTrip(
                    xml =
                        """<svg><defs fill="rgba(255,0,0,0.5)"><pattern id="p" width="4" height="4" patternUnits="userSpaceOnUse">""" +
                            """<rect width="2" height="2" fill-opacity="0.5"/></pattern></defs>""" +
                            """<g fill-opacity="0.2"><rect width="9" height="9" fill="url(#p)"/></g></svg>""",
                )
            assertTrue(actual = "fill=\"#ff0000\" fill-opacity=\"0.5\"" in trip.written, message = trip.written)
            assertTrue(actual = "fill-opacity=\"0.25\"" in trip.written, message = trip.written)
        }

    /** The copy takes the opacity of its `<use>`, so the target keeps the alpha in its colour. */
    @Test
    fun `an element that a pattern shows with use can stand under another opacity`() =
        runTest {
            val trip =
                roundTrip(
                    xml =
                        """<svg><defs><rect id="r" width="2" height="2" fill="rgba(255,0,0,0.5)"/>""" +
                            """<pattern id="p" width="4" height="4" patternUnits="userSpaceOnUse">""" +
                            """<use href="#r" fill-opacity="0.5"/></pattern></defs><rect width="9" height="9" fill="url(#p)"/></svg>""",
                )
            assertTrue(actual = "fill=\"rgba(255, 0, 0, 0.5)\"" in trip.written, message = trip.written)
        }

    @Test
    fun `special characters are escaped`() =
        runTest {
            val result =
                roundTrip(xml = """<svg><text data-q="a &lt; &quot;b&quot; &amp; c">x &lt; y &amp; z</text></svg>""")
            val written = result.written
            assertTrue(actual = """data-q="a &lt; &quot;b&quot; &amp; c"""" in written, message = written)
            assertTrue(actual = "x &lt; y &amp; z" in written, message = written)
            assertEquals(expected = result.original.structure(), actual = result.reparsed.structure())
        }

    @Test
    fun `an unsupported element is reported and left out`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg><metadata id="about"><dc:title>x</dc:title></metadata><rect width="1" height="1"/></svg>""",
                    ).doc
            val result = writeSvg(doc = doc)
            assertFalse(actual = "metadata" in result.svg, message = result.svg)
            assertTrue(actual = "<rect" in result.svg, message = result.svg)
            val issue = result.issues.single()
            assertEquals(expected = Severity.Warning, actual = issue.severity)
            assertTrue(actual = "<metadata id=\"about\">" in issue.message, message = issue.message)
        }

    @Test
    fun `a view and a solid colour keep their attributes`() =
        runTest {
            val trip =
                roundTrip(
                    xml =
                        """<svg><view id="v" viewBox="1 2 3 4" preserveAspectRatio="none"/><view id="plain"/>""" +
                            """<solidColor id="c" solid-color="red" solid-opacity="0.5"/>""" +
                            """<rect width="9" height="9" fill="url(#c)"/></svg>""",
                )
            assertEquals(
                expected = trip.original.structure(),
                actual = trip.reparsed.structure(),
                message = trip.written,
            )
        }

    @Test
    fun `the alpha of a solid colour goes to its opacity`() =
        runTest {
            val trip =
                roundTrip(
                    xml =
                        """<svg><solidColor id="c" solid-color="rgba(255,0,0,0.5)" solid-opacity="0.5"/>""" +
                            """<rect width="9" height="9" fill="url(#c)"/></svg>""",
                )
            assertTrue(
                actual = "solid-color=\"#ff0000\" solid-opacity=\"0.25\"" in trip.written,
                message = trip.written,
            )
        }

    @Test
    fun `arc rotations read back to the same radians`() =
        runTest {
            val result = roundTrip(xml = """<svg><path d="M0 0 A 5 3 19 0 1 10 0 A 5 3 41 1 0 20 0"/></svg>""")
            assertEquals(expected = result.original.structure(), actual = result.reparsed.structure())
        }

    @Test
    fun `a data value with line breaks and a tab survives the round trip`() =
        runTest {
            val doc =
                VektorParser
                    .parse(xml = """<svg><rect id="r" width="1" height="1"/></svg>""")
                    .doc
                    .set(svgId = "r", attr = Attributes.data(name = "note"), value = "a\nb\r\nc\rd\te")
            val written = writeSvg(doc = doc)
            assertTrue(actual = "data-note=\"a&#10;b&#13;&#10;c&#13;d&#9;e\"" in written.svg, message = written.svg)
            assertEquals(expected = doc.structure(), actual = VektorParser.parse(xml = written.svg).doc.structure())
        }

    @Test
    fun `an edit API data key that is not an XML name is reported and left out`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg><rect id="r" width="1" height="1"/></svg>""",
                    ).doc
                    .set(svgId = "r", attr = Attributes.data(name = "a b"), value = "1")
            val written = writeSvg(doc = doc)
            assertFalse(actual = "a b" in written.svg, message = written.svg)
            assertTrue(
                actual =
                    written.issues
                        .single()
                        .message
                        .contains(other = "data-a b"),
                message = written.issues.toString(),
            )
            val reparsed = VektorParser.parse(xml = written.svg)
            assertTrue(
                actual = reparsed.issues.none { it.severity == Severity.Error },
                message = reparsed.issues.toString(),
            )
        }

    @Test
    fun `a control character in a data value is replaced and reported`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg><rect id="r" width="1" height="1"/></svg>""",
                    ).doc
                    .set(svgId = "r", attr = Attributes.data(name = "q"), value = "x\u0001y")
            val written = writeSvg(doc = doc)
            assertTrue(actual = "data-q=\"x\uFFFDy\"" in written.svg, message = written.svg)
            assertEquals(expected = 1, actual = written.issues.size, message = written.issues.toString())
            val reparsed = VektorParser.parse(xml = written.svg)
            assertTrue(
                actual = reparsed.issues.none { it.severity == Severity.Error },
                message = reparsed.issues.toString(),
            )
        }

    @Test
    fun `a marker keeps its attributes and content and the references to it`() =
        runTest {
            val own =
                listOf(
                    "",
                    """refX="5%" refY="-1" markerWidth="4" markerHeight="50%" markerUnits="userSpaceOnUse" orient="auto" """ +
                        """viewBox="0 0 9 9" preserveAspectRatio="xMinYMax slice" overflow="visible" """,
                    """orient="auto-start-reverse"""",
                    """orient="0.25turn"""",
                )
            for (attributes in own) {
                val trip =
                    roundTrip(
                        xml =
                            """<svg><defs><marker id="m" $attributes><path d="M0 0L1 1Z"/><text y="1">a</text></marker></defs>""" +
                                """<g marker-mid="url(#m)"><path d="M0 0H9V9" marker-start="url(#m)" marker-end="url(#missing)"/></g></svg>""",
                    )
                assertEquals(
                    expected = trip.original.structure(),
                    actual = trip.reparsed.structure(),
                    message = trip.written,
                )
            }
        }

    /** The marker takes the colour of the shape but not its opacity. */
    @Test
    fun `a shape whose marker takes its colour keeps the alpha in it`() =
        runTest {
            val shape = """<g stroke="rgba(255,0,0,0.5)"><path d="M0 0H9" marker-end="url(#m)"/></g>"""
            val markers =
                listOf(
                    "context-stroke",
                    "blue",
                ).map { """<marker id="m"><path d="M0 0L1 1Z" fill="$it"/></marker>""" }

            val written = markers.map { roundTrip(xml = "<svg>$it$shape</svg>").written }

            assertTrue(actual = "stroke=\"rgba(255, 0, 0, 0.5)\"" in written.first(), message = written.first())
            assertTrue(actual = "stroke=\"#ff0000\" stroke-opacity=\"0.5\"" in written.last(), message = written.last())
        }

    @Test
    fun `a marker that inherits a context paint also keeps the alpha in the colour`() =
        runTest {
            val marker = """<g fill="context-stroke"><marker id="m"><path d="M0 0L1 1Z"/></marker></g>"""
            val shape = """<path d="M0 0H9" stroke="rgba(255,0,0,0.5)" marker-end="url(#m)"/>"""

            val trip = roundTrip(xml = "<svg>$marker$shape</svg>")

            assertTrue(actual = "stroke=\"rgba(255, 0, 0, 0.5)\"" in trip.written, message = trip.written)
        }
}
