package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.style.ClipPathValue
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.core.geometry.Rect as GeomRect

/**
 * Parser coverage for nested `<svg>` viewports (issue #179, STR-4): the
 * parse-time lowering to the symbol-expansion shape — outer [SvgG]
 * (translate + synthetic viewport clip) holding an inner [SvgG]
 * (viewBox fit) — plus percentage resolution against the PARENT
 * viewport via the parse-time viewport stack.
 */
class NestedSvgParseTest {
    /** @covers SVG11.7.9.01 */
    @Test
    fun `nested svg with authored size lowers to clip plus translate wrapper`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 200 200">
                        <svg x="40" y="40" width="80" height="80"><circle cx="100" cy="100" r="120"/></svg>
                    </svg>""",
                )
            val outer = outerOf(result)
            assertEquals(Affine.translate(40f, 40f), outer.transform, "outer wrapper translates to (x, y)")
            val viewportG = assertIs<SvgG>(outer.children.single(), "outer holds the synthetic viewport group")
            val clipRef = assertIs<ClipPathValue.Ref>(viewportG.style.clipPath, "authored size establishes the viewport clip")
            assertEquals(2, viewportG.children.size, "synthetic clipPath + inner fit group")
            val clip = assertIs<SvgClipPath>(viewportG.children[0])
            assertEquals(clipRef.id, clip.id, "the viewport group references its own synthetic clip")
            val clipRect = assertIs<SvgRect>(clip.children.single())
            assertEquals(80f, clipRect.width, "clip rect is the viewport box")
            assertEquals(80f, clipRect.height)
            val inner = assertIs<SvgG>(viewportG.children[1])
            assertEquals(Affine.identity(), inner.transform, "no viewBox → identity fit")
            assertIs<SvgCircle>(inner.children.single())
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
            val viewportG = assertIs<SvgG>(outer.children.single())
            val clip = assertIs<SvgClipPath>(viewportG.children[0])
            val clipRect = assertIs<SvgRect>(clip.children.single())
            assertEquals(100f, clipRect.width, "50% of the 200-unit root viewport")
            // The child rect's own percentages resolve against the NESTED
            // viewport (100×100), not the root.
            val inner = assertIs<SvgG>(viewportG.children[1])
            val rect = assertIs<SvgRect>(inner.children.single())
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
            val inner = assertIs<SvgG>(assertIs<SvgG>(outer.children.single()).children[1])
            assertEquals(
                viewBoxFit(GeomRect(0f, 0f, 200f, 200f), Size(100f, 50f), PreserveAspectRatio.DEFAULT),
                inner.transform,
                "inner group carries the viewBox→viewport fit",
            )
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
            val inner = assertIs<SvgG>(outer.children.single(), "no viewport group, just the inner fit group")
            assertNull(inner.style.clipPath, "the inner fit group carries no clip either")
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
            val inner = assertIs<SvgG>(outer.children.single())
            assertNull(inner.style.clipPath, "no synthetic viewport group on the unclipped path")
            assertEquals(
                viewBoxFit(GeomRect(0f, 0f, 200f, 100f), Size(200f, 100f), PreserveAspectRatio.DEFAULT),
                inner.transform,
                "the fit still applies against the inherited 100% viewport",
            )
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
            val innerFit = assertIs<SvgG>(assertIs<SvgG>(outer.children.single()).children[1])
            val nested = assertIs<SvgG>(innerFit.children.single())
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
            assertTrue(outer.children.isNotEmpty(), "even an empty nested svg keeps its synthetic viewport group")
        }

    private fun outerOf(result: ParseResult): SvgG =
        assertIs<SvgG>(
            result.doc.root.children
                .single(),
        )
}
