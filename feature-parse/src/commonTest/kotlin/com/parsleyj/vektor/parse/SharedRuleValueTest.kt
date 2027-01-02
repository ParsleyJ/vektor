package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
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
            val points = List(size = POINT_COUNT) { "${it % 100}.5% ${it % 90}.5%" }.joinToString()
            val result =
                parse(
                    content =
                        "<style>rect{clip-path:polygon($points)}</style>" + "<rect/>".repeat(n = RECT_COUNT),
                )

            val clips = rectsOf(result = result).map { it.style.clipPath }
            val polygon =
                assertIs<BasicShape.Polygon>(value = assertIs<ClipPathValue.Shape>(value = clips.first()).shape)
            assertEquals(expected = POINT_COUNT, actual = polygon.points.size)
            assertEquals(expected = RECT_COUNT, actual = clips.size)
            assertSame(expected = clips.first(), actual = clips.last())
            assertTrue(actual = clips.all { it === clips.first() })
        }

    @Test
    fun `every list that a rule sets is one value for all the elements it matches`() =
        runTest {
            val css = "rect{filter:blur(1px) blur(2px);stroke-dasharray:1 2 3;clip-path:path('M0 0L9 9')}"
            val rects = rectsOf(result = parse(content = "<style>$css</style><rect/><rect/>"))
            val first = rects[0].style
            val second = rects[1].style

            assertSame(expected = first.filter.let(block = ::assertNotNull), actual = second.filter)
            assertSame(expected = first.strokeDashArray.let(block = ::assertNotNull), actual = second.strokeDashArray)
            assertSame(expected = first.clipPath.let(block = ::assertNotNull), actual = second.clipPath)
        }

    @Test
    fun `gradient stops share the colour of a rule and each reports one that cannot be read`() =
        runTest {
            val result =
                parse(
                    content = "<style>stop{stop-color:#123456;stop-opacity:half}</style><linearGradient><stop/>\n<stop/></linearGradient>",
                )

            val stops =
                assertIs<SvgLinearGradient>(
                    value =
                        result.doc.root.children
                            .single(),
                ).stops
            assertSame(expected = stops[0].stopColor, actual = stops[1].stopColor)
            assertEquals(expected = listOf(1, 2), actual = result.issues.map { it.source?.line })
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

            assertEquals(
                expected = listOf(triangle(width = 10f, height = 8f), triangle(width = 30f, height = 20f)),
                actual = shapes.map(transform = ::clipCommandsOf),
            )
        }

    @Test
    fun `a rule in em is measured with the font size of each element`() =
        runTest {
            val css = "rect{stroke-width:2em;filter:blur(1em);rx:1em}text{font-size:2em}"
            val content =
                "<rect font-size='10'/><rect font-size='20'/>" +
                    "<g font-size='5'><text>a</text></g><g font-size='7'><text>b</text></g>"
            val children = parse(content = "<style>$css</style>$content").doc.root.children
            val rects = children.filterIsInstance<SvgRect>()
            val texts = children.filterIsInstance<SvgG>().flatMap { it.children }.filterIsInstance<SvgText>()

            assertEquals(expected = listOf(20f, 40f), actual = rects.map { it.style.strokeWidth })
            assertEquals(expected = listOf(10f, 20f), actual = rects.map { it.rx })
            assertNotEquals(illegal = rects[0].style.filter, actual = rects[1].style.filter)
            assertEquals(expected = listOf(10f, 14f), actual = texts.map { it.style.fontSize })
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

            assertEquals(
                expected =
                    listOf(
                        ResolvedPaint.Solid(color = TestColors.RED),
                        ResolvedPaint.Solid(color = TestColors.BLUE),
                    ),
                actual =
                    shapes.map {
                        it.fill
                    },
            )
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

            assertEquals(expected = listOf(3f, 5f), actual = shapes.map { it.stroke?.width })
        }

    @Test
    fun `one rule sets on each element only the geometry that it has`() =
        runTest {
            val result = parse(content = "<style>*{width:40;r:7}</style><rect/><circle/>")

            val children = result.doc.root.children
            assertEquals(expected = 40f, actual = assertIs<SvgRect>(value = children[0]).width)
            assertEquals(expected = 7f, actual = assertIs<SvgCircle>(value = children[1]).r)
            assertEquals(expected = emptyList(), actual = result.issues)
        }

    @Test
    fun `an unreadable value of one rule is reported at each element and leaves its own value`() =
        runTest {
            val result =
                parse(
                    content =
                        "<style>rect,tspan{stroke-width:thick}</style>\n" +
                            """<rect stroke-width="1"/><rect stroke-width="2"/><text>""" + "\n" +
                            "<tspan>a</tspan>\n" +
                            "<tspan>b</tspan></text>",
                )

            assertEquals(
                expected = listOf(1f, 2f),
                actual =
                    result.doc.root.children
                        .filterIsInstance<SvgRect>()
                        .map { it.style.strokeWidth },
            )
            assertEquals(
                expected =
                    setOf(
                        element = "could not parse stroke-width: thick; ignoring the declaration",
                    ),
                actual =
                    result.issues
                        .map {
                            it.message
                        }.toSet(),
            )
            assertEquals(expected = listOf(3, 4, null, null), actual = result.issues.map { it.source?.line })
        }

    private suspend fun parse(content: String): ParseResult =
        VektorParser.parse(xml = """<svg viewBox="0 0 100 100">$content</svg>""")

    private fun rectsOf(result: ParseResult): List<SvgRect> =
        result.doc.root.children
            .map { assertIs<SvgRect>(value = it) }

    /** The projected shapes of [groups], each of which holds one. */
    private suspend fun shapesInGroups(
        css: String,
        groups: String,
    ): List<PathLike> {
        val document = parse(content = "<style>$css</style>$groups").doc
        val root = assertIs<Container>(value = ProjectAssembly.pipeline().renderTree(document = document).single())
        return root.children.map { assertIs<PathLike>(value = assertIs<Container>(value = it).children.single()) }
    }

    private fun clipCommandsOf(shape: PathLike): List<PathCommand> =
        shape.clip
            .let(block = ::assertNotNull)
            .children
            .single()
            .path.commands

    private fun triangle(
        width: Float,
        height: Float,
    ): List<PathCommand> =
        listOf(
            PathCommand.MoveTo(x = 0f, y = 0f),
            PathCommand.LineTo(x = width, y = 0f),
            PathCommand.LineTo(x = width, y = height),
            PathCommand.Close,
        )

    private companion object {
        const val RECT_COUNT = 1_000
        const val POINT_COUNT = 4_000
    }
}
