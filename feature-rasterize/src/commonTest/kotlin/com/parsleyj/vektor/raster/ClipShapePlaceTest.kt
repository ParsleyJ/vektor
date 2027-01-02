package com.parsleyj.vektor.raster

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private const val SIDE = 100

/** A square from 30 to 70 with a stroke of 8, clipped by a CSS shape and by a `<clipPath>` that says the same in user space. */
class ClipShapePlaceTest {
    @Test
    fun `edge tolerance is bounded and excludes interior differences`() {
        val expected =
            List(
                size = SIDE,
            ) { ".".repeat(n = SIDE / 2) + "f".repeat(n = SIDE / 2) }.joinToString(separator = "\n")
        val actual = expected.toCharArray()
        val edgeX = SIDE / 2
        actual[edgeX] = '.'
        actual[SIDE + 1 + edgeX] = '.'
        compareWithEdgeTolerance(expected = expected, actual = actual.concatToString(), shape = "two edge differences")
        actual[2 * (SIDE + 1) + edgeX] = '.'
        assertFailsWith<AssertionError> {
            compareWithEdgeTolerance(
                expected = expected,
                actual = actual.concatToString(),
                shape = "three edge differences",
            )
        }
        actual[2 * (SIDE + 1) + edgeX] = 'f'
        actual[SIDE + 1 + edgeX] = 'f'
        actual[SIDE / 4] = 'f'
        assertFailsWith<AssertionError> {
            compareWithEdgeTolerance(
                expected = expected,
                actual = actual.concatToString(),
                shape = "interior difference",
            )
        }
    }

    @Test
    fun `four elliptical corners clip their own regions`() =
        compare(
            "inset(0 round 16px 12px 8px 4px / 8px 16px 12px 4px) fill-box" to
                """<path d="M46 30 H58 A12 16 0 0 1 70 46 V58 A8 12 0 0 1 62 70 H34 A4 4 0 0 1 30 66 V38 A16 8 0 0 1 46 30 Z"/>""",
            allowAntialiasedEdgeDifferences = true,
        )

    @Test
    fun `right side limits corner radii`() =
        compare(
            "inset(0 round 0 20px 60px 0) fill-box" to
                """<path d="M30 30 H60 A10 10 0 0 1 70 40 A30 30 0 0 1 40 70 H30 Z"/>""",
        )

    @Test
    fun `left side limits corner radii`() =
        compare(
            "inset(0 round 20px 0 0 60px) fill-box" to
                """<path d="M40 30 H70 V70 H60 A30 30 0 0 1 30 40 A10 10 0 0 1 40 30 Z"/>""",
        )

    @Test
    fun `bottom side limits corner radii`() =
        compare(
            "inset(0 round 0 0 60px 20px / 0 0 10px 10px) fill-box" to
                """<path d="M30 30 H70 V65 A30 5 0 0 1 40 70 A10 5 0 0 1 30 65 Z"/>""",
        )

    @Test
    fun `lengths begin at the corner of the box with the stroke`() =
        compare(
            "circle(10px at 10px 10px)" to """<circle cx="36" cy="36" r="10"/>""",
            "ellipse(10px 5px at 10px 25%)" to """<ellipse cx="36" cy="38" rx="10" ry="5"/>""",
            "polygon(0px 0px, 20px 0px, 0px 50%)" to """<path d="M 26 26 L 46 26 L 26 50 Z"/>""",
            "path('M 0 0 L 20 0 L 0 20 Z')" to """<path d="M 26 26 L 46 26 L 26 46 Z"/>""",
            "inset(6px)" to """<rect x="32" y="32" width="36" height="36"/>""",
            "circle(10px at 10px 10px) border-box" to """<circle cx="36" cy="36" r="10"/>""",
            "circle(10px at 10px 10px) stroke-box" to """<circle cx="36" cy="36" r="10"/>""",
        )

    @Test
    fun `a named box is the one that lengths begin at`() =
        compare(
            "circle(10px at 10px 10px) fill-box" to """<circle cx="40" cy="40" r="10"/>""",
            "polygon(0px 0px, 20px 0px, 0px 50%) fill-box" to """<path d="M 30 30 L 50 30 L 30 50 Z"/>""",
            "path('M 0 0 L 20 0 L 0 20 Z') fill-box" to """<path d="M 30 30 L 50 30 L 30 50 Z"/>""",
            "path('M 20 20 L 50 20 L 20 50 Z') view-box" to """<path d="M 20 20 L 50 20 L 20 50 Z"/>""",
        )

