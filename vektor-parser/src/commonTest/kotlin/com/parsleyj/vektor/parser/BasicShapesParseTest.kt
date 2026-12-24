package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for the elements: the five basic shapes
 * (`rect`, `ellipse`, `line`, `polygon`, `polyline`), the paint forms
 * (`none` / `currentColor` / colors), the `points` list grammar, and
 * the parse-only a11y elements (`title`, `desc`, `metadata`).
 */
class BasicShapesParseTest {
    @Test
    fun `parses rect geometry and fill`() =
        runTest {
            val rect =
                assertIs<SvgRect>(
                    parseSingleChild("""<rect x="20" y="30" width="160" height="100" fill="#080"/>"""),
                )
            assertEquals(20f, rect.x)
            assertEquals(30f, rect.y)
            assertEquals(160f, rect.width)
            assertEquals(100f, rect.height)
            assertNull(rect.rx)
            assertNull(rect.ry)
            assertEquals<Paint?>(
                Paint.Solid(Color.Resolved(0f, 136f / 255f, 0f, 1f)),
                rect.style.fill,
            )
        }

    // ---- rect -----------------------------------------------------------

    @Test
    fun `rect x y default to zero and missing radii stay unset`() =
        runTest {
            val rect =
                assertIs<SvgRect>(
                    parseSingleChild("""<rect width="10" height="10" rx="3"/>"""),
                )
            assertEquals(0f, rect.x)
            assertEquals(0f, rect.y)
            assertEquals(3f, rect.rx)
            assertNull(rect.ry)
        }

    // Pin set A: malformed float attr falls back to its default and warns once.
    @Test
    fun `malformed circle cx falls back to zero and records exactly one warning naming cx`() =
        runTest {
            val result = VektorParser.parse("""<svg><circle cx="abc" r="1"/></svg>""")
            val circle = assertIs<SvgCircle>(result.doc.root.children[0])
            assertEquals(0f, circle.cx, "a malformed cx must fall back to the 0f default")
            assertEquals(1f, circle.r, "the sibling valid attribute must still parse")
            assertEquals(
                1,
                result.issues.count { it.severity == Severity.Warning && "cx" in it.message },
                "exactly one cx warning expected; got ${result.issues}",
            )
        }

    // ---- float-attr funnel (readFloatAttr → readAttr) -------------
    // cx/cy/x/y/r/rx/ry etc. are read through the folded float funnel. After
    // folding they (a) keep the same unset/default fallback and one warning,
    // (b) emit the canonical phrasing, and (c) honour `inherit` with no warning.

