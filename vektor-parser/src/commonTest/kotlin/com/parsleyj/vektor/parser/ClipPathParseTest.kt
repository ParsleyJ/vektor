package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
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
                    """<svg>
                <clipPath id="c" clipPathUnits="objectBoundingBox">
                    <circle cx=".5" cy=".5" r=".5"/>
                </clipPath>
            </svg>""",
                )
            val clip =
                assertIs<SvgClipPath>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals("c", clip.id)
            assertEquals(ClipPathUnits.OBJECT_BOUNDING_BOX, clip.clipPathUnits)
            assertIs<SvgCircle>(clip.children.single())
            assertTrue(result.issues.isEmpty(), "clean parse must not warn; got ${result.issues}")
        }

    @Test
    fun `clipPathUnits defaults to userSpaceOnUse and warns on bad value`() =
        runTest {
            val ok = VektorParser.parse("""<svg><clipPath id="a"><rect width="1" height="1"/></clipPath></svg>""")
            assertEquals(
                ClipPathUnits.USER_SPACE_ON_USE,
                assertIs<SvgClipPath>(
                    ok.doc.root.children
                        .single(),
                ).clipPathUnits,
            )
            val bad = VektorParser.parse("""<svg><clipPath clipPathUnits="bogus"/></svg>""")
            assertEquals(
                ClipPathUnits.USER_SPACE_ON_USE,
                assertIs<SvgClipPath>(
                    bad.doc.root.children
                        .single(),
                ).clipPathUnits,
            )
            assertTrue(bad.issues.any { it.severity == Severity.Warning && "clipPathUnits" in it.message })
        }

    // ---- Pin set B: the canonical readAttr phrasing ----

    @Test
    fun `invalid clipPathUnits warning uses the canonical treating-as-unset phrasing`() =
        runTest {
            val result = VektorParser.parse("""<svg><clipPath clipPathUnits="bogus"/></svg>""")
            assertTrue(
                result.issues.any {
                    it.severity == Severity.Warning &&
                        it.message == """could not parse clipPathUnits="bogus"; treating as unset"""
                },
                "expected the canonical readAttr phrasing for clipPathUnits; got ${result.issues}",
            )
        }

    // ---- Pin set C: inherit short-circuits to USER_SPACE_ON_USE with no warning ----

    @Test
    fun `clipPathUnits inherit falls back to userSpaceOnUse without warning`() =
        runTest {
            val result = VektorParser.parse("""<svg><clipPath clipPathUnits="inherit"/></svg>""")
            assertEquals(
                ClipPathUnits.USER_SPACE_ON_USE,
                assertIs<SvgClipPath>(
                    result.doc.root.children
                        .single(),
                ).clipPathUnits,
                "inherit unsets the read, so the caller-side USER_SPACE_ON_USE default applies",
            )
            assertTrue(
                result.issues.none { it.severity == Severity.Warning },
                "inherit is legal and must not warn; got ${result.issues}",
            )
        }

    /** @covers SVG11.14.3.08 */
    @Test
    fun `clip-path attribute parses url ref`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect width="1" height="1" clip-path="url(#c)"/></svg>""")
            val rect =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(ClipPathValue.Ref("c"), rect.style.clipPath)
            assertTrue(result.issues.isEmpty(), "got ${result.issues}")
        }

    @Test
    fun `clip-path none parses to unset without warning`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect width="1" height="1" clip-path="none"/></svg>""")
            assertNull(
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                ).style.clipPath,
            )
            assertTrue(result.issues.isEmpty(), "none is valid; got ${result.issues}")
        }

    @Test
    fun `unparseable clip-path warns and stays unset`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect width="1" height="1" clip-path="circle(40% 40%)"/></svg>""")
            assertNull(
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                ).style.clipPath,
            )
            assertTrue(
                result.issues.any { it.severity == Severity.Warning && "clip-path" in it.message },
                "CSS basic shapes are unsupported and must warn; got ${result.issues}",
            )
        }

    @Test
    fun `clip-path in style declaration overrides the attribute`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><rect width="1" height="1" clip-path="url(#a)" style="clip-path: url(#b)"/></svg>""",
                )
            assertEquals(
                ClipPathValue.Ref("b"),
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                ).style.clipPath,
            )
        }

    @Test
    fun `clip-rule parses on both surfaces`() =
        runTest {
            val attr = VektorParser.parse("""<svg><circle r="1" clip-rule="evenodd"/></svg>""")
            assertEquals(
                FillRule.EvenOdd,
                assertIs<SvgCircle>(
                    attr.doc.root.children
                        .single(),
                ).style.clipRule,
            )
            val decl = VektorParser.parse("""<svg><circle r="1" style="clip-rule: nonzero"/></svg>""")
            assertEquals(
                FillRule.NonZero,
                assertIs<SvgCircle>(
                    decl.doc.root.children
                        .single(),
                ).style.clipRule,
            )
        }
}
