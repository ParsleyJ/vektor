package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.model.ClipPathUnits
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for `<clipPath>`: the element with its
 * `id`/`clipPathUnits`, and the `clip-path` / `clip-rule` presentation
 * properties on both attribute and `style=""` surfaces.
 */
class ClipPathParseTest {
    @Test
    fun `clipPath element parses with id units and children`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                <clipPath id="c" clipPathUnits="objectBoundingBox">
                    <circle cx=".5" cy=".5" r=".5"/>
                </clipPath>
            </svg>""",
                )
            val clip =
                assertIs<SvgClipPath>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = "c", actual = clip.id)
            assertEquals(expected = ClipPathUnits.OBJECT_BOUNDING_BOX, actual = clip.clipPathUnits)
            assertIs<SvgCircle>(value = clip.children.single())
            assertTrue(actual = result.issues.isEmpty(), message = "clean parse must not warn; got ${result.issues}")
        }

    @Test
    fun `clipPathUnits defaults to userSpaceOnUse and warns on bad value`() =
        runTest {
            val ok = VektorParser.parse(xml = """<svg><clipPath id="a"><rect width="1" height="1"/></clipPath></svg>""")
            assertEquals(
                expected = ClipPathUnits.USER_SPACE_ON_USE,
                actual =
                    assertIs<SvgClipPath>(
                        value =
                            ok.doc.root.children
                                .single(),
                    ).clipPathUnits,
            )
            val bad = VektorParser.parse(xml = """<svg><clipPath clipPathUnits="bogus"/></svg>""")
            assertEquals(
                expected = ClipPathUnits.USER_SPACE_ON_USE,
                actual =
                    assertIs<SvgClipPath>(
                        value =
                            bad.doc.root.children
                                .single(),
                    ).clipPathUnits,
            )
            assertTrue(actual = bad.issues.any { it.severity == Severity.Warning && "clipPathUnits" in it.message })
        }

    // ---- Pin set B: the canonical readAttr phrasing ----

    @Test
    fun `invalid clipPathUnits warning uses the canonical treating-as-unset phrasing`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><clipPath clipPathUnits="bogus"/></svg>""")
            assertTrue(
                actual =
                    result.issues.any {
                        it.severity == Severity.Warning &&
                            it.message == """could not parse clipPathUnits="bogus"; treating as unset"""
                    },
                message = "expected the canonical readAttr phrasing for clipPathUnits; got ${result.issues}",
            )
        }

    // ---- Pin set C: inherit short-circuits to USER_SPACE_ON_USE with no warning ----

    @Test
    fun `clipPathUnits inherit falls back to userSpaceOnUse without warning`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><clipPath clipPathUnits="inherit"/></svg>""")
            assertEquals(
                expected = ClipPathUnits.USER_SPACE_ON_USE,
                actual =
                    assertIs<SvgClipPath>(
                        value =
                            result.doc.root.children
                                .single(),
                    ).clipPathUnits,
                message = "inherit unsets the read, so the caller-side USER_SPACE_ON_USE default applies",
            )
            assertTrue(
                actual = result.issues.none { it.severity == Severity.Warning },
                message = "inherit is legal and must not warn; got ${result.issues}",
            )
        }

    /** @covers SVG11.14.3.08 */
    @Test
    fun `clip-path attribute parses url ref`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect width="1" height="1" clip-path="url(#c)"/></svg>""")
            val rect =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = ClipPathValue.Ref(id = "c"), actual = rect.style.clipPath)
            assertTrue(actual = result.issues.isEmpty(), message = "got ${result.issues}")
        }

    @Test
    fun `clip-path none parses to unset without warning`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect width="1" height="1" clip-path="none"/></svg>""")
            assertNull(
                actual =
                    assertIs<SvgRect>(
                        value =
                            result.doc.root.children
                                .single(),
                    ).style.clipPath,
            )
            assertTrue(actual = result.issues.isEmpty(), message = "none is valid; got ${result.issues}")
        }

    @Test
    fun `unparseable clip-path warns and stays unset`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="1" height="1" clip-path="circle(40% 40%)"/></svg>""",
                )
            assertNull(
                actual =
                    assertIs<SvgRect>(
                        value =
                            result.doc.root.children
                                .single(),
                    ).style.clipPath,
            )
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning && "clip-path" in it.message },
                message = "CSS basic shapes are unsupported and must warn; got ${result.issues}",
            )
        }

    @Test
    fun `clip-path in style declaration overrides the attribute`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="1" height="1" clip-path="url(#a)" style="clip-path: url(#b)"/></svg>""",
                )
            assertEquals(
                expected = ClipPathValue.Ref(id = "b"),
                actual =
                    assertIs<SvgRect>(
                        value =
                            result.doc.root.children
                                .single(),
                    ).style.clipPath,
            )
        }

    @Test
    fun `clip-rule parses on both surfaces`() =
        runTest {
            val attr = VektorParser.parse(xml = """<svg><circle r="1" clip-rule="evenodd"/></svg>""")
            assertEquals(
                expected = FillRule.EvenOdd,
                actual =
                    assertIs<SvgCircle>(
                        value =
                            attr.doc.root.children
                                .single(),
                    ).style.clipRule,
            )
            val decl = VektorParser.parse(xml = """<svg><circle r="1" style="clip-rule: nonzero"/></svg>""")
            assertEquals(
                expected = FillRule.NonZero,
                actual =
                    assertIs<SvgCircle>(
                        value =
                            decl.doc.root.children
                                .single(),
                    ).style.clipRule,
            )
        }
}
