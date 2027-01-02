package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.MaskContentUnits
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.model.MaskUnits
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.write.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Parser coverage for `<mask>`: the element with its
 * `id`/`maskUnits`/`maskContentUnits`/region/`mask-type`, and the
 * `mask` presentation property on both attribute and `style=""` surfaces.
 *
 * Covers:
 * - region attribute parsing (`x`/`y`/`width`/`height` → `Length?`)
 * - `mask-type` attribute + `style="mask-type:..."` wiring
 * - `mask` property (attribute + style declaration surface)
 * - `SvgDocument.maskById` type-filter
 */
class MaskParseTest {
    // ---- T1: full attribute set -------------------------------------------------

    /** @covers SVG11.14.4.01 */
    @Test
    fun `mask element parses units region and mask-type from attributes`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                <mask id="m"
                      maskUnits="userSpaceOnUse"
                      maskContentUnits="objectBoundingBox"
                      x="0" y="0" width="100" height="100"
                      mask-type="alpha">
                    <rect x="0" y="0" width="50" height="50"/>
                </mask>
            </svg>""",
                )
            val mask =
                assertIs<SvgMask>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = "m", actual = mask.id)
            assertEquals(expected = MaskUnits.USER_SPACE_ON_USE, actual = mask.maskUnits)
            assertEquals(expected = MaskContentUnits.OBJECT_BOUNDING_BOX, actual = mask.maskContentUnits)
            // Region Lengths must be non-null once parsed.
            assertNotNull(actual = mask.x, message = "x must be parsed")
            assertNotNull(actual = mask.y, message = "y must be parsed")
            assertNotNull(actual = mask.width, message = "width must be parsed")
            assertNotNull(actual = mask.height, message = "height must be parsed")
            // mask-type: alpha must flow into the mask's resolved style
            assertEquals(
                expected = MaskType.ALPHA,
                actual = mask.style.maskType,
                message = "mask-type=alpha must be read",
            )
            // Children must be preserved
            assertIs<SvgRect>(value = mask.children.single())
            assertTrue(actual = result.issues.isEmpty(), message = "clean parse must not warn; got ${result.issues}")
        }

    // ---- T2: defaults -----------------------------------------------------------

    /** @covers SVG11.14.4.06, SVG11.14.4.08 */
    @Test
    fun `bare mask element has correct SVG defaults`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><mask id="m"><rect x="0" y="0" width="1" height="1"/></mask></svg>""")
            val mask =
                assertIs<SvgMask>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = MaskUnits.OBJECT_BOUNDING_BOX,
                actual = mask.maskUnits,
                message = "maskUnits default",
            )
            assertEquals(
                expected = MaskContentUnits.USER_SPACE_ON_USE,
                actual = mask.maskContentUnits,
                message = "maskContentUnits default",
            )
            // Region defaults to null (the -10%..120% expansion is a projection concern, not a model value).
            assertNull(actual = mask.x, message = "default x region must be null")
            assertNull(actual = mask.y, message = "default y region must be null")
            assertNull(actual = mask.width, message = "default width region must be null")
            assertNull(actual = mask.height, message = "default height region must be null")
            // mask-type default is LUMINANCE; the Style field may be null (unset) or
            // explicitly LUMINANCE — the resolved interpretation is always LUMINANCE.
            val maskType = mask.style.maskType
            assertTrue(
                actual = maskType == null || maskType == MaskType.LUMINANCE,
                message = "default mask-type must resolve to LUMINANCE (got $maskType)",
            )
        }

    // ---- T3: mask-type via style declaration ------------------------------------

    @Test
    fun `mask-type alpha via style declaration resolves to ALPHA`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><mask id="m" style="mask-type:alpha"><rect x="0" y="0" width="1" height="1"/></mask></svg>""",
                )
            val mask =
                assertIs<SvgMask>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = MaskType.ALPHA,
                actual = mask.style.maskType,
                message = "style=\"mask-type:alpha\" must set MaskType.ALPHA on the mask element's style",
            )
        }

    // ---- T4: mask property on referencing elements ------------------------------

    /** @covers SVG11.14.4.02 */
    @Test
    fun `mask url ref parses to MaskValue Ref on referencing element`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><rect width="1" height="1" mask="url(#m)"/></svg>""")
            val rect =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = MaskValue.Ref(id = "m"), actual = rect.style.mask)
            assertTrue(
                actual = result.issues.isEmpty(),
                message = "url-ref mask must parse cleanly; got ${result.issues}",
            )
        }

    @Test
    fun `mask none parses to MaskValue None`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><rect width="1" height="1" mask="none"/></svg>""")
            assertEquals(
                expected = MaskValue.None,
                actual =
                    assertIs<SvgRect>(
                        value =
                            result.doc.root.children
                                .single(),
                    ).style.mask,
            )
            assertTrue(actual = result.issues.isEmpty(), message = "explicit none must not warn; got ${result.issues}")
        }

    @Test
    fun `mask url with missing id still parses to Ref carrying the fragment`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><rect width="1" height="1" mask="url(#missing)"/></svg>""")
            assertEquals(
                expected = MaskValue.Ref(id = "missing"),
                actual =
                    assertIs<SvgRect>(
                        value =
                            result.doc.root.children
                                .single(),
                    ).style.mask,
                message = "a missing id is lenient — still a Ref, not an error at parse time",
            )
        }

    // ---- region percentages -----------------------------------------------------

    @Test
    fun `region percentages are kept and written back`() =
        runTest {
            val region = """x="50%" y="10%" width="100%" height="80%""""
            val userSpace = """<mask id="m" maskUnits="userSpaceOnUse" $region/>"""
            val places =
                listOf(
                    """<svg viewBox="0 0 200 100">$userSpace</svg>""",
                    """<svg width="200" height="100">$userSpace</svg>""",
                    """<svg>$userSpace</svg>""",
                    """<svg viewBox="0 0 200 100"><svg width="50" height="50" viewBox="0 0 400 400">$userSpace</svg></svg>""",
                    """<svg viewBox="0 0 200 100"><symbol viewBox="0 0 400 400">$userSpace</symbol></svg>""",
                    """<svg viewBox="0 0 200 100"><mask id="m" $region/></svg>""",
                )
            for (xml in places) {
                val doc = VektorParser.parse(xml = xml).doc
                val mask = assertIs<SvgMask>(value = doc.getElementById(svgId = "m"))

                assertEquals(expected = Length(value = 50f, unit = LengthUnit.PERCENT), actual = mask.x, message = xml)
                assertEquals(
                    expected = Length(value = 80f, unit = LengthUnit.PERCENT),
                    actual = mask.height,
                    message = xml,
                )
                assertTrue(actual = writeSvg(doc = doc).svg.contains(other = region), message = writeSvg(doc = doc).svg)
            }
        }

    // ---- T5: document mask index ------------------------------------------------
    // maskById is internal to vektor-core; we exercise it indirectly through
    // getElementById — the typed-access surface that the parser's own document
    // walk uses.  These tests confirm the document tree shape that makes
    // maskById viable.

    @Test
    fun `getElementById returns the SvgMask node for a mask id`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><mask id="m"><rect x="0" y="0" width="1" height="1"/></mask></svg>""")
            val byId =
                result.doc.getElementById(svgId = "m") ?: fail(message = "getElementById(\"m\") must return a node")
            assertIs<SvgMask>(value = byId)
            assertEquals(expected = "m", actual = byId.id)
        }

    @Test
    fun `getElementById on a non-mask id returns a non-SvgMask node`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><rect id="r" width="1" height="1"/></svg>""")
            val node = result.doc.getElementById(svgId = "r") ?: fail(message = "rect with id r must be indexed")
            // Confirm it is NOT an SvgMask (the typed guard a real maskById would apply)
            assertTrue(actual = node !is SvgMask, message = "a rect id must not be an SvgMask")
        }

    @Test
    fun `getElementById returns null for a missing id`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><mask id="m"><rect x="0" y="0" width="1" height="1"/></mask></svg>""",
                )
            assertNull(
                actual = result.doc.getElementById(svgId = "absent"),
                message = "missing id must resolve to null",
            )
        }
}
