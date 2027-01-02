package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.document.geometry.Rect as GeomRect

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
                    xml = """<svg viewBox="0 0 200 200">
                        <svg id="nested" width="100" height="50" viewBox="0 0 20 10"><rect id="child" width="20" height="10"/></svg>
                    </svg>""",
                )
            val nested = outerOf(result = result)
            assertEquals(expected = "child", actual = assertIs<SvgRect>(value = nested.children.single()).id)
            result.doc.walk { node ->
                assertTrue(actual = node !is SvgClipPath)
                assertTrue(actual = node.id?.startsWith(prefix = "__vektor") != true)
            }
        }

    /** @covers SVG11.7.9.01 */
    @Test
    fun `nested svg with authored size stores its frame and translation`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 200 200">
                        <svg x="40" y="40" width="80" height="80"><circle cx="100" cy="100" r="120"/></svg>
                    </svg>""",
                )
            val outer = outerOf(result = result)
            assertEquals(
                expected = Affine.translate(tx = 40f, ty = 40f),
                actual = outer.transform,
                message = "outer wrapper translates to (x, y)",
            )
            assertEquals(expected = Size(width = 80f, height = 80f), actual = outer.viewport?.size)
            assertIs<SvgCircle>(value = outer.children.single())
        }

    @Test
    fun `nested svg percentages resolve against the parent viewport`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 200 200">
                        <svg x="25%" y="25%" width="50%" height="50%"><rect width="100%" height="100%"/></svg>
                    </svg>""",
                )
            val outer = outerOf(result = result)
            assertEquals(
                expected = Affine.translate(tx = 50f, ty = 50f),
                actual = outer.transform,
                message = "25% of the 200-unit root viewport",
            )
            assertEquals(expected = Size(width = 100f, height = 100f), actual = outer.viewport?.size)
            // The child rect's own percentages resolve against the NESTED
            // viewport (100×100), not the root.
            val rect = assertIs<SvgRect>(value = outer.children.single())
            assertEquals(expected = 100f, actual = rect.width, message = "100% of the nested 100-unit viewport")
            assertEquals(expected = 100f, actual = rect.height)
        }

    /** @covers SVG11.7.7.03 */
    @Test
    fun `nested svg viewBox maps into the viewport via preserveAspectRatio`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 200 200">
                        <svg width="100" height="50" viewBox="0 0 200 200"><circle r="10"/></svg>
                    </svg>""",
                )
            val outer = outerOf(result = result)
            assertEquals(
                expected = GeomRect(x = 0f, y = 0f, width = 200f, height = 200f),
                actual = outer.viewport?.viewBox,
            )
            assertEquals(expected = Size(width = 100f, height = 50f), actual = outer.viewport?.size)
            assertIs<SvgCircle>(value = outer.children.single())
        }

    @Test
    fun `overflow visible suppresses the viewport clip`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 200 200">
                        <svg x="40" y="40" width="80" height="80" overflow="visible"><circle r="120"/></svg>
                    </svg>""",
                )
            val outer = outerOf(result = result)
            assertNull(actual = outer.style.clipPath, message = "overflow:visible → no synthetic clip")
            assertIs<SvgCircle>(value = outer.children.single())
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
                    xml = """<svg viewBox="0 0 200 100">
                        <svg viewBox="0 0 200 100"><circle r="10"/></svg>
                    </svg>""",
                )
            val outer = outerOf(result = result)
            assertNull(actual = outer.style.clipPath, message = "unauthored size → no viewport clip")
            assertFalse(actual = outer.viewport?.sizeAuthored ?: true)
            assertEquals(expected = Size(width = 200f, height = 100f), actual = outer.viewport?.size)
            assertIs<SvgCircle>(value = outer.children.single())
        }

    /** @covers SVG11.5.1.03 */
    @Test
    fun `zero size disables the nested svg entirely`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 200 200">
                        <svg width="0" height="80"><circle r="10"/></svg>
                        <rect width="5" height="5"/>
                    </svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "the zero-size nested svg subtree is dropped",
            )
            assertIs<SvgRect>(
                value =
                    result.doc.root.children
                        .single(),
                message = "the following sibling still parses",
            )
        }

    @Test
    fun `deeply nested svg viewports stack`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 200 200">
                        <svg x="40" y="40" width="80" height="80">
                            <svg x="25%" y="25%" width="50%" height="50%"><circle r="10"/></svg>
                        </svg>
                    </svg>""",
                )
            val outer = outerOf(result = result)
            val nested = assertIs<SvgG>(value = outer.children.single())
            assertEquals(
                expected = Affine.translate(tx = 20f, ty = 20f),
                actual = nested.transform,
                message = "the inner svg's 25% resolves against the MIDDLE viewport (80), not the root (200)",
            )
        }

    /** @covers SVG11.7.10.05, SVG11.7.10.06 */
    @Test
    fun `shape percentages resolve against the root viewBox`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 200 100"><rect x="10%" y="10%" width="50%" height="50%"/></svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 20f, actual = rect.x, message = "10% of viewport width 200")
            assertEquals(expected = 10f, actual = rect.y, message = "10% of viewport height 100")
            assertEquals(expected = 100f, actual = rect.width)
            assertEquals(expected = 50f, actual = rect.height)
        }

    /** @covers SVG11.7.10.07 */
    @Test
    fun `circle radius percentage uses the normalized diagonal`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 100 100"><circle cx="100%" cy="50%" r="50%"/></svg>""",
                )
            val circle =
                assertIs<SvgCircle>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 100f, actual = circle.cx)
            assertEquals(expected = 50f, actual = circle.cy)
            assertEquals(
                expected = 50f,
                actual = circle.r,
                absoluteTolerance = 0.01f,
                message = "sqrt((100²+100²)/2) = 100 → 50% = 50",
            )
        }

    @Test
    fun `nested svg keeps id and remains use-addressable structure`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 200 200">
                        <svg id="inner-svg" width="10" height="10"/>
                    </svg>""",
                )
            val outer = outerOf(result = result)
            assertEquals(expected = "inner-svg", actual = outer.id, message = "the wrapper keeps the authored id")
            assertTrue(actual = outer.children.isEmpty(), message = "an empty nested svg has no authored children")
        }

    private fun outerOf(result: ParseResult): SvgG =
        assertIs<SvgG>(
            value =
                result.doc.root.children
                    .single(),
        )
}
