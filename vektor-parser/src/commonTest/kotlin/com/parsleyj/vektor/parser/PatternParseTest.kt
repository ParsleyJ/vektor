package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.model.PatternContentUnits
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRect
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for `<pattern>` (Step 2 + Step 6 parser leg): attribute
 * parsing, tile child collection, href stripping, units keywords, and
 * degenerate inputs.
 *
 * House rules:
 * - No `!!` — use `.let(::assertNotNull)`.
 * - No local functions.
 * - No `else` in sealed `when`.
 */
class PatternParseTest {
    // =========================================================================
    // 10. PARSER TESTS
    // =========================================================================

    @Test
    fun `pattern parses id x y width height in user units`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><pattern id="p" x="5" y="10" width="20" height="15"/></svg>""",
                )
            val pat =
                assertIs<SvgPattern>(
                    result.doc.root.children
                        .single(),
                    "the single root child must be the parsed <pattern>",
                )
            assertEquals("p", pat.id, "id must parse")
            assertEquals(Length(5f, LengthUnit.USER), pat.x, "x must parse to 5u")
            assertEquals(Length(10f, LengthUnit.USER), pat.y, "y must parse to 10u")
            assertEquals(Length(20f, LengthUnit.USER), pat.width, "width must parse to 20u")
            assertEquals(Length(15f, LengthUnit.USER), pat.height, "height must parse to 15u")
            assertTrue(result.issues.isEmpty(), "clean parse must not warn; got ${result.issues}")
        }

    @Test
    fun `pattern parses percentage lengths on width and height`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><pattern id="p" width="50%" height="25%"/></svg>""")
            val pat =
                assertIs<SvgPattern>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(Length(50f, LengthUnit.PERCENT), pat.width, "width must be 50%")
            assertEquals(Length(25f, LengthUnit.PERCENT), pat.height, "height must be 25%")
        }

    @Test
    fun `unset pattern attrs stay null for href inheritance`() =
        runTest {
            val result = VektorParser.parse("""<svg><pattern id="p"/></svg>""")
            val pat =
                assertIs<SvgPattern>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(pat.x, "unset x must be null")
            assertNull(pat.y, "unset y must be null")
            assertNull(pat.width, "unset width must be null")
            assertNull(pat.height, "unset height must be null")
            assertNull(pat.patternUnits, "unset patternUnits must be null")
            assertNull(pat.patternContentUnits, "unset patternContentUnits must be null")
            assertNull(pat.patternTransform, "unset patternTransform must be null")
            assertNull(pat.href, "unset href must be null")
        }

    @Test
    fun `patternUnits parses both keywords`() =
        runTest {
            val obb =
                VektorParser.parse("""<svg><pattern id="p" patternUnits="objectBoundingBox"/></svg>""")
            assertEquals(
                PatternUnits.OBJECT_BOUNDING_BOX,
                assertIs<SvgPattern>(
                    obb.doc.root.children
                        .single(),
                ).patternUnits,
                "objectBoundingBox must parse to OBB",
            )

            val usr =
                VektorParser.parse("""<svg><pattern id="p" patternUnits="userSpaceOnUse"/></svg>""")
            assertEquals(
                PatternUnits.USER_SPACE_ON_USE,
                assertIs<SvgPattern>(
                    usr.doc.root.children
                        .single(),
                ).patternUnits,
                "userSpaceOnUse must parse to USER_SPACE_ON_USE",
            )
        }

    @Test
    fun `patternContentUnits parses both keywords`() =
        runTest {
            val obb =
                VektorParser.parse("""<svg><pattern id="p" patternContentUnits="objectBoundingBox"/></svg>""")
            assertEquals(
                PatternContentUnits.OBJECT_BOUNDING_BOX,
                assertIs<SvgPattern>(
                    obb.doc.root.children
                        .single(),
                ).patternContentUnits,
            )

            val usr =
                VektorParser.parse("""<svg><pattern id="p" patternContentUnits="userSpaceOnUse"/></svg>""")
            assertEquals(
                PatternContentUnits.USER_SPACE_ON_USE,
                assertIs<SvgPattern>(
                    usr.doc.root.children
                        .single(),
                ).patternContentUnits,
            )
        }

    @Test
    fun `invalid patternUnits warns and stays null`() =
        runTest {
            val result = VektorParser.parse("""<svg><pattern id="p" patternUnits="bogus"/></svg>""")
            val pat =
                assertIs<SvgPattern>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(pat.patternUnits, "invalid patternUnits must fall back to null")
            assertTrue(
                result.issues.any { it.severity == Severity.Warning && "patternUnits" in it.message },
                "invalid patternUnits must emit a Warning; got ${result.issues}",
            )
        }

    @Test
    fun `invalid patternContentUnits warns and stays null`() =
        runTest {
            val result = VektorParser.parse("""<svg><pattern id="p" patternContentUnits="bad"/></svg>""")
            val pat =
                assertIs<SvgPattern>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(pat.patternContentUnits, "invalid patternContentUnits must fall back to null")
            assertTrue(
                result.issues.any { it.severity == Severity.Warning && "patternContentUnits" in it.message },
                "invalid patternContentUnits must emit a Warning; got ${result.issues}",
            )
        }

    @Test
    fun `patternTransform parses a translate`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><pattern id="p" patternTransform="translate(5 10)"/></svg>""")
            val pat =
                assertIs<SvgPattern>(
                    result.doc.root.children
                        .single(),
                )
            val xform = pat.patternTransform.let(::assertNotNull)
            assertEquals(
                Affine.translate(5f, 10f),
                xform,
                "patternTransform translate(5 10) must parse correctly",
            )
            assertTrue(result.issues.isEmpty(), "clean transform must not warn; got ${result.issues}")
        }

    @Test
    fun `href strips the hash prefix and stays null when absent`() =
        runTest {
            val withHash = VektorParser.parse("""<svg><pattern id="p" href="#base"/></svg>""")
            assertEquals(
                "base",
                assertIs<SvgPattern>(
                    withHash.doc.root.children
                        .single(),
                ).href,
                "href must have its '#' prefix stripped",
            )

            val xlinkHref = VektorParser.parse("""<svg><pattern id="p" xlink:href="#tpl"/></svg>""")
            assertEquals(
                "tpl",
                assertIs<SvgPattern>(
                    xlinkHref.doc.root.children
                        .single(),
                ).href,
                "xlink:href must also be stripped of '#'",
            )

            val noHref = VektorParser.parse("""<svg><pattern id="p"/></svg>""")
            assertNull(
                assertIs<SvgPattern>(
                    noHref.doc.root.children
                        .single(),
                ).href,
                "absent href must be null",
            )
        }

    @Test
    fun `pattern retains tile children and their count is correct`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                    <pattern id="p" width="10" height="10">
                        <rect x="0" y="0" width="5" height="5"/>
                        <circle cx="7" cy="7" r="2"/>
                    </pattern>
                </svg>""",
                )
            val pat =
                assertIs<SvgPattern>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(2, pat.tile.size, "tile must contain 2 children")
            assertIs<SvgRect>(pat.tile[0], "first tile child must be the <rect>")
            assertIs<SvgCircle>(pat.tile[1], "second tile child must be the <circle>")
        }

    @Test
    fun `pattern tile children carry their parsed geometry`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                    <pattern id="p" width="10" height="10">
                        <rect x="1" y="2" width="4" height="3"/>
                    </pattern>
                </svg>""",
                )
            val pat =
                assertIs<SvgPattern>(
                    result.doc.root.children
                        .single(),
                )
            val child = assertIs<SvgRect>(pat.tile.single())
            assertEquals(1f, child.x, "tile rect x must be 1")
            assertEquals(2f, child.y, "tile rect y must be 2")
            assertEquals(4f, child.width, "tile rect width must be 4")
            assertEquals(3f, child.height, "tile rect height must be 3")
        }

    @Test
    fun `self-closing pattern has an empty tile`() =
        runTest {
            val result = VektorParser.parse("""<svg><pattern id="p" width="10" height="10"/></svg>""")
            val pat =
                assertIs<SvgPattern>(
                    result.doc.root.children
                        .single(),
                )
            assertTrue(pat.tile.isEmpty(), "self-closing pattern must have an empty tile")
        }

    @Test
    fun `pattern inside defs is id-indexed and reachable`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><defs>
                    <pattern id="tiled" width="10" height="10">
                        <rect x="0" y="0" width="10" height="10"/>
                    </pattern>
                </defs></svg>""",
                )
            val pat = result.doc.getElementById("tiled")
            assertIs<SvgPattern>(pat, "pattern inside <defs> must be reachable by id")
            assertEquals("tiled", pat.id)
            assertEquals(1, pat.tile.size, "tile must have 1 child")
        }

    @Test
    fun `pattern with all attrs in a single SVG roundtrips the full attr set`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                    <pattern id="full" x="2" y="3" width="40" height="30"
                             patternUnits="userSpaceOnUse"
                             patternContentUnits="objectBoundingBox"
                             patternTransform="translate(1 2)"
                             href="#base">
                        <rect x="0" y="0" width="5" height="5"/>
                    </pattern>
                </svg>""",
                )
            val pat =
                assertIs<SvgPattern>(
                    result.doc.root.children
                        .single(),
                    "root child must be the parsed <pattern>",
                )
            assertEquals("full", pat.id)
            assertEquals(Length(2f, LengthUnit.USER), pat.x)
            assertEquals(Length(3f, LengthUnit.USER), pat.y)
            assertEquals(Length(40f, LengthUnit.USER), pat.width)
            assertEquals(Length(30f, LengthUnit.USER), pat.height)
            assertEquals(PatternUnits.USER_SPACE_ON_USE, pat.patternUnits)
            assertEquals(PatternContentUnits.OBJECT_BOUNDING_BOX, pat.patternContentUnits)
            assertEquals(Affine.translate(1f, 2f), pat.patternTransform.let(::assertNotNull))
            assertEquals("base", pat.href, "href '#' must be stripped")
            assertEquals(1, pat.tile.size)
            assertTrue(result.issues.isEmpty(), "full-attrs parse must not warn; got ${result.issues}")
        }
}
