package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The value of a declaration in a style sheet is read once, and the elements it applies to share it. What it
 * means on an element still depends on that element.
 */
class SharedRuleValueTest {
    @Test
    fun `a long clip-path of a rule is one value for all the elements it matches`() =
        runTest {
            val points = List(POINT_COUNT) { "${it % 100}.5% ${it % 90}.5%" }.joinToString()
            val result = parse("<style>rect{clip-path:polygon($points)}</style>" + "<rect/>".repeat(RECT_COUNT))

            val clips = rectsOf(result).map { it.style.clipPath }
            val polygon = assertIs<BasicShape.Polygon>(assertIs<ClipPathValue.Shape>(clips.first()).shape)
            assertEquals(POINT_COUNT, polygon.points.size)
            assertEquals(RECT_COUNT, clips.size)
            assertSame(clips.first(), clips.last())
            assertTrue(clips.all { it === clips.first() })
        }

    @Test
    fun `every list that a rule sets is one value for all the elements it matches`() =
        runTest {
            val css = "rect{filter:blur(1px) blur(2px);stroke-dasharray:1 2 3;clip-path:path('M0 0L9 9')}"
            val rects = rectsOf(parse("<style>$css</style><rect/><rect/>"))
            val first = rects[0].style
            val second = rects[1].style

            assertSame(first.filter.let(::assertNotNull), second.filter)
            assertSame(first.strokeDashArray.let(::assertNotNull), second.strokeDashArray)
            assertSame(first.clipPath.let(::assertNotNull), second.clipPath)
        }

    @Test
    fun `gradient stops share the colour of a rule and each reports one that cannot be read`() =
        runTest {
            val result = parse("<style>stop{stop-color:#123456;stop-opacity:half}</style><linearGradient><stop/>\n<stop/></linearGradient>")

            val stops =
                assertIs<SvgLinearGradient>(
                    result.doc.root.children
                        .single(),
                ).stops
            assertSame(stops[0].stopColor, stops[1].stopColor)
            assertEquals(listOf(1, 2), result.issues.map { it.source?.line })
        }

    @Test
    fun `em and percentages of one rule are measured on each element`() =
        runTest {
            val shapes =
                shapesInGroups(
                    css = "rect{clip-path:polygon(0 0,100% 0,100% 1em)}",
                    groups =
                        """<g font-size="8"><rect width="10" height="50"/></g>""" +
                            """<g font-size="20"><rect width="30" height="50"/></g>""",
                )

            assertEquals(listOf(triangle(width = 10f, height = 8f), triangle(width = 30f, height = 20f)), shapes.map(::clipCommandsOf))
        }

    @Test
    fun `a rule in em is measured with the font size of each element`() =
        runTest {
            val css = "rect{stroke-width:2em;filter:blur(1em);rx:1em}text{font-size:2em}"
            val content =
                "<rect font-size='10'/><rect font-size='20'/>" +
                    "<g font-size='5'><text>a</text></g><g font-size='7'><text>b</text></g>"
            val children = parse("<style>$css</style>$content").doc.root.children
            val rects = children.filterIsInstance<SvgRect>()
            val texts = children.filterIsInstance<SvgG>().flatMap { it.children }.filterIsInstance<SvgText>()

            assertEquals(listOf(20f, 40f), rects.map { it.style.strokeWidth })
            assertEquals(listOf(10f, 20f), rects.map { it.rx })
            assertNotEquals(rects[0].style.filter, rects[1].style.filter)
            assertEquals(listOf(10f, 14f), texts.map { it.style.fontSize })
        }

    @Test
    fun `currentColor of one rule is the color of each element`() =
        runTest {
            val shapes =
                shapesInGroups(
                    css = "rect{fill:currentColor}",
                    groups =
                        """<g color="red"><rect width="1" height="1"/></g>""" +
                            """<g color="blue"><rect width="1" height="1"/></g>""",
                )

            assertEquals(listOf(ResolvedPaint.Solid(TestColors.RED), ResolvedPaint.Solid(TestColors.BLUE)), shapes.map { it.fill })
        }

    @Test
    fun `inherit of one rule takes the value around each element`() =
        runTest {
            val shapes =
                shapesInGroups(
                    css = "rect{stroke-width:inherit}",
                    groups =
                        """<g stroke="red" stroke-width="3"><rect width="1" height="1" stroke-width="1"/></g>""" +
                            """<g stroke="red" stroke-width="5"><rect width="1" height="1" stroke-width="2"/></g>""",
                )

            assertEquals(listOf(3f, 5f), shapes.map { it.stroke?.width })
        }

    @Test
    fun `one rule sets on each element only the geometry that it has`() =
        runTest {
            val result = parse("<style>*{width:40;r:7}</style><rect/><circle/>")

            val children = result.doc.root.children
            assertEquals(40f, assertIs<SvgRect>(children[0]).width)
            assertEquals(7f, assertIs<SvgCircle>(children[1]).r)
            assertEquals(emptyList(), result.issues)
        }

    @Test
    fun `an unreadable value of one rule is reported at each element and leaves its own value`() =
        runTest {
            val result =
                parse(
                    "<style>rect,tspan{stroke-width:thick}</style>\n" +
                        """<rect stroke-width="1"/><rect stroke-width="2"/><text>""" + "\n" +
                        "<tspan>a</tspan>\n" +
                        "<tspan>b</tspan></text>",
                )

            assertEquals(
                listOf(1f, 2f),
                result.doc.root.children
                    .filterIsInstance<SvgRect>()
                    .map { it.style.strokeWidth },
            )
            assertEquals(setOf("could not parse stroke-width: thick; ignoring the declaration"), result.issues.map { it.message }.toSet())
            assertEquals(listOf(3, 4, null, null), result.issues.map { it.source?.line })
        }

    private suspend fun parse(content: String): ParseResult = VektorParser.parse("""<svg viewBox="0 0 100 100">$content</svg>""")

    private fun rectsOf(result: ParseResult): List<SvgRect> =
        result.doc.root.children
            .map { assertIs<SvgRect>(it) }

    /** The projected shapes of [groups], each of which holds one. */
    private suspend fun shapesInGroups(
        css: String,
        groups: String,
    ): List<PathLike> {
        val document = parse("<style>$css</style>$groups").doc
        val root = assertIs<Container>(VektorPipeline.renderTree(document).single())
        return root.children.map { assertIs<PathLike>(assertIs<Container>(it).children.single()) }
    }

    private fun clipCommandsOf(shape: PathLike): List<PathCommand> =
        shape.clip
            .let(::assertNotNull)
            .children
            .single()
            .path.commands

    private fun triangle(
        width: Float,
        height: Float,
    ): List<PathCommand> =
        listOf(
            PathCommand.MoveTo(0f, 0f),
            PathCommand.LineTo(width, 0f),
            PathCommand.LineTo(width, height),
            PathCommand.Close,
        )

    private companion object {
        const val RECT_COUNT = 1_000
        const val POINT_COUNT = 4_000
    }
}
