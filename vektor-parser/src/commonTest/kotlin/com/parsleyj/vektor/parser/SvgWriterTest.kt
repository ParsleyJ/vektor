package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.set
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The document's tree with every `NodeId` blanked: parses mint fresh ids (ADR-0027 §5). */
internal fun SvgDocument.structure(): String = root.toString().replace(Regex("NodeId\\(raw=-?\\d+\\)"), "NodeId")

private data class RoundTrip(
    val original: SvgDocument,
    val written: String,
    val reparsed: SvgDocument,
)

/** Parse [xml], write it, and parse the output again. */
private suspend fun roundTrip(xml: String): RoundTrip {
    val first = VektorParser.parse(xml).doc
    val written = writeSvg(first)
    assertEquals(emptyList(), written.issues, "unexpected writer issues")
    return RoundTrip(first, written.svg, VektorParser.parse(written.svg).doc)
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
          <stop offset="1" stop-color="rgba(0, 0, 255, 0.5)" stop-opacity="0.25"/>
        </linearGradient>
        <radialGradient id="rad" xlink:href="#grad" cx="50%" r="40%" gradientUnits="userSpaceOnUse"/>
        <clipPath id="clip" clipPathUnits="objectBoundingBox"><rect x="0" y="0" width="1" height="1"/></clipPath>
        <mask id="m" maskUnits="userSpaceOnUse" x="-10%" width="120%"><circle cx="5" cy="5" r="5" fill="white"/></mask>
        <symbol id="sym" viewBox="0 0 10 10"><path d="M0 0 L10 10 Q5 5 0 10 A 2 3 30 1 0 4 4 C1 2 3 4 5 6 Z"/></symbol>
      </defs>
      <g id="layer" transform="translate(10 20) scale(2)" opacity="0.5" data-page="1">
        <rect id="photo-1" class="accent" x="1" y="2" width="30" height="40" rx="4"
              fill="url(#grad) #ff0000" clip-path="url(#clip)" data-slot="photo" data-hint="fill &quot;all&quot;"/>
        <circle cx="5" cy="6" r="7" fill="currentColor" color="#123456" stroke-dasharray="1 2 3" mask="url(#m)"/>
        <ellipse cx="1" cy="2" rx="3" fill-rule="evenodd" visibility="hidden"/>
        <line x1="0" y1="0" x2="1.5" y2="-2.25" stroke="black" stroke-linecap="round" stroke-linejoin="bevel"/>
        <polygon points="0,0 10,0 5,8" fill="none" display="none"/>
        <polyline points="1,1 2,3" shape-rendering="crispEdges" stroke-opacity="0.75"/>
        <use id="u" xlink:href="#sym" x="3" y="4" width="10" height="10"/>
        <image xlink:href="photo.png" x="1" y="1" width="20" height="10" preserveAspectRatio="none"/>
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
            val result = roundTrip(TEMPLATE)
            assertEquals(result.original.structure(), result.reparsed.structure())
        }

    @Test
    fun `writing twice gives the same text`() =
        runTest {
            val result = roundTrip(TEMPLATE)
            assertEquals(result.written, writeSvg(result.reparsed).svg)
        }

    @Test
    fun `data attributes are written in document order`() =
        runTest {
            val written = roundTrip("""<svg><rect id="r" data-z="1" data-a="2" data-m="3"/></svg>""").written
            assertTrue("""data-z="1" data-a="2" data-m="3"""" in written, written)
        }

    @Test
    fun `a data attribute set through the edit API is written`() =
        runTest {
            val doc = VektorParser.parse("""<svg><rect id="photo-1" width="1" height="1" data-page="1"/></svg>""").doc
            val edited = doc.set("photo-1", Attributes.data("page"), "4")
            val written = writeSvg(edited).svg
            assertTrue("""data-page="4"""" in written, written)
            assertEquals(edited.structure(), VektorParser.parse(written).doc.structure())
        }

    @Test
    fun `ids transforms and styles are written as attributes`() =
        runTest {
            val written =
                roundTrip(
                    """<svg><g id="layer" transform="translate(10 20)" style="fill: #ff0000; stroke-width: 2"/></svg>""",
                ).written
            assertTrue("""<g id="layer" transform="matrix(1 0 0 1 10 20)" fill="#ff0000" stroke-width="2"/>""" in written, written)
        }

    @Test
    fun `special characters are escaped`() =
        runTest {
            val result =
                roundTrip("""<svg><text data-q="a &lt; &quot;b&quot; &amp; c">x &lt; y &amp; z</text></svg>""")
            val written = result.written
            assertTrue("""data-q="a &lt; &quot;b&quot; &amp; c"""" in written, written)
            assertTrue("x &lt; y &amp; z" in written, written)
            assertEquals(result.original.structure(), result.reparsed.structure())
        }

    @Test
    fun `an unsupported element is reported and left out`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        """<svg><defs><filter id="blur"><feGaussianBlur stdDeviation="2"/></filter></defs><rect width="1" height="1"/></svg>""",
                    ).doc
            val result = writeSvg(doc)
            assertFalse("filter" in result.svg, result.svg)
            assertTrue("<rect" in result.svg, result.svg)
            val issue = result.issues.single()
            assertEquals(Severity.Warning, issue.severity)
            assertTrue("<filter id=\"blur\">" in issue.message, issue.message)
        }

    @Test
    fun `an unsupported presentation property is reported by name`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        """<svg><rect id="r" width="1" height="1" fill="red" style="mix-blend-mode: multiply"/></svg>""",
                    ).doc
            val result = writeSvg(doc)
            assertFalse("mix-blend-mode" in result.svg, result.svg)
            assertTrue("fill=\"#ff0000\"" in result.svg, result.svg)
            val issue = result.issues.single()
            assertTrue("<rect id=\"r\">" in issue.message && "'mix-blend-mode'" in issue.message, issue.message)
        }

    @Test
    fun `arc rotations read back to the same radians`() =
        runTest {
            val result = roundTrip("""<svg><path d="M0 0 A 5 3 19 0 1 10 0 A 5 3 41 1 0 20 0"/></svg>""")
            assertEquals(result.original.structure(), result.reparsed.structure())
        }

    @Test
    fun `a data value with line breaks and a tab survives the round trip`() =
        runTest {
            val doc =
                VektorParser
                    .parse("""<svg><rect id="r" width="1" height="1"/></svg>""")
                    .doc
                    .set("r", Attributes.data("note"), "a\nb\r\nc\rd\te")
            val written = writeSvg(doc)
            assertTrue("data-note=\"a&#10;b&#13;&#10;c&#13;d&#9;e\"" in written.svg, written.svg)
            assertEquals(doc.structure(), VektorParser.parse(written.svg).doc.structure())
        }

    @Test
    fun `an edit API data key that is not an XML name is reported and left out`() =
        runTest {
            val doc = VektorParser.parse("""<svg><rect id="r" width="1" height="1"/></svg>""").doc.set("r", Attributes.data("a b"), "1")
            val written = writeSvg(doc)
            assertFalse("a b" in written.svg, written.svg)
            assertTrue(
                written.issues
                    .single()
                    .message
                    .contains("data-a b"),
                written.issues.toString(),
            )
            val reparsed = VektorParser.parse(written.svg)
            assertTrue(reparsed.issues.none { it.severity == Severity.Error }, reparsed.issues.toString())
        }

    @Test
    fun `a control character in a data value is replaced and reported`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        """<svg><rect id="r" width="1" height="1"/></svg>""",
                    ).doc
                    .set("r", Attributes.data("q"), "x\u0001y")
            val written = writeSvg(doc)
            assertTrue("data-q=\"x\uFFFDy\"" in written.svg, written.svg)
            assertEquals(1, written.issues.size, written.issues.toString())
            val reparsed = VektorParser.parse(written.svg)
            assertTrue(reparsed.issues.none { it.severity == Severity.Error }, reparsed.issues.toString())
        }

    @Test
    fun `a marker reference is dropped with its marker`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        """<svg><defs><marker id="m"/></defs><path id="p" d="M0 0 L1 1" marker-end="url(#m)"/></svg>""",
                    ).doc
            val written = writeSvg(doc)
            assertFalse("marker" in written.svg, written.svg)
            assertTrue(written.issues.any { "'marker-end'" in it.message && "<marker>" in it.message }, written.issues.toString())
        }
}
