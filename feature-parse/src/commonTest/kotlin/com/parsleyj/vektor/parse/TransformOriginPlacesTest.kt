package com.parsleyj.vektor.parse

import com.parsleyj.vektor.core.projection.hitTest
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

private const val SHAPE = """<rect width="4" height="4" transform="scale(2)" transform-origin="10 5"/>"""

/** The origin of an element is a point in the coordinates around that element, wherever its shape is used. */
class TransformOriginPlacesTest {
    @Test
    fun `a copy of a shape keeps the origin of the copy and the one of the shape`() =
        runTest {
            val copy = """href="#shape" x="3" transform="scale(4)" transform-origin="40 60""""
            assertSameDrawing(
                actual = """<defs>${SHAPE.replace(
                    oldValue = "<rect",
                    newValue = "<rect id=\"shape\"",
                )}</defs><use $copy/>""",
                expected = """<g transform="matrix(4 0 0 4 -108 -180)">$SHAPE</g>""",
            )
        }

    @Test
    fun `a copy of a copy keeps every origin`() =
        runTest {
            assertSameDrawing(
                actual = """<defs>${SHAPE.replace(oldValue = "<rect", newValue = "<rect id=\"shape\"")}
                    <use id="copy" href="#shape" transform="scale(2)" transform-origin="20 10"/></defs>
                    <use href="#copy" transform="scale(4)" transform-origin="40 60"/>""",
                expected = """<g transform="matrix(4 0 0 4 -120 -180)"><g transform="matrix(2 0 0 2 -20 -10)">$SHAPE</g></g>""",
            )
        }

    @Test
    fun `mask content in bounding box units keeps its origin`() =
        runTest {
            val shape = """<rect width=".25" height=".25" transform="scale(2)" transform-origin=".5 .5"/>"""
            val masked = """<rect width="64" height="32" mask="url(#mask)"/>"""
            assertSameDrawing(
                actual = """<mask id="mask" maskContentUnits="objectBoundingBox">$shape</mask>$masked""",
                expected = """<mask id="mask" maskContentUnits="objectBoundingBox"><g>$shape</g></mask>$masked""",
            )
        }

    @Test
    fun `text on a path follows the origin of the path`() =
        runTest {
            val text = """<text><textPath href="#line">a</textPath></text>"""
            assertSameDrawing(
                actual = """<defs><path id="line" d="M0 0H50" transform="scale(2)" transform-origin="10 5"/></defs>$text""",
                expected = """<defs><path id="line" d="M0 0H50" transform="matrix(2 0 0 2 -10 -5)"/></defs>$text""",
            )
        }

    @Test
    fun `a shape that its origin moves into the visible part is drawn`() =
        runTest {
            val moved =
                document(content = """<rect width="4" height="4" transform="scale(-1)" transform-origin="450 450"/>""")
            val visible =
                ProjectAssembly.pipeline().renderTree(
                    document = moved,
                    viewport = Rect(x = 890f, y = 890f, width = 20f, height = 20f),
                )
            assertEquals(expected = 1, actual = visible.size)
        }

    @Test
    fun `a transform of the root counts for the visible part`() =
        runTest {
            val placements =
                mapOf(
                    """transform="translate(-400 0)"""" to Rect(x = 410f, y = 12f, width = 10f, height = 10f),
                    """transform="scale(-1)" transform-origin="450 450"""" to
                        Rect(x = 880f, y = 880f, width = 10f, height = 10f),
                    """transform="scale(.001)" transform-origin="0 0"""" to
                        Rect(x = 500f, y = 500f, width = 10f, height = 10f),
                )
            for (placement in placements) {
                val shape = placement.value
                val svg =
                    """<svg viewBox="0 0 1000 1000" ${placement.key}>
                        <rect x="${shape.x}" y="${shape.y}" width="10" height="10"/><rect x="9999999" width="10" height="10"/></svg>"""
                val doc = VektorParser.parse(xml = svg).doc
                val visible =
                    ProjectAssembly.pipeline().renderTree(
                        document = doc,
                        viewport = Rect(x = 0f, y = 0f, width = 30f, height = 30f),
                    )
                val drawn = assertIs<Container>(value = visible.single(), message = placement.key).children
                assertEquals(
                    expected = listOf(element = shape),
                    actual =
                        drawn.map {
                            assertIs<PathLike>(value = it).localBounds
                        },
                    message = placement.key,
                )
            }
        }

    @Test
    fun `a copy with an origin is one shape and a hit finds the use`() =
        runTest {
            val doc =
                document(
                    content = """<defs>${SHAPE.replace(
                        oldValue = "<rect",
                        newValue = "<rect id=\"shape\"",
                    )}</defs><use id="use" href="#shape"/>""",
                )
            val tree = ProjectAssembly.pipeline().renderTree(document = doc)
            assertIs<PathLike>(value = assertIs<Container>(value = tree.single()).children.single())
            assertEquals(
                expected = doc.getElementById(svgId = "use")?.nodeId,
                actual = tree.hitTest(point = Point(x = -9f, y = -4f)),
            )
        }

    private suspend fun assertSameDrawing(
        actual: String,
        expected: String,
    ) {
        assertEquals(expected = document(content = expected).drawing(), actual = document(content = actual).drawing())
    }

    private suspend fun document(content: String) =
        VektorParser.parse(xml = """<svg viewBox="0 0 1000 1000">$content</svg>""").doc
}
