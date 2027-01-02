package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.PatternContentUnits
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.parse.VektorParser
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
                    xml = """<svg><pattern id="p" x="5" y="10" width="20" height="15"/></svg>""",
                )
            val pat =
                assertIs<SvgPattern>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "the single root child must be the parsed <pattern>",
                )
            assertEquals(expected = "p", actual = pat.id, message = "id must parse")
            assertEquals(
                expected = Length(value = 5f, unit = LengthUnit.USER),
                actual = pat.x,
                message = "x must parse to 5u",
            )
            assertEquals(
                expected = Length(value = 10f, unit = LengthUnit.USER),
                actual = pat.y,
                message = "y must parse to 10u",
            )
            assertEquals(
                expected = Length(value = 20f, unit = LengthUnit.USER),
                actual = pat.width,
                message = "width must parse to 20u",
            )
            assertEquals(
                expected = Length(value = 15f, unit = LengthUnit.USER),
                actual = pat.height,
                message = "height must parse to 15u",
            )
            assertTrue(actual = result.issues.isEmpty(), message = "clean parse must not warn; got ${result.issues}")
        }

    @Test
    fun `pattern parses percentage lengths on width and height`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><pattern id="p" width="50%" height="25%"/></svg>""")
            val pat =
                assertIs<SvgPattern>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = Length(value = 50f, unit = LengthUnit.PERCENT),
                actual = pat.width,
                message = "width must be 50%",
            )
            assertEquals(
                expected = Length(value = 25f, unit = LengthUnit.PERCENT),
                actual = pat.height,
                message = "height must be 25%",
            )
        }

    @Test
    fun `unset pattern attrs stay null for href inheritance`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><pattern id="p"/></svg>""")
            val pat =
                assertIs<SvgPattern>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(actual = pat.x, message = "unset x must be null")
            assertNull(actual = pat.y, message = "unset y must be null")
            assertNull(actual = pat.width, message = "unset width must be null")
            assertNull(actual = pat.height, message = "unset height must be null")
            assertNull(actual = pat.patternUnits, message = "unset patternUnits must be null")
            assertNull(actual = pat.patternContentUnits, message = "unset patternContentUnits must be null")
            assertNull(actual = pat.patternTransform, message = "unset patternTransform must be null")
            assertNull(actual = pat.href, message = "unset href must be null")
        }

    @Test
    fun `patternUnits parses both keywords`() =
        runTest {
            val obb =
                VektorParser.parse(xml = """<svg><pattern id="p" patternUnits="objectBoundingBox"/></svg>""")
            assertEquals(
                expected = PatternUnits.OBJECT_BOUNDING_BOX,
                actual =
                    assertIs<SvgPattern>(
                        value =
                            obb.doc.root.children
                                .single(),
                    ).patternUnits,
                message = "objectBoundingBox must parse to OBB",
            )

            val usr =
                VektorParser.parse(xml = """<svg><pattern id="p" patternUnits="userSpaceOnUse"/></svg>""")
            assertEquals(
                expected = PatternUnits.USER_SPACE_ON_USE,
                actual =
                    assertIs<SvgPattern>(
                        value =
                            usr.doc.root.children
                                .single(),
                    ).patternUnits,
                message = "userSpaceOnUse must parse to USER_SPACE_ON_USE",
            )
        }

    @Test
    fun `patternContentUnits parses both keywords`() =
        runTest {
            val obb =
                VektorParser.parse(xml = """<svg><pattern id="p" patternContentUnits="objectBoundingBox"/></svg>""")
            assertEquals(
                expected = PatternContentUnits.OBJECT_BOUNDING_BOX,
                actual =
                    assertIs<SvgPattern>(
                        value =
                            obb.doc.root.children
                                .single(),
                    ).patternContentUnits,
            )

            val usr =
                VektorParser.parse(xml = """<svg><pattern id="p" patternContentUnits="userSpaceOnUse"/></svg>""")
            assertEquals(
                expected = PatternContentUnits.USER_SPACE_ON_USE,
                actual =
                    assertIs<SvgPattern>(
                        value =
                            usr.doc.root.children
                                .single(),
                    ).patternContentUnits,
            )
        }

    @Test
    fun `invalid patternUnits warns and stays null`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><pattern id="p" patternUnits="bogus"/></svg>""")
            val pat =
                assertIs<SvgPattern>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(actual = pat.patternUnits, message = "invalid patternUnits must fall back to null")
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning && "patternUnits" in it.message },
                message = "invalid patternUnits must emit a Warning; got ${result.issues}",
            )
        }

    @Test
    fun `invalid patternContentUnits warns and stays null`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><pattern id="p" patternContentUnits="bad"/></svg>""")
            val pat =
                assertIs<SvgPattern>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(actual = pat.patternContentUnits, message = "invalid patternContentUnits must fall back to null")
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning && "patternContentUnits" in it.message },
                message = "invalid patternContentUnits must emit a Warning; got ${result.issues}",
            )
        }

    @Test
    fun `patternTransform parses a translate`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><pattern id="p" patternTransform="translate(5 10)"/></svg>""")
            val pat =
                assertIs<SvgPattern>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val xform = pat.patternTransform.let(block = ::assertNotNull)
            assertEquals(
                expected = Affine.translate(tx = 5f, ty = 10f),
                actual = xform,
                message = "patternTransform translate(5 10) must parse correctly",
            )
            assertTrue(
                actual = result.issues.isEmpty(),
                message = "clean transform must not warn; got ${result.issues}",
            )
        }

    @Test
    fun `href strips the hash prefix and stays null when absent`() =
        runTest {
            val withHash = VektorParser.parse(xml = """<svg><pattern id="p" href="#base"/></svg>""")
            assertEquals(
                expected = "base",
                actual =
                    assertIs<SvgPattern>(
                        value =
                            withHash.doc.root.children
                                .single(),
                    ).href,
                message = "href must have its '#' prefix stripped",
            )

            val xlinkHref = VektorParser.parse(xml = """<svg><pattern id="p" xlink:href="#tpl"/></svg>""")
            assertEquals(
                expected = "tpl",
                actual =
                    assertIs<SvgPattern>(
                        value =
                            xlinkHref.doc.root.children
                                .single(),
                    ).href,
                message = "xlink:href must also be stripped of '#'",
            )

            val noHref = VektorParser.parse(xml = """<svg><pattern id="p"/></svg>""")
            assertNull(
                actual =
                    assertIs<SvgPattern>(
                        value =
                            noHref.doc.root.children
                                .single(),
                    ).href,
                message = "absent href must be null",
            )
        }

    @Test
    fun `pattern retains tile children and their count is correct`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                    <pattern id="p" width="10" height="10">
                        <rect x="0" y="0" width="5" height="5"/>
                        <circle cx="7" cy="7" r="2"/>
                    </pattern>
                </svg>""",
                )
            val pat =
                assertIs<SvgPattern>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 2, actual = pat.tile.size, message = "tile must contain 2 children")
            assertIs<SvgRect>(value = pat.tile[0], message = "first tile child must be the <rect>")
            assertIs<SvgCircle>(value = pat.tile[1], message = "second tile child must be the <circle>")
        }

    @Test
    fun `pattern tile children carry their parsed geometry`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                    <pattern id="p" width="10" height="10">
                        <rect x="1" y="2" width="4" height="3"/>
                    </pattern>
                </svg>""",
                )
            val pat =
                assertIs<SvgPattern>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val child = assertIs<SvgRect>(value = pat.tile.single())
            assertEquals(expected = 1f, actual = child.x, message = "tile rect x must be 1")
            assertEquals(expected = 2f, actual = child.y, message = "tile rect y must be 2")
            assertEquals(expected = 4f, actual = child.width, message = "tile rect width must be 4")
            assertEquals(expected = 3f, actual = child.height, message = "tile rect height must be 3")
        }

    @Test
    fun `self-closing pattern has an empty tile`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><pattern id="p" width="10" height="10"/></svg>""")
            val pat =
                assertIs<SvgPattern>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertTrue(actual = pat.tile.isEmpty(), message = "self-closing pattern must have an empty tile")
        }

    @Test
    fun `pattern inside defs is id-indexed and reachable`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><defs>
                    <pattern id="tiled" width="10" height="10">
                        <rect x="0" y="0" width="10" height="10"/>
                    </pattern>
                </defs></svg>""",
                )
            val pat = result.doc.getElementById(svgId = "tiled")
            assertIs<SvgPattern>(value = pat, message = "pattern inside <defs> must be reachable by id")
            assertEquals(expected = "tiled", actual = pat.id)
            assertEquals(expected = 1, actual = pat.tile.size, message = "tile must have 1 child")
        }

    @Test
    fun `pattern with all attrs in a single SVG roundtrips the full attr set`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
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
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be the parsed <pattern>",
                )
            assertEquals(expected = "full", actual = pat.id)
            assertEquals(expected = Length(value = 2f, unit = LengthUnit.USER), actual = pat.x)
            assertEquals(expected = Length(value = 3f, unit = LengthUnit.USER), actual = pat.y)
            assertEquals(expected = Length(value = 40f, unit = LengthUnit.USER), actual = pat.width)
            assertEquals(expected = Length(value = 30f, unit = LengthUnit.USER), actual = pat.height)
            assertEquals(expected = PatternUnits.USER_SPACE_ON_USE, actual = pat.patternUnits)
            assertEquals(expected = PatternContentUnits.OBJECT_BOUNDING_BOX, actual = pat.patternContentUnits)
            assertEquals(
                expected = Affine.translate(tx = 1f, ty = 2f),
                actual = pat.patternTransform.let(block = ::assertNotNull),
            )
            assertEquals(expected = "base", actual = pat.href, message = "href '#' must be stripped")
            assertEquals(expected = 1, actual = pat.tile.size)
            assertTrue(
                actual = result.issues.isEmpty(),
                message = "full-attrs parse must not warn; got ${result.issues}",
            )
        }
}