    @Test
    fun `insets that meet leave nothing and large corners shrink together`() =
        compare(
            "inset(60%) fill-box" to "",
            "inset(60% round 5px) fill-box" to "",
            "inset(0px 80% 0px 30%) fill-box" to "",
            "inset(10px round 200px) fill-box" to """<circle cx="50" cy="50" r="10"/>""",
            "inset(0px 10px round 20px / 10px) fill-box" to
                """<rect x="40" y="30" width="20" height="40" rx="10" ry="5"/>""",
        )

    @Test
    fun `a side is measured from the centre on each axis`() =
        compare(
            "ellipse(closest-side farthest-side at 10px 10px) fill-box" to
                """<ellipse cx="40" cy="40" rx="10" ry="30"/>""",
            "circle(closest-side at 65px 20px) fill-box" to """<circle cx="95" cy="50" r="20"/>""",
            "circle(farthest-side at 45px 20px) fill-box" to """<circle cx="75" cy="50" r="45"/>""",
        )

    private fun compare(
        vararg shapes: Pair<String, String>,
        allowAntialiasedEdgeDifferences: Boolean = false,
    ) = runTest {
        awaitSkiaRuntime()
        for (shape in shapes) {
            val expected = pixels(clip = "url(#c)", definition = """<clipPath id="c">${shape.second}</clipPath>""")
            val actual = pixels(clip = shape.first, definition = "")
            if (allowAntialiasedEdgeDifferences) {
                compareWithEdgeTolerance(expected = expected, actual = actual, shape = shape.first)
            } else {
                assertEquals(expected = expected, actual = actual, message = shape.first)
            }
        }
    }

    private fun compareWithEdgeTolerance(
        expected: String,
        actual: String,
        shape: String,
    ) {
        val expectedRows = expected.lines()
        val actualRows = actual.lines()
        val differences = mutableListOf<String>()
        val interiorDifferences = mutableListOf<String>()
        for (y in 0 until SIDE) {
            for (x in 0 until SIDE) {
                val pixel = expectedRows[y][x]
                if (pixel != actualRows[y][x]) {
                    val coordinate = "($x, $y)"
                    differences.add(element = coordinate)
                    val awayFromEdge =
                        (maxOf(a = 0, b = y - 1)..minOf(a = SIDE - 1, b = y + 1)).all { neighborY ->
                            (maxOf(a = 0, b = x - 1)..minOf(a = SIDE - 1, b = x + 1)).all { neighborX ->
                                expectedRows[neighborY][neighborX] == pixel
                            }
                        }
                    if (awayFromEdge) {
                        interiorDifferences.add(element = coordinate)
                    }
                }
            }
        }
        assertTrue(
            actual = differences.size <= MAX_EDGE_DIFFERENCES && interiorDifferences.isEmpty(),
            message = "$shape: ${differences.size} differing pixels: $differences; interior: $interiorDifferences",
        )
    }

    /** The drawn pixels as text, one sign each, so that a difference can be read. */
    private suspend fun pixels(
        clip: String,
        definition: String,
    ): String {
        val svg =
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $SIDE $SIDE">$definition""" +
                """<rect x="30" y="30" width="40" height="40" fill="red" stroke="blue" stroke-width="8" clip-path="$clip"/></svg>"""
        val pixels = IntArray(size = SIDE * SIDE)
        VektorRasterizer
            .rasterize(
                document = VektorParser.parse(xml = svg).doc,
                size = PixelSize(width = SIDE, height = SIDE),
            ).bitmap
            .readPixels(buffer = pixels)
        return pixels
            .toList()
            .chunked(
                size = SIDE,
            ).joinToString(separator = "\n") { row -> row.joinToString(separator = "", transform = ::sign) }
    }

    private fun sign(pixel: Int): String =
        when {
            pixel ushr ALPHA_SHIFT < HALF -> "."
            pixel and BLUE > HALF -> "s"
            else -> "f"
        }

    private companion object {
        const val ALPHA_SHIFT = 24
        const val HALF = 128
        const val BLUE = 0xFF
        const val MAX_EDGE_DIFFERENCES = 2
    }
}
