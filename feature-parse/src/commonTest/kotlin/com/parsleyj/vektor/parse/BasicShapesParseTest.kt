package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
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
                    value =
                        parseSingleChild(
                            svgBody = """<rect x="20" y="30" width="160" height="100" fill="#080"/>""",
                        ),
                )
            assertEquals(expected = 20f, actual = rect.x)
            assertEquals(expected = 30f, actual = rect.y)
            assertEquals(expected = 160f, actual = rect.width)
            assertEquals(expected = 100f, actual = rect.height)
            assertNull(actual = rect.rx)
            assertNull(actual = rect.ry)
            assertEquals<Paint?>(
                expected = Paint.Solid(color = Color.Resolved(r = 0f, g = 136f / 255f, b = 0f, a = 1f)),
                actual = rect.style.fill,
            )
        }

    // ---- rect -----------------------------------------------------------

    @Test
    fun `rect x y default to zero and missing radii stay unset`() =
        runTest {
            val rect =
                assertIs<SvgRect>(
                    value = parseSingleChild(svgBody = """<rect width="10" height="10" rx="3"/>"""),
                )
            assertEquals(expected = 0f, actual = rect.x)
            assertEquals(expected = 0f, actual = rect.y)
            assertEquals(expected = 3f, actual = rect.rx)
            assertNull(actual = rect.ry)
        }

    // Pin set A: malformed float attr falls back to its default and warns once.
    @Test
    fun `malformed circle cx falls back to zero and records exactly one warning naming cx`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><circle cx="abc" r="1"/></svg>""")
            val circle = assertIs<SvgCircle>(value = result.doc.root.children[0])
            assertEquals(expected = 0f, actual = circle.cx, message = "a malformed cx must fall back to the 0f default")
            assertEquals(expected = 1f, actual = circle.r, message = "the sibling valid attribute must still parse")
            assertEquals(
                expected = 1,
                actual = result.issues.count { it.severity == Severity.Warning && "cx" in it.message },
                message = "exactly one cx warning expected; got ${result.issues}",
            )
        }

    // ---- float-attr funnel (readFloatAttr → readAttr) -------------
    // cx/cy/x/y/r/rx/ry etc. are read through the folded float funnel. After
    // folding they (a) keep the same unset/default fallback and one warning,
    // (b) emit the canonical phrasing, and (c) honour `inherit` with no warning.

    @Test
    fun `malformed rect x falls back to zero and records exactly one warning naming x`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect x="abc" width="10" height="10"/></svg>""")
            val rect = assertIs<SvgRect>(value = result.doc.root.children[0])
            assertEquals(expected = 0f, actual = rect.x, message = "a malformed x must fall back to the 0f default")
            assertEquals(
                expected = 1,
                actual = result.issues.count { it.severity == Severity.Warning && "x" in it.message },
                message = "exactly one x warning expected; got ${result.issues}",
            )
        }

    // Pin set B: the canonical readAttr phrasing.
    @Test
    fun `malformed float attr warning uses the canonical treating-as-unset phrasing`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><circle cx="abc" r="1"/></svg>""")
            assertTrue(
                actual =
                    result.issues.any {
                        it.severity == Severity.Warning &&
                            it.message == """could not parse cx="abc"; treating as unset"""
                    },
                message = "expected the canonical readAttr phrasing for cx; got ${result.issues}",
            )
        }

    // Pin set C: inherit short-circuits to the caller default with no warning
    // via readAttr's inherit guard.
    @Test
    fun `circle cx inherit falls back to zero without warning`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><circle cx="inherit" r="1"/></svg>""")
            val circle = assertIs<SvgCircle>(value = result.doc.root.children[0])
            assertEquals(
                expected = 0f,
                actual = circle.cx,
                message = "inherit unsets the read, so the caller-side 0f default applies",
            )
            assertTrue(
                actual = result.issues.none { it.severity == Severity.Warning },
                message = "inherit is legal and must not warn; got ${result.issues}",
            )
        }

    @Test
    fun `rect with negative width parses as-is and records a warning`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect width="-5" height="10"/></svg>""")
            val rect = assertIs<SvgRect>(value = result.doc.root.children[0])
            assertEquals(expected = -5f, actual = rect.width)
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning },
                message = "expected a warning for negative width; issues: ${result.issues}",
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
            val result =
                VektorParser.parse(
                    xml = """<svg width="100" height="100"><rect width="-50%" height="10"/></svg>""",
                )
            val warnings = result.issues.filter { it.severity == Severity.Warning }
            assertEquals(
                expected = 1,
                actual = warnings.size,
                message = "expected exactly one warning; got ${result.issues}",
            )
            assertEquals(expected = """negative width="-50%"; element will not render""", actual = warnings[0].message)
        }

    @Test
    fun `parses ellipse geometry`() =
        runTest {
            val ellipse =
                assertIs<SvgEllipse>(
                    value = parseSingleChild(svgBody = """<ellipse cx="50" cy="40" rx="20" ry="10"/>"""),
                )
            assertEquals(expected = 50f, actual = ellipse.cx)
            assertEquals(expected = 40f, actual = ellipse.cy)
            assertEquals(expected = 20f, actual = ellipse.rx)
            assertEquals(expected = 10f, actual = ellipse.ry)
        }

    // ---- ellipse / line ---------------------------------------------------

    @Test
    fun `parses line endpoints`() =
        runTest {
            val line =
                assertIs<SvgLine>(
                    value = parseSingleChild(svgBody = """<line x1="1" y1="2" x2="3" y2="4"/>"""),
                )
            assertEquals(expected = 1f, actual = line.x1)
            assertEquals(expected = 2f, actual = line.y1)
            assertEquals(expected = 3f, actual = line.x2)
            assertEquals(expected = 4f, actual = line.y2)
        }

    @Test
    fun `parses polygon points with mixed comma and whitespace separators`() =
        runTest {
            val polygon =
                assertIs<SvgPolygon>(
                    value = parseSingleChild(svgBody = """<polygon points="0,0 10 0, 5,8"/>"""),
                )
            assertEquals(
                expected = persistentListOf(Point(x = 0f, y = 0f), Point(x = 10f, y = 0f), Point(x = 5f, y = 8f)),
                actual = polygon.points,
            )
        }

    // ---- polygon / polyline ------------------------------------------------

    @Test
    fun `packed coordinates preserve every point`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                        <polygon points="0 0 60 0 60 60 40-0 0 60"/>
                        <polyline points=".5.5 1e-2-3"/>
                    </svg>""",
                )
            val children = result.doc.root.children
            assertEquals(
                expected =
                    listOf(
                        Point(x = 0f, y = 0f),
                        Point(x = 60f, y = 0f),
                        Point(x = 60f, y = 60f),
                        Point(x = 40f, y = -0f),
                        Point(x = 0f, y = 60f),
                    ),
                actual = assertIs<SvgPolygon>(value = children[0]).points,
            )
            assertEquals(
                expected = listOf(Point(x = 0.5f, y = 0.5f), Point(x = 0.01f, y = -3f)),
                actual = assertIs<SvgPolyline>(value = children[1]).points,
            )
            assertTrue(actual = result.issues.isEmpty(), message = result.issues.toString())
        }

    /** @covers SVG11.9.6.01 */
    @Test
    fun `broken or odd packed points keep complete pairs and warn once`() =
        runTest {
            for (tail in listOf("3", "3-", "3 4px", "3 4e+", "3 1.2x5 6")) {
                val result = VektorParser.parse(xml = """<svg><polyline points="1-2 $tail"/></svg>""")
                val polyline = assertIs<SvgPolyline>(value = result.doc.root.children[0])
                assertEquals(
                    expected = listOf(element = Point(x = 1f, y = -2f)),
                    actual = polyline.points,
                    message = tail,
                )
                val issue = result.issues.single()
                assertEquals(expected = Severity.Warning, actual = issue.severity)
                assertEquals(expected = "malformed points list; rendering the first 1 point(s)", actual = issue.message)
            }
        }

    @Test
    fun `extra commas between points are skipped`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><polyline points=",1-2,,3 , 4,"/></svg>""")
            val polyline = assertIs<SvgPolyline>(value = result.doc.root.children[0])
            assertEquals(expected = listOf(Point(x = 1f, y = -2f), Point(x = 3f, y = 4f)), actual = polyline.points)
            assertTrue(actual = result.issues.isEmpty(), message = result.issues.toString())
        }

    @Test
    fun `parses polyline points`() =
        runTest {
            val polyline =
                assertIs<SvgPolyline>(
                    value = parseSingleChild(svgBody = """<polyline points="1,1 2,2"/>"""),
                )
            assertEquals(
                expected = persistentListOf(Point(x = 1f, y = 1f), Point(x = 2f, y = 2f)),
                actual = polyline.points,
            )
        }

    /** @covers SVG11.9.7.01 */
    @Test
    fun `odd trailing coordinate is dropped with a warning`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><polygon points="0,0 10,0 5"/></svg>""")
            val polygon = assertIs<SvgPolygon>(value = result.doc.root.children[0])
            assertEquals(
                expected = persistentListOf(Point(x = 0f, y = 0f), Point(x = 10f, y = 0f)),
                actual = polygon.points,
            )
            assertTrue(actual = result.issues.any { it.severity == Severity.Warning })
        }

    /** @covers SVG11.9.6.01 */
    @Test
    fun `polyline with an odd coordinate count drops the trailing coordinate`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><polyline points="0,0 10,0 5"/></svg>""")
            val polyline = assertIs<SvgPolyline>(value = result.doc.root.children[0])
            assertEquals(
                expected = persistentListOf(Point(x = 0f, y = 0f), Point(x = 10f, y = 0f)),
                actual = polyline.points,
            )
            assertTrue(actual = result.issues.any { it.severity == Severity.Warning })
        }

    @Test
    fun `non-numeric token stops the points list at the last valid pair`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><polyline points="0,0 10,0 oops,3 7,7"/></svg>""")
            val polyline = assertIs<SvgPolyline>(value = result.doc.root.children[0])
            assertEquals(
                expected = persistentListOf(Point(x = 0f, y = 0f), Point(x = 10f, y = 0f)),
                actual = polyline.points,
            )
            assertTrue(actual = result.issues.any { it.severity == Severity.Warning })
        }

    @Test
    fun `missing points attribute parses as an empty list`() =
        runTest {
            val polygon = assertIs<SvgPolygon>(value = parseSingleChild(svgBody = """<polygon/>"""))
            assertEquals(expected = 0, actual = polygon.points.size)
        }

    @Test
    fun `fill none parses to Paint None`() =
        runTest {
            val rect =
                assertIs<SvgRect>(
                    value = parseSingleChild(svgBody = """<rect width="1" height="1" fill="none"/>"""),
                )
            assertEquals<Paint?>(expected = Paint.None, actual = rect.style.fill)
        }

    // ---- paint forms ---------------------------------------------------------

    @Test
    fun `fill currentColor parses to Paint CurrentColor`() =
        runTest {
            val circle =
                assertIs<SvgCircle>(
                    value = parseSingleChild(svgBody = """<circle r="1" fill="currentColor"/>"""),
                )
            assertEquals<Paint?>(expected = Paint.CurrentColor, actual = circle.style.fill)
        }

    @Test
    fun `url paint reference parses to Paint Ref`() =
        runTest {
            // SEMANTIC MIGRATION: url(#id) now parses to Paint.Ref
            // (the 06-era behavior was warn + unset). The ref stays unresolved
            // until gradients land; rendering skips it per spec.
            val result = VektorParser.parse(xml = """<svg><rect width="1" height="1" fill="url(#g)"/></svg>""")
            val rect = assertIs<SvgRect>(value = result.doc.root.children[0])
            assertEquals(expected = Paint.Ref(id = "g"), actual = rect.style.fill)
            assertTrue(
                actual = result.issues.none { it.severity == Severity.Warning },
                message = "a plain url(#id) paint must not warn; got ${result.issues}",
            )
        }

    @Test
    fun `parses title text content`() =
        runTest {
            val title = assertIs<SvgTitle>(value = parseSingleChild(svgBody = """<title>Simple case</title>"""))
            assertEquals(expected = "Simple case", actual = title.text)
        }

    // ---- a11y elements ----------------------------------------------------------

    @Test
    fun `parses desc text content trimmed`() =
        runTest {
            val desc =
                assertIs<SvgDesc>(
                    value =
                        parseSingleChild(
                            svgBody = """<desc>
                    multi-line description
                </desc>""",
                        ),
                )
            assertEquals(expected = "multi-line description", actual = desc.text)
        }

    @Test
    fun `parses metadata inner XML verbatim`() =
        runTest {
            val metadata =
                assertIs<SvgMetadata>(
                    value = parseSingleChild(svgBody = """<metadata><rdf:RDF about="x"><y/></rdf:RDF></metadata>"""),
                )
            assertEquals(expected = """<rdf:RDF about="x"><y/></rdf:RDF>""", actual = metadata.rawXml)
        }

    @Test
    fun `empty a11y elements parse with empty content`() =
        runTest {
            val title = assertIs<SvgTitle>(value = parseSingleChild(svgBody = """<title/>"""))
            assertEquals(expected = "", actual = title.text)
            val metadata = assertIs<SvgMetadata>(value = parseSingleChild(svgBody = """<metadata></metadata>"""))
            assertEquals(expected = "", actual = metadata.rawXml)
        }

    @Test
    fun `title inside a shape is skipped not attached`() =
        runTest {
            // Shapes are not containers in the model; their <title> children
            // stay out of the tree until/unless that changes.
            val result = VektorParser.parse(xml = """<svg><circle r="5"><title>inner</title></circle></svg>""")
            assertEquals(expected = 1, actual = result.doc.root.children.size)
            assertIs<SvgCircle>(value = result.doc.root.children[0])
        }

    @Test
    fun `multiple shapes parse in document order`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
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
                expected = listOf("SvgRect", "SvgEllipse", "SvgLine", "SvgPolygon", "SvgPolyline", "SvgCircle"),
                actual = kinds,
            )
        }

    private suspend fun parseSingleChild(svgBody: String): SvgNode {
        val result = VektorParser.parse(xml = "<svg>$svgBody</svg>")
        assertEquals(
            expected = 1,
            actual = result.doc.root.children.size,
            message = "expected one parsed child; issues: ${result.issues}",
        )
        return result.doc.root.children[0]
    }
}
