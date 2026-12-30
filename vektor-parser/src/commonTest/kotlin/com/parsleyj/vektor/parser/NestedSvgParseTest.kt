package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.core.geometry.Rect as GeomRect

/**
 * Parser coverage for nested `<svg>` frames and percentage resolution
 * against the parent viewport.
 */
class NestedSvgParseTest {
    @Test
    fun `nested svg keeps its authored children directly`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 200 200">
                        <svg id="nested" width="100" height="50" viewBox="0 0 20 10"><rect id="child" width="20" height="10"/></svg>
                    </svg>""",
                )
            val nested = outerOf(result)
            assertEquals("child", assertIs<SvgRect>(nested.children.single()).id)
            result.doc.walk { node ->
                assertTrue(node !is SvgClipPath)
                assertTrue(node.id?.startsWith("__vektor") != true)
            }
        }

    /** @covers SVG11.7.9.01 */
    @Test
    fun `nested svg with authored size stores its frame and translation`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 200 200">
                        <svg x="40" y="40" width="80" height="80"><circle cx="100" cy="100" r="120"/></svg>
                    </svg>""",
                )
            val outer = outerOf(result)
            assertEquals(Affine.translate(40f, 40f), outer.transform, "outer wrapper translates to (x, y)")
            assertEquals(Size(80f, 80f), outer.viewport?.size)
            assertIs<SvgCircle>(outer.children.single())
        }

    @Test
    fun `nested svg percentages resolve against the parent viewport`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 200 200">
                        <svg x="25%" y="25%" width="50%" height="50%"><rect width="100%" height="100%"/></svg>
                    </svg>""",
                )
            val outer = outerOf(result)
            assertEquals(Affine.translate(50f, 50f), outer.transform, "25% of the 200-unit root viewport")
            assertEquals(Size(100f, 100f), outer.viewport?.size)
            // The child rect's own percentages resolve against the NESTED
            // viewport (100×100), not the root.
            val rect = assertIs<SvgRect>(outer.children.single())
            assertEquals(100f, rect.width, "100% of the nested 100-unit viewport")
            assertEquals(100f, rect.height)
        }

    /** @covers SVG11.7.7.03 */
    @Test
    fun `nested svg viewBox maps into the viewport via preserveAspectRatio`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 200 200">
                        <svg width="100" height="50" viewBox="0 0 200 200"><circle r="10"/></svg>
                    </svg>""",
                )
            val outer = outerOf(result)
            assertEquals(GeomRect(0f, 0f, 200f, 200f), outer.viewport?.viewBox)
            assertEquals(Size(100f, 50f), outer.viewport?.size)
            assertIs<SvgCircle>(outer.children.single())
        }

    @Test
    fun `overflow visible suppresses the viewport clip`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 200 200">
                        <svg x="40" y="40" width="80" height="80" overflow="visible"><circle r="120"/></svg>
                    </svg>""",
                )
            val outer = outerOf(result)
            assertNull(outer.style.clipPath, "overflow:visible → no synthetic clip")
            assertIs<SvgCircle>(outer.children.single())
        }

    /** @covers SVG11.5.1.02 */
    @Test
    fun `nested svg without authored size is not clipped`() =
        runTest {
            // resvg structure/svg/nested-svg-one-with-rect-and-one-with-viewBox:
            // only a viewBox → viewport defaults to 100% of the parent and the
            // content is NOT clipped.
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 200 100">
                        <svg viewBox="0 0 200 100"><circle r="10"/></svg>
                    </svg>""",
                )
            val outer = outerOf(result)
            assertNull(outer.style.clipPath, "unauthored size → no viewport clip")
            assertFalse(outer.viewport?.sizeAuthored ?: true)
            assertEquals(Size(200f, 100f), outer.viewport?.size)
            assertIs<SvgCircle>(outer.children.single())
        }

    /** @covers SVG11.5.1.03 */
    @Test
    fun `zero size disables the nested svg entirely`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 200 200">
                        <svg width="0" height="80"><circle r="10"/></svg>
                        <rect width="5" height="5"/>
                    </svg>""",
                )
            assertEquals(1, result.doc.root.children.size, "the zero-size nested svg subtree is dropped")
            assertIs<SvgRect>(
                result.doc.root.children
                    .single(),
                "the following sibling still parses",
            )
        }

    @Test
    fun `deeply nested svg viewports stack`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 200 200">
                        <svg x="40" y="40" width="80" height="80">
                            <svg x="25%" y="25%" width="50%" height="50%"><circle r="10"/></svg>
                        </svg>
                    </svg>""",
                )
            val outer = outerOf(result)
            val nested = assertIs<SvgG>(outer.children.single())
            assertEquals(
                Affine.translate(20f, 20f),
                nested.transform,
                "the inner svg's 25% resolves against the MIDDLE viewport (80), not the root (200)",
            )
        }

    /** @covers SVG11.7.10.05, SVG11.7.10.06 */
    @Test
    fun `shape percentages resolve against the root viewBox`() =
        runTest {
            val result = VektorParser.parse("""<svg viewBox="0 0 200 100"><rect x="10%" y="10%" width="50%" height="50%"/></svg>""")
            val rect =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(20f, rect.x, "10% of viewport width 200")
            assertEquals(10f, rect.y, "10% of viewport height 100")
            assertEquals(100f, rect.width)
            assertEquals(50f, rect.height)
        }

    /** @covers SVG11.7.10.07 */
    @Test
    fun `circle radius percentage uses the normalized diagonal`() =
        runTest {
            val result = VektorParser.parse("""<svg viewBox="0 0 100 100"><circle cx="100%" cy="50%" r="50%"/></svg>""")
            val circle =
                assertIs<SvgCircle>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(100f, circle.cx)
            assertEquals(50f, circle.cy)
            assertEquals(50f, circle.r, absoluteTolerance = 0.01f, message = "sqrt((100²+100²)/2) = 100 → 50% = 50")
        }

    @Test
    fun `nested svg keeps id and remains use-addressable structure`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 200 200">
                        <svg id="inner-svg" width="10" height="10"/>
                    </svg>""",
                )
            val outer = outerOf(result)
            assertEquals("inner-svg", outer.id, "the wrapper keeps the authored id")
            assertTrue(outer.children.isEmpty(), "an empty nested svg has no authored children")
        }

    private fun outerOf(result: ParseResult): SvgG =
        assertIs<SvgG>(
            result.doc.root.children
                .single(),
        )
}
