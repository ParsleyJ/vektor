package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.model.MaskContentUnits
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.MaskUnits
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.writeSvg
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
                    """<svg>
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
                    result.doc.root.children
                        .single(),
                )
            assertEquals("m", mask.id)
            assertEquals(MaskUnits.USER_SPACE_ON_USE, mask.maskUnits)
            assertEquals(MaskContentUnits.OBJECT_BOUNDING_BOX, mask.maskContentUnits)
            // Region Lengths must be non-null once parsed.
            assertNotNull(mask.x, "x must be parsed")
            assertNotNull(mask.y, "y must be parsed")
            assertNotNull(mask.width, "width must be parsed")
            assertNotNull(mask.height, "height must be parsed")
            // mask-type: alpha must flow into the mask's resolved style
            assertEquals(MaskType.ALPHA, mask.style.maskType, "mask-type=alpha must be read")
            // Children must be preserved
            assertIs<SvgRect>(mask.children.single())
            assertTrue(result.issues.isEmpty(), "clean parse must not warn; got ${result.issues}")
        }

    // ---- T2: defaults -----------------------------------------------------------

    /** @covers SVG11.14.4.06, SVG11.14.4.08 */
    @Test
    fun `bare mask element has correct SVG defaults`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><mask id="m"><rect x="0" y="0" width="1" height="1"/></mask></svg>""")
            val mask =
                assertIs<SvgMask>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(MaskUnits.OBJECT_BOUNDING_BOX, mask.maskUnits, "maskUnits default")
            assertEquals(MaskContentUnits.USER_SPACE_ON_USE, mask.maskContentUnits, "maskContentUnits default")
            // Region defaults to null (the -10%..120% expansion is a projection concern, not a model value).
            assertNull(mask.x, "default x region must be null")
            assertNull(mask.y, "default y region must be null")
            assertNull(mask.width, "default width region must be null")
            assertNull(mask.height, "default height region must be null")
            // mask-type default is LUMINANCE; the Style field may be null (unset) or
            // explicitly LUMINANCE — the resolved interpretation is always LUMINANCE.
            val maskType = mask.style.maskType
            assertTrue(
                maskType == null || maskType == MaskType.LUMINANCE,
                "default mask-type must resolve to LUMINANCE (got $maskType)",
            )
        }

    // ---- T3: mask-type via style declaration ------------------------------------

    @Test
    fun `mask-type alpha via style declaration resolves to ALPHA`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><mask id="m" style="mask-type:alpha"><rect x="0" y="0" width="1" height="1"/></mask></svg>""")
            val mask =
                assertIs<SvgMask>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(
                MaskType.ALPHA,
                mask.style.maskType,
                "style=\"mask-type:alpha\" must set MaskType.ALPHA on the mask element's style",
            )
        }

    // ---- T4: mask property on referencing elements ------------------------------

    /** @covers SVG11.14.4.02 */
    @Test
    fun `mask url ref parses to MaskValue Ref on referencing element`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><rect width="1" height="1" mask="url(#m)"/></svg>""")
            val rect =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(MaskValue.Ref("m"), rect.style.mask)
            assertTrue(result.issues.isEmpty(), "url-ref mask must parse cleanly; got ${result.issues}")
        }

    @Test
    fun `mask none parses to MaskValue None`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><rect width="1" height="1" mask="none"/></svg>""")
            assertEquals(
                MaskValue.None,
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                ).style.mask,
            )
            assertTrue(result.issues.isEmpty(), "explicit none must not warn; got ${result.issues}")
        }

    @Test
    fun `mask url with missing id still parses to Ref carrying the fragment`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><rect width="1" height="1" mask="url(#missing)"/></svg>""")
            assertEquals(
                MaskValue.Ref("missing"),
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                ).style.mask,
                "a missing id is lenient — still a Ref, not an error at parse time",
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
                val doc = VektorParser.parse(xml).doc
                val mask = assertIs<SvgMask>(doc.getElementById("m"))

                assertEquals(Length(50f, LengthUnit.PERCENT), mask.x, xml)
                assertEquals(Length(80f, LengthUnit.PERCENT), mask.height, xml)
                assertTrue(writeSvg(doc).svg.contains(region), writeSvg(doc).svg)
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
                VektorParser.parse("""<svg><mask id="m"><rect x="0" y="0" width="1" height="1"/></mask></svg>""")
            val byId = result.doc.getElementById("m") ?: fail("getElementById(\"m\") must return a node")
            assertIs<SvgMask>(byId)
            assertEquals("m", byId.id)
        }

    @Test
    fun `getElementById on a non-mask id returns a non-SvgMask node`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><rect id="r" width="1" height="1"/></svg>""")
            val node = result.doc.getElementById("r") ?: fail("rect with id r must be indexed")
            // Confirm it is NOT an SvgMask (the typed guard a real maskById would apply)
            assertTrue(node !is SvgMask, "a rect id must not be an SvgMask")
        }

    @Test
    fun `getElementById returns null for a missing id`() =
        runTest {
            val result = VektorParser.parse("""<svg><mask id="m"><rect x="0" y="0" width="1" height="1"/></mask></svg>""")
            assertNull(result.doc.getElementById("absent"), "missing id must resolve to null")
        }
}
