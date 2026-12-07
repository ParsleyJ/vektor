package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.style.FilterValue
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for `<filter>` elements (AC1–AC4) and the
 * `filter="url(#id)"` reference property (AC3).
 *
 * Issue #70 subset: only `feGaussianBlur` and `feDropShadow` are
 * supported; every other `fe*` element produces exactly one
 * [Severity.Info] issue.
 *
 * Structure mirrors [GradientParseTest] / [ClipPathParseTest]:
 * `VektorParser.parse(svg)` → assert `result.doc` shape + `result.issues`.
 */
class FilterParseTest {
    // ---- AC1: feGaussianBlur parsing ----------------------------------------

    @Test
    fun `feGaussianBlur parses stdDeviation into GaussianBlur primitive`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                    <defs>
                        <filter id="f">
                            <feGaussianBlur stdDeviation="3"/>
                        </filter>
                    </defs>
                </svg>""",
                )
            val defs =
                assertIs<SvgDefs>(
                    result.doc.root.children
                        .single(),
                )
            val filter = assertIs<SvgFilter>(defs.children.single())
            assertEquals("f", filter.id)
            assertEquals(1, filter.primitives.size)
            val blur = assertIs<FilterPrimitive.GaussianBlur>(filter.primitives.single())
            assertEquals(3f, blur.stdDeviation, "stdDeviation=3 must parse to 3f")
            assertTrue(result.issues.isEmpty(), "clean parse must not warn; got ${result.issues}")
        }

    @Test
    fun `feGaussianBlur with decimal stdDeviation parses correctly`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><filter id="f"><feGaussianBlur stdDeviation="2.5"/></filter></svg>""")
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val blur = assertIs<FilterPrimitive.GaussianBlur>(filter.primitives.single())
            assertEquals(2.5f, blur.stdDeviation)
            assertTrue(result.issues.isEmpty(), "got ${result.issues}")
        }

    // ---- AC2: feDropShadow parsing ------------------------------------------

    @Test
    fun `feDropShadow parses dx dy stdDeviation flood-color flood-opacity`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                    <filter id="f">
                        <feDropShadow dx="2" dy="2" stdDeviation="1.5"
                                      flood-color="black" flood-opacity="0.5"/>
                    </filter>
                </svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(1, filter.primitives.size)
            val shadow = assertIs<FilterPrimitive.DropShadow>(filter.primitives.single())
            assertEquals(2f, shadow.dx)
            assertEquals(2f, shadow.dy)
            assertEquals(1.5f, shadow.stdDeviation)
            assertEquals(Color.Resolved(0f, 0f, 0f, 1f), shadow.floodColor, "flood-color black")
            assertEquals(0.5f, shadow.floodOpacity)
            assertTrue(result.issues.isEmpty(), "clean parse must not warn; got ${result.issues}")
        }

    @Test
    fun `feDropShadow defaults dx=2 dy=2 stdDeviation=2 black opacity=1 when omitted`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><filter id="f"><feDropShadow/></filter></svg>""")
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val shadow = assertIs<FilterPrimitive.DropShadow>(filter.primitives.single())
            assertEquals(2f, shadow.dx, "default dx=2")
            assertEquals(2f, shadow.dy, "default dy=2")
            assertEquals(2f, shadow.stdDeviation, "default stdDeviation=2")
            assertEquals(Color.Resolved(0f, 0f, 0f, 1f), shadow.floodColor, "default flood-color=black")
            assertEquals(1f, shadow.floodOpacity, "default flood-opacity=1")
        }

    // ---- AC3: filter url ref on elements ------------------------------------

    @Test
    fun `filter url ref on rect parses to Style dot filter bare id`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                    <filter id="f"><feGaussianBlur stdDeviation="2"/></filter>
                    <rect width="10" height="10" filter="url(#f)"/>
                </svg>""",
                )
            val rect =
                result.doc.root.children
                    .filterIsInstance<SvgRect>()
                    .single()
            assertEquals(FilterValue.Ref("f"), rect.style.filter, "url(#f) must strip the hash")
            assertTrue(result.issues.isEmpty(), "got ${result.issues}")
        }

    @Test
    fun `filter none parses to null Style dot filter`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><rect width="10" height="10" filter="none"/></svg>""")
            val rect =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(rect.style.filter, "filter=none must resolve to null")
            assertTrue(result.issues.isEmpty(), "none is valid; got ${result.issues}")
        }

    @Test
    fun `filter in style declaration overrides the attribute`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                    <rect width="10" height="10"
                          filter="url(#a)"
                          style="filter: url(#b)"/>
                </svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(FilterValue.Ref("b"), rect.style.filter, "style declaration wins over attribute")
        }

    // ---- AC4: unsupported filter primitive → Info issue ----------------------

    @Test
    fun `unsupported filter primitive records exactly one Info issue`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                    <filter id="f">
                        <feFancyNoise/>
                    </filter>
                </svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            assertTrue(
                filter.primitives.isEmpty(),
                "an unsupported primitive must produce zero usable FilterPrimitives; got ${filter.primitives}",
            )
            val infoIssues = result.issues.filter { it.severity == Severity.Info }
            assertEquals(
                1,
                infoIssues.size,
                "exactly one Info issue expected; got ${result.issues}",
            )
            assertTrue(
                infoIssues.single().message.contains("feFancyNoise"),
                "issue message must name the unsupported element; got '${infoIssues.single().message}'",
            )
        }

    @Test
    fun `unsupported primitive message contains skipping and filter context`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><filter id="f"><feFancyNoise/></filter></svg>""")
            val infoIssues = result.issues.filter { it.severity == Severity.Info }
            assertEquals(1, infoIssues.size, "got ${result.issues}")
            val msg = infoIssues.single().message
            assertTrue(
                "feFancyNoise" in msg,
                "message must name the element; got '$msg'",
            )
            assertTrue(
                "filter" in msg,
                "message must mention 'filter' context; got '$msg'",
            )
        }

    // ---- self-closing filter ------------------------------------------------

    @Test
    fun `self-closing filter parses to empty primitives without issues`() =
        runTest {
            val result = VektorParser.parse("""<svg><filter id="empty"/></svg>""")
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals("empty", filter.id)
            assertTrue(filter.primitives.isEmpty())
            assertTrue(result.issues.isEmpty(), "got ${result.issues}")
        }

    // ---- filter inside <defs> -----------------------------------------------

    @Test
    fun `filter inside defs is indexed by id`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                    <defs>
                        <filter id="blurDef">
                            <feGaussianBlur stdDeviation="4"/>
                        </filter>
                    </defs>
                </svg>""",
                )
            val found = assertIs<SvgFilter>(result.doc.getElementById("blurDef"))
            assertEquals(1, found.primitives.size)
            assertIs<FilterPrimitive.GaussianBlur>(found.primitives.single())
            assertTrue(result.issues.isEmpty(), "got ${result.issues}")
        }
}