    @Test
    fun `malformed rect x falls back to zero and records exactly one warning naming x`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect x="abc" width="10" height="10"/></svg>""")
            val rect = assertIs<SvgRect>(result.doc.root.children[0])
            assertEquals(0f, rect.x, "a malformed x must fall back to the 0f default")
            assertEquals(
                1,
                result.issues.count { it.severity == Severity.Warning && "x" in it.message },
                "exactly one x warning expected; got ${result.issues}",
            )
        }

    // Pin set B: the canonical readAttr phrasing.
    @Test
    fun `malformed float attr warning uses the canonical treating-as-unset phrasing`() =
        runTest {
            val result = VektorParser.parse("""<svg><circle cx="abc" r="1"/></svg>""")
            assertTrue(
                result.issues.any {
                    it.severity == Severity.Warning &&
                        it.message == """could not parse cx="abc"; treating as unset"""
                },
                "expected the canonical readAttr phrasing for cx; got ${result.issues}",
            )
        }

    // Pin set C: inherit short-circuits to the caller default with no warning
    // via readAttr's inherit guard.
    @Test
    fun `circle cx inherit falls back to zero without warning`() =
        runTest {
            val result = VektorParser.parse("""<svg><circle cx="inherit" r="1"/></svg>""")
            val circle = assertIs<SvgCircle>(result.doc.root.children[0])
            assertEquals(0f, circle.cx, "inherit unsets the read, so the caller-side 0f default applies")
            assertTrue(
                result.issues.none { it.severity == Severity.Warning },
                "inherit is legal and must not warn; got ${result.issues}",
            )
        }

    @Test
    fun `rect with negative width parses as-is and records a warning`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect width="-5" height="10"/></svg>""")
            val rect = assertIs<SvgRect>(result.doc.root.children[0])
            assertEquals(-5f, rect.width)
            assertTrue(
                result.issues.any { it.severity == Severity.Warning },
                "expected a warning for negative width; issues: ${result.issues}",
            )
        }

    /**
     * The negative-size warning quotes the AUTHORED attribute text, never the
     * parsed `Float`. A percentage is the sharp case: the resolved number is a
     * `Float` whose rendering — and on Kotlin/JS whose very digits, since JS
     * evaluates `Float` arithmetic in double precision — is target-dependent,
     * so echoing it would make `ParseResult.issues` differ per platform.
     */
    @Test
    fun `negative percentage size warns with the authored text not the resolved number`() =
        runTest {
            val result = VektorParser.parse("""<svg width="100" height="100"><rect width="-50%" height="10"/></svg>""")
            val warnings = result.issues.filter { it.severity == Severity.Warning }
            assertEquals(1, warnings.size, "expected exactly one warning; got ${result.issues}")
            assertEquals("""negative width="-50%"; element will not render""", warnings[0].message)
        }

    @Test
    fun `parses ellipse geometry`() =
        runTest {
            val ellipse =
                assertIs<SvgEllipse>(
                    parseSingleChild("""<ellipse cx="50" cy="40" rx="20" ry="10"/>"""),
                )
            assertEquals(50f, ellipse.cx)
            assertEquals(40f, ellipse.cy)
            assertEquals(20f, ellipse.rx)
            assertEquals(10f, ellipse.ry)
        }

    // ---- ellipse / line ---------------------------------------------------

    @Test
    fun `parses line endpoints`() =
        runTest {
            val line =
                assertIs<SvgLine>(
                    parseSingleChild("""<line x1="1" y1="2" x2="3" y2="4"/>"""),
                )
            assertEquals(1f, line.x1)
            assertEquals(2f, line.y1)
            assertEquals(3f, line.x2)
            assertEquals(4f, line.y2)
        }

    @Test
    fun `parses polygon points with mixed comma and whitespace separators`() =
        runTest {
            val polygon =
                assertIs<SvgPolygon>(
                    parseSingleChild("""<polygon points="0,0 10 0, 5,8"/>"""),
                )
            assertEquals(
                persistentListOf(Point(0f, 0f), Point(10f, 0f), Point(5f, 8f)),
                polygon.points,
            )
        }

    // ---- polygon / polyline ------------------------------------------------

    @Test
    fun `packed coordinates preserve every point`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                        <polygon points="0 0 60 0 60 60 40-0 0 60"/>
                        <polyline points=".5.5 1e-2-3"/>
                    </svg>""",
                )
            val children = result.doc.root.children
            assertEquals(
                listOf(Point(0f, 0f), Point(60f, 0f), Point(60f, 60f), Point(40f, -0f), Point(0f, 60f)),
                assertIs<SvgPolygon>(children[0]).points,
            )
            assertEquals(listOf(Point(0.5f, 0.5f), Point(0.01f, -3f)), assertIs<SvgPolyline>(children[1]).points)
            assertTrue(result.issues.isEmpty(), result.issues.toString())
        }

    /** @covers SVG11.9.6.01 */
    @Test
    fun `broken or odd packed points keep complete pairs and warn once`() =
        runTest {
            for (tail in listOf("3", "3-", "3 4px", "3 4e+", "3 1.2x5 6")) {
                val result = VektorParser.parse("""<svg><polyline points="1-2 $tail"/></svg>""")
                val polyline = assertIs<SvgPolyline>(result.doc.root.children[0])
                assertEquals(listOf(Point(1f, -2f)), polyline.points, tail)
                val issue = result.issues.single()
                assertEquals(Severity.Warning, issue.severity)
                assertEquals("malformed points list; rendering the first 1 point(s)", issue.message)
            }
        }

    @Test
    fun `extra commas between points are skipped`() =
        runTest {
            val result = VektorParser.parse("""<svg><polyline points=",1-2,,3 , 4,"/></svg>""")
            val polyline = assertIs<SvgPolyline>(result.doc.root.children[0])
            assertEquals(listOf(Point(1f, -2f), Point(3f, 4f)), polyline.points)
            assertTrue(result.issues.isEmpty(), result.issues.toString())
        }

    @Test
    fun `parses polyline points`() =
        runTest {
            val polyline =
                assertIs<SvgPolyline>(
                    parseSingleChild("""<polyline points="1,1 2,2"/>"""),
                )
            assertEquals(persistentListOf(Point(1f, 1f), Point(2f, 2f)), polyline.points)
        }

    /** @covers SVG11.9.7.01 */
    @Test
    fun `odd trailing coordinate is dropped with a warning`() =
        runTest {
            val result = VektorParser.parse("""<svg><polygon points="0,0 10,0 5"/></svg>""")
            val polygon = assertIs<SvgPolygon>(result.doc.root.children[0])
            assertEquals(persistentListOf(Point(0f, 0f), Point(10f, 0f)), polygon.points)
            assertTrue(result.issues.any { it.severity == Severity.Warning })
        }

    /** @covers SVG11.9.6.01 */
    @Test
    fun `polyline with an odd coordinate count drops the trailing coordinate`() =
        runTest {
            val result = VektorParser.parse("""<svg><polyline points="0,0 10,0 5"/></svg>""")
            val polyline = assertIs<SvgPolyline>(result.doc.root.children[0])
            assertEquals(persistentListOf(Point(0f, 0f), Point(10f, 0f)), polyline.points)
            assertTrue(result.issues.any { it.severity == Severity.Warning })
        }

    @Test
    fun `non-numeric token stops the points list at the last valid pair`() =
        runTest {
            val result = VektorParser.parse("""<svg><polyline points="0,0 10,0 oops,3 7,7"/></svg>""")
            val polyline = assertIs<SvgPolyline>(result.doc.root.children[0])
            assertEquals(persistentListOf(Point(0f, 0f), Point(10f, 0f)), polyline.points)
            assertTrue(result.issues.any { it.severity == Severity.Warning })
        }

    @Test
    fun `missing points attribute parses as an empty list`() =
        runTest {
            val polygon = assertIs<SvgPolygon>(parseSingleChild("""<polygon/>"""))
            assertEquals(0, polygon.points.size)
        }

    @Test
    fun `fill none parses to Paint None`() =
        runTest {
            val rect =
                assertIs<SvgRect>(
                    parseSingleChild("""<rect width="1" height="1" fill="none"/>"""),
                )
            assertEquals<Paint?>(Paint.None, rect.style.fill)
        }

    // ---- paint forms ---------------------------------------------------------

    @Test
    fun `fill currentColor parses to Paint CurrentColor`() =
        runTest {
            val circle =
                assertIs<SvgCircle>(
                    parseSingleChild("""<circle r="1" fill="currentColor"/>"""),
                )
            assertEquals<Paint?>(Paint.CurrentColor, circle.style.fill)
        }

    @Test
    fun `url paint reference parses to Paint Ref`() =
        runTest {
            // SEMANTIC MIGRATION: url(#id) now parses to Paint.Ref
            // (the 06-era behavior was warn + unset). The ref stays unresolved
            // until gradients land; rendering skips it per spec.
            val result = VektorParser.parse("""<svg><rect width="1" height="1" fill="url(#g)"/></svg>""")
            val rect = assertIs<SvgRect>(result.doc.root.children[0])
            assertEquals(Paint.Ref("g"), rect.style.fill)
            assertTrue(
                result.issues.none { it.severity == Severity.Warning },
                "a plain url(#id) paint must not warn; got ${result.issues}",
            )
        }

    @Test
    fun `parses title text content`() =
        runTest {
            val title = assertIs<SvgTitle>(parseSingleChild("""<title>Simple case</title>"""))
            assertEquals("Simple case", title.text)
        }

    // ---- a11y elements ----------------------------------------------------------

    @Test
    fun `parses desc text content trimmed`() =
        runTest {
            val desc =
                assertIs<SvgDesc>(
                    parseSingleChild(
                        """<desc>
                    multi-line description
                </desc>""",
                    ),
                )
            assertEquals("multi-line description", desc.text)
        }

    @Test
    fun `parses metadata inner XML verbatim`() =
        runTest {
            val metadata =
                assertIs<SvgMetadata>(
                    parseSingleChild("""<metadata><rdf:RDF about="x"><y/></rdf:RDF></metadata>"""),
                )
            assertEquals("""<rdf:RDF about="x"><y/></rdf:RDF>""", metadata.rawXml)
        }

    @Test
    fun `empty a11y elements parse with empty content`() =
        runTest {
            val title = assertIs<SvgTitle>(parseSingleChild("""<title/>"""))
            assertEquals("", title.text)
            val metadata = assertIs<SvgMetadata>(parseSingleChild("""<metadata></metadata>"""))
            assertEquals("", metadata.rawXml)
        }

    @Test
    fun `title inside a shape is skipped not attached`() =
        runTest {
            // Shapes are not containers in the model; their <title> children
            // stay out of the tree until/unless that changes.
            val result = VektorParser.parse("""<svg><circle r="5"><title>inner</title></circle></svg>""")
            assertEquals(1, result.doc.root.children.size)
            assertIs<SvgCircle>(result.doc.root.children[0])
        }

    @Test
    fun `multiple shapes parse in document order`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                <rect width="1" height="1"/>
                <ellipse cx="0" cy="0" rx="1" ry="1"/>
                <line x1="0" y1="0" x2="1" y2="1"/>
                <polygon points="0,0 1,0 1,1"/>
                <polyline points="0,0 1,1"/>
                <circle r="1"/>
            </svg>""",
                )
            val kinds =
                result.doc.root.children
                    .map { it::class.simpleName }
            assertEquals(
                listOf("SvgRect", "SvgEllipse", "SvgLine", "SvgPolygon", "SvgPolyline", "SvgCircle"),
                kinds,
            )
        }

    private suspend fun parseSingleChild(svgBody: String): SvgNode {
        val result = VektorParser.parse("<svg>$svgBody</svg>")
        assertEquals(
            1,
            result.doc.root.children.size,
            "expected one parsed child; issues: ${result.issues}",
        )
        return result.doc.root.children[0]
    }
}
