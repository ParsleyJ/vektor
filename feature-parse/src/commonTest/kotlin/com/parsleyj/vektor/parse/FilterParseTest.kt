package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for `<filter>` elements and the
 * `filter="url(#id)"` reference property.
 *
 * Subset: only `feGaussianBlur` and `feDropShadow` are
 * supported; every other `fe*` element produces exactly one
 * [Severity.Info] issue.
 *
 * Structure mirrors [GradientParseTest] / [ClipPathParseTest]:
 * `VektorParser.parse(svg)` → assert `result.doc` shape + `result.issues`.
 */
class FilterParseTest {
    // ---- feGaussianBlur parsing ----------------------------------------

    @Test
    fun `feGaussianBlur parses stdDeviation into GaussianBlur primitive`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                    <defs>
                        <filter id="f">
                            <feGaussianBlur stdDeviation="3"/>
                        </filter>
                    </defs>
                </svg>""",
                )
            val defs =
                assertIs<SvgDefs>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val filter = assertIs<SvgFilter>(value = defs.children.single())
            assertEquals(expected = "f", actual = filter.id)
            assertEquals(expected = 1, actual = filter.primitives.size)
            val blur = assertIs<FilterPrimitive.GaussianBlur>(value = filter.primitives.single())
            assertEquals(expected = 3f, actual = blur.stdDeviation, message = "stdDeviation=3 must parse to 3f")
            assertTrue(actual = result.issues.isEmpty(), message = "clean parse must not warn; got ${result.issues}")
        }

    @Test
    fun `feGaussianBlur with decimal stdDeviation parses correctly`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><filter id="f"><feGaussianBlur stdDeviation="2.5"/></filter></svg>""")
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val blur = assertIs<FilterPrimitive.GaussianBlur>(value = filter.primitives.single())
            assertEquals(expected = 2.5f, actual = blur.stdDeviation)
            assertTrue(actual = result.issues.isEmpty(), message = "got ${result.issues}")
        }

    // ---- feDropShadow parsing ------------------------------------------

    @Test
    fun `feDropShadow parses dx dy stdDeviation flood-color flood-opacity`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                    <filter id="f">
                        <feDropShadow dx="2" dy="2" stdDeviation="1.5"
                                      flood-color="black" flood-opacity="0.5"/>
                    </filter>
                </svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 1, actual = filter.primitives.size)
            val shadow = assertIs<FilterPrimitive.DropShadow>(value = filter.primitives.single())
            assertEquals(expected = 2f, actual = shadow.dx)
            assertEquals(expected = 2f, actual = shadow.dy)
            assertEquals(expected = 1.5f, actual = shadow.stdDeviation)
            assertEquals(
                expected = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
                actual = shadow.floodColor,
                message = "flood-color black",
            )
            assertEquals(expected = 0.5f, actual = shadow.floodOpacity)
            assertTrue(actual = result.issues.isEmpty(), message = "clean parse must not warn; got ${result.issues}")
        }

    @Test
    fun `feDropShadow defaults dx=2 dy=2 stdDeviation=2 black opacity=1 when omitted`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><filter id="f"><feDropShadow/></filter></svg>""")
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val shadow = assertIs<FilterPrimitive.DropShadow>(value = filter.primitives.single())
            assertEquals(expected = 2f, actual = shadow.dx, message = "default dx=2")
            assertEquals(expected = 2f, actual = shadow.dy, message = "default dy=2")
            assertEquals(expected = 2f, actual = shadow.stdDeviation, message = "default stdDeviation=2")
            assertEquals(
                expected = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
                actual = shadow.floodColor,
                message = "default flood-color=black",
            )
            assertEquals(expected = 1f, actual = shadow.floodOpacity, message = "default flood-opacity=1")
        }

    // ---- Filter url ref on elements ------------------------------------

    @Test
    fun `filter url ref on rect parses to Style dot filter bare id`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                    <filter id="f"><feGaussianBlur stdDeviation="2"/></filter>
                    <rect width="10" height="10" filter="url(#f)"/>
                </svg>""",
                )
            val rect =
                result.doc.root.children
                    .filterIsInstance<SvgRect>()
                    .single()
            assertEquals(
                expected = FilterValue.Ref(id = "f"),
                actual = rect.style.filter,
                message = "url(#f) must strip the hash",
            )
            assertTrue(actual = result.issues.isEmpty(), message = "got ${result.issues}")
        }

    @Test
    fun `filter none parses to null Style dot filter`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><rect width="10" height="10" filter="none"/></svg>""")
            val rect =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(actual = rect.style.filter, message = "filter=none must resolve to null")
            assertTrue(actual = result.issues.isEmpty(), message = "none is valid; got ${result.issues}")
        }

    @Test
    fun `filter in style declaration overrides the attribute`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                    <rect width="10" height="10"
                          filter="url(#a)"
                          style="filter: url(#b)"/>
                </svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = FilterValue.Ref(id = "b"),
                actual = rect.style.filter,
                message = "style declaration wins over attribute",
            )
        }

    // ---- Unsupported filter primitive → Info issue ----------------------

    @Test
    fun `unsupported filter primitive records exactly one Info issue`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                    <filter id="f">
                        <feFancyNoise/>
                    </filter>
                </svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertTrue(
                actual = filter.primitives.isEmpty(),
                message = "an unsupported primitive must produce zero usable FilterPrimitives; got ${filter.primitives}",
            )
            val infoIssues = result.issues.filter { it.severity == Severity.Info }
            assertEquals(
                expected = 1,
                actual = infoIssues.size,
                message = "exactly one Info issue expected; got ${result.issues}",
            )
            assertTrue(
                actual = infoIssues.single().message.contains(other = "feFancyNoise"),
                message = "issue message must name the unsupported element; got '${infoIssues.single().message}'",
            )
        }

    @Test
    fun `unsupported primitive message contains skipping and filter context`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><filter id="f"><feFancyNoise/></filter></svg>""")
            val infoIssues = result.issues.filter { it.severity == Severity.Info }
            assertEquals(expected = 1, actual = infoIssues.size, message = "got ${result.issues}")
            val msg = infoIssues.single().message
            assertTrue(
                actual = "feFancyNoise" in msg,
                message = "message must name the element; got '$msg'",
            )
            assertTrue(
                actual = "filter" in msg,
                message = "message must mention 'filter' context; got '$msg'",
            )
        }

    // ---- self-closing filter ------------------------------------------------

    @Test
    fun `self-closing filter parses to empty primitives without issues`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><filter id="empty"/></svg>""")
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = "empty", actual = filter.id)
            assertTrue(actual = filter.primitives.isEmpty())
            assertTrue(actual = result.issues.isEmpty(), message = "got ${result.issues}")
        }

    // ---- filter inside <defs> -----------------------------------------------

    @Test
    fun `filter inside defs is indexed by id`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                    <defs>
                        <filter id="blurDef">
                            <feGaussianBlur stdDeviation="4"/>
                        </filter>
                    </defs>
                </svg>""",
                )
            val found = assertIs<SvgFilter>(value = result.doc.getElementById(svgId = "blurDef"))
            assertEquals(expected = 1, actual = found.primitives.size)
            assertIs<FilterPrimitive.GaussianBlur>(value = found.primitives.single())
            assertTrue(actual = result.issues.isEmpty(), message = "got ${result.issues}")
        }
}
