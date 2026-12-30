package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.geometry.Affine
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** Render the same drawing with small and large user units onto the same pixel grid. */
class TextScaleTest {
    /** @covers SVG11.10.9.1.01 */
    @Test
    fun startAnchoredSpansKeepTheirPositions() =
        runTest {
            assertScaled { s ->
                """<text x="${2 * s}" y="${8 * s}" font-size="${3 * s}" text-anchor="start">""" +
                    "<tspan>a</tspan><tspan>b</tspan><tspan>c</tspan><tspan>d</tspan></text>"
            }
        }

    /** @covers SVG11.10.9.1.02 */
    @Test
    fun middleAnchorKeepsTheRunCentred() =
        runTest {
            assertScaled { s -> """<text x="${12 * s}" y="${8 * s}" font-size="${3 * s}" text-anchor="middle">Hello</text>""" }
        }

    /** @covers SVG11.10.9.1.03 */
    @Test
    fun endAnchorKeepsTheRunRightAligned() =
        runTest {
            assertScaled { s -> """<text x="${12 * s}" y="${8 * s}" font-size="${3 * s}" text-anchor="end">Hello</text>""" }
        }

    /** @covers SVG11.10.9.1.04 */
    @Test
    fun rightToLeftEndAnchorKeepsTheLeftEdgeFixed() =
        runTest {
            assertScaled { s ->
                """<text x="${4 * s}" y="${8 * s}" font-size="${3 * s}" direction="rtl" text-anchor="end">Hello</text>"""
            }
        }

    /** @covers SVG11.10.11.02 */
    @Test
    fun aTrailingSpaceAdvancesTheFollowingSpan() =
        runTest {
            awaitSkiaRuntime()
            for (s in listOf(1, 100)) {
                for (spacing in listOf("word-spacing='${0.5f * s}'", "letter-spacing='${0.5f * s}'")) {
                    val start = """<text x="${2 * s}" y="${8 * s}" font-size="${3 * s}" $spacing>"""
                    val whole = draw(s, "${start}Hello i</text>")
                    val split = draw(s, "$start<tspan>Hello </tspan><tspan>i</tspan></text>")
                    assertSameExtent(whole, split, vertical = false, label = "whole vs spans at scale $s, $spacing")
                }
            }
        }

    @Test
    fun letterSpacingStandsAfterEachLetter() =
        runTest {
            awaitSkiaRuntime()
            for (anchor in mapOf("ltr" to "start", "rtl" to "end")) {
                val start = """<text x="4" y="8" font-size="3" direction="${anchor.key}" text-anchor="${anchor.value}""""
                val spaced = draw(1, """$start letter-spacing="2">II</text>""")
                val placed = draw(1, """$start>I<tspan dx="2">I</tspan></text>""")
                assertSameExtent(placed, spaced, vertical = false, label = "letter-spacing vs dx, ${anchor.key}")
            }
        }

    @Test
    fun rightToLeftSpacingKeepsPositionAcrossRunsAndAnchors() =
        runTest {
            awaitSkiaRuntime()
            for (anchor in listOf("start", "middle", "end")) {
                for (wordSpacing in listOf(0, 1)) {
                    val start =
                        """<text x="12" y="8" font-size="3" direction="rtl" text-anchor="$anchor" """ +
                            """letter-spacing="1" word-spacing="$wordSpacing">"""
                    val whole = draw(1, "${start}II</text>")
                    val split = draw(1, "$start<tspan>I</tspan><tspan>I</tspan></text>")
                    assertSameExtent(whole, split, vertical = false, label = "$anchor word spacing $wordSpacing")
                    for (content in listOf("I I", "II ")) {
                        assertScaled { s ->
                            """<text xml:space="preserve" x="${12 * s}" y="${8 * s}" font-size="${3 * s}" """ +
                                """direction="rtl" text-anchor="$anchor" """ +
                                """letter-spacing="$s" word-spacing="${wordSpacing * s}">$content</text>"""
                        }
                    }
                }
            }
        }

    @Test
    fun wordSpacingAddsToLetterSpacing() =
        runTest {
            awaitSkiaRuntime()
            val start = """<text x="2" y="8" font-size="3" letter-spacing="1"""
            val both = draw(1, """$start" word-spacing="4">I I</text>""")
            val shifted = draw(1, """$start">I <tspan dx="4">I</tspan></text>""")
            assertSameExtent(both, shifted, vertical = false, label = "word-spacing vs dx")
            val split = draw(1, """$start" word-spacing="4"><tspan>I</tspan><tspan> I</tspan></text>""")
            assertSameExtent(both, split, vertical = false, label = "a run that begins with the space")
        }

    /** The first piece's letters run with the line in one half of the cases and against it in the other. */
    @Test
    fun aTrailingSpaceAdvancesInEitherDirection() =
        runTest {
            for (anchor in mapOf("ltr" to "start", "rtl" to "end")) {
                for (word in listOf("Hello ", "\u05E9\u05DC\u05D5\u05DD ")) {
                    assertScaled { s ->
                        """<text x="${2 * s}" y="${8 * s}" font-size="${3 * s}" direction="${anchor.key}" """ +
                            """text-anchor="${anchor.value}"><tspan>$word</tspan><tspan>i</tspan></text>"""
                    }
                }
            }
        }

    /** The text ends in the same letter at the same place, whether the space before it ends a span or not. */
    @Test
    fun aTrailingSpaceCountsOnceInEitherDirection() =
        runTest {
            awaitSkiaRuntime()
            for (anchor in mapOf("ltr" to "start", "rtl" to "end")) {
                for (word in listOf("Hello", "\u05E9\u05DC\u05D5\u05DD")) {
                    for (s in listOf(1, 100)) {
                        val start =
                            """<text x="${2 * s}" y="${8 * s}" font-size="${3 * s}" direction="${anchor.key}" text-anchor="${anchor.value}">"""
                        val whole = extent(draw(s, "$start$word ${word.first()}</text>"), vertical = false)
                        val split = extent(draw(s, "$start<tspan>$word </tspan><tspan>${word.first()}</tspan></text>"), vertical = false)
                        assertTrue(abs(whole.last - split.last) <= 2, "$word, ${anchor.key}, scale $s: whole $whole, in spans $split")
                    }
                }
            }
        }

    /** @covers SVG11.10.4.06 */
    @Test
    fun textLengthAdjustsTheGaps() =
        runTest {
            assertScaled { s ->
                """<text x="${2 * s}" y="${8 * s}" font-size="${3 * s}" textLength="${12 * s}" lengthAdjust="spacing">iiii</text>"""
            }
        }

    /** @covers SVG11.10.4.07 */
    @Test
    fun textLengthScalesTheGlyphs() =
        runTest {
            assertScaled { s ->
                """<text x="${2 * s}" y="${8 * s}" font-size="${3 * s}" textLength="${12 * s}" lengthAdjust="spacingAndGlyphs">iiii</text>"""
            }
        }

    /** @covers SVG11.10.9.1.02 */
    @Test
    fun verticalLatinAdvancesAlongTheColumn() =
        runTest {
            assertScaled(vertical = true) { s ->
                """<text x="${8 * s}" y="${12 * s}" font-size="${3 * s}" writing-mode="tb" text-anchor="middle">abcd</text>"""
            }
        }

    /** @covers SVG11.10.13.3.02 */
    @Test
    fun middleAnchorCentresTheRunOnThePath() =
        runTest {
            awaitSkiaRuntime()
            for (s in listOf(1, 100)) {
                val path = """<defs><path id="line" d="M0 ${8 * s} H${24 * s}"/></defs>"""
                val run = """<textPath xlink:href="#line" startOffset="50%">HHH</textPath>"""
                val ink = extent(draw(s, """$path<text font-size="${3 * s}" text-anchor="middle">$run</text>"""), vertical = false)
                val centre = (ink.first + ink.last + 1) / 2
                assertTrue(abs(centre - 12 * PIXELS_PER_UNIT) <= 2, "the text's middle is at column $centre at scale $s")
            }
        }

    @Test
    fun textOnAPathKeepsItsPositions() =
        runTest {
            assertScaled { s ->
                """<defs><path id="line" d="M0 ${8 * s} H${24 * s}"/></defs>""" +
                    """<text font-size="${3 * s}" text-anchor="middle"><textPath xlink:href="#line" startOffset="50%">Hello</textPath></text>"""
            }
        }

    @Test
    fun aSpaceOnAStraightPathAdvancesAsInStraightText() =
        runTest {
            awaitSkiaRuntime()
            val straight = draw(1, """<text x="2" y="8" font-size="3">i i</text>""")
            val path =
                draw(
                    1,
                    """<defs><path id="line" d="M2 8 H24"/></defs><text font-size="3"><textPath xlink:href="#line">i i</textPath></text>""",
                )
            assertSameExtent(straight, path, vertical = false, label = "straight vs path")
        }

    /** @covers SVG11.10.12.01, SVG11.10.9.1.03 */
    @Test
    fun underlineEndsAtTheEndAnchor() =
        runTest {
            awaitSkiaRuntime()
            for (s in listOf(1, 100)) {
                val pixels =
                    draw(
                        s,
                        """<text x="${12 * s}" y="${8 * s}" font-size="${3 * s}" text-anchor="end" text-decoration="underline">Hello</text>""",
                    )
                // No descenders: the solid row at or below the baseline is the underline.
                val underline =
                    (8 * PIXELS_PER_UNIT until pixels.height)
                        .map { y ->
                            (0 until pixels.width).filter { x -> pixels[x, y].alpha > 0.5f }
                        }.maxBy { it.size }
                assertTrue(underline.size > 2 * PIXELS_PER_UNIT, "missing underline at scale $s")
                assertTrue(abs(underline.last() + 1 - 12 * PIXELS_PER_UNIT) <= 2, "underline ends at ${underline.last() + 1} at scale $s")
            }
        }

    /** @covers SVG11.10.12.01 */
    @Test
    fun overlineTracksTheRunWidth() =
        runTest {
            assertScaled { s ->
                """<text x="${2 * s}" y="${8 * s}" font-size="${3 * s}" text-decoration="overline">Hello</text>"""
            }
        }

    /** The foot of an H lies on the baseline in every font. */
    @Test
    fun theBaselineLiesAtTheGivenY() =
        runTest {
            awaitSkiaRuntime()
            for (s in listOf(1, 100)) {
                for (size in listOf(1, 2, 3, 7, 12, 16)) {
                    assertFootAtBaseline(
                        draw(s, """<text x="${2 * s}" y="${20 * s}" font-size="${size * s}">H</text>"""),
                        "size $size at scale $s",
                    )
                }
            }
        }

    /** The path runs through the glyph's baseline. */
    @Test
    fun theBaselineOfTextOnAPathLiesOnThePath() =
        runTest {
            awaitSkiaRuntime()
            for (s in listOf(1, 100)) {
                val path = """<defs><path id="line" d="M0 ${20 * s} H${24 * s}"/></defs>"""
                val text = """<text font-size="${3 * s}"><textPath xlink:href="#line">H</textPath></text>"""
                assertFootAtBaseline(draw(s, path + text), "on a path at scale $s")
            }
        }

    /** @covers SVG11.10.9.2.01 */
    @Test
    fun namedBaselinesKeepTheirPositions() =
        runTest {
            val baselines = listOf("hanging", "mathematical", "central", "middle", "ideographic", "text-before-edge", "text-after-edge")
            for (baseline in baselines) {
                assertScaled(vertical = true) { s ->
                    """<text x="${2 * s}" y="${12 * s}" font-size="${3 * s}" dominant-baseline="$baseline">H</text>"""
                }
            }
        }

    @Test
    fun alignmentBaselinesKeepTheirPositions() =
        runTest {
            for (baseline in listOf("hanging", "mathematical", "central", "middle", "ideographic", "text-before-edge", "text-after-edge")) {
                assertScaled(vertical = true) { s ->
                    """<text x="${2 * s}" y="${12 * s}" font-size="${3 * s}" alignment-baseline="$baseline">H</text>"""
                }
            }
        }

    /** @covers SVG11.10.7.2.01 */
    @Test
    fun verticalLatinStaysCentredOnTheColumn() =
        runTest {
            assertScaled { s ->
                """<text x="${8 * s}" y="${2 * s}" font-size="${3 * s}" writing-mode="tb">H</text>"""
            }
        }

    /** @covers SVG11.10.12.01 */
    @Test
    fun overlineKeepsItsHeight() =
        runTest {
            // Large enough that the line is thicker than its smallest thickness, one user unit.
            assertScaled(vertical = true) { s ->
                """<text x="${2 * s}" y="${23 * s}" font-size="${14 * s}" text-decoration="overline">H</text>"""
            }
        }

    /** Its line is so high that the ascent is not a number. */
    @Test
    fun aFontSizeNearTheLargestFloatDoesNotStopTheDrawing() =
        runTest {
            awaitSkiaRuntime()
            val pixels = draw(1, """<text x="2" y="8" font-size="3.4e38">H</text><rect x="2" y="2" width="4" height="4"/>""")
            assertTrue(pixels[4 * PIXELS_PER_UNIT, 4 * PIXELS_PER_UNIT].alpha > 0.5f, "the shape after the text is drawn")
        }

    private fun assertFootAtBaseline(
        pixels: PixelMap,
        label: String,
    ) {
        val foot = extent(pixels, vertical = true).last + 1
        assertTrue(abs(foot - 20 * PIXELS_PER_UNIT) <= 2, "$label: the glyph ends at row $foot instead of ${20 * PIXELS_PER_UNIT}")
    }

    private suspend fun assertScaled(
        vertical: Boolean = false,
        content: (Int) -> String,
    ) {
        awaitSkiaRuntime()
        assertSameExtent(draw(1, content(1)), draw(100, content(100)), vertical, "${content(1)} at 1× and 100×")
    }

    private fun assertSameExtent(
        first: PixelMap,
        second: PixelMap,
        vertical: Boolean,
        label: String,
    ) {
        val small = extent(first, vertical)
        val large = extent(second, vertical)
        assertTrue(
            abs(small.first - large.first) <= 2 && abs(small.last - large.last) <= 2,
            "$label: ink spans $small and $large",
        )
    }

    private suspend fun draw(
        scale: Int,
        content: String,
    ): PixelMap {
        val side = 24 * scale
        val svg =
            """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 $side $side">$content</svg>"""
        val prepared = VektorRasterizer.prepareSvgUnloaded(VektorParser.parse(svg).doc)
        val factor = PIXELS_PER_UNIT.toFloat() / scale
        val bitmap = ImageBitmap(24 * PIXELS_PER_UNIT, 24 * PIXELS_PER_UNIT)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(bitmap.width.toFloat(), bitmap.height.toFloat())) {
            prepared.draw(this, Affine.scale(factor, factor), textMeasurer = testTextMeasurer())
        }
        return bitmap.toPixelMap()
    }

    private fun extent(
        pixels: PixelMap,
        vertical: Boolean,
    ): IntRange {
        val ink =
            (0 until pixels.width).filter { i ->
                (0 until pixels.height).any { j ->
                    val pixel =
                        if (vertical) {
                            pixels[j, i]
                        } else {
                            pixels[i, j]
                        }
                    pixel.alpha > 0.5f
                }
            }
        assertTrue(ink.isNotEmpty(), "expected visible text")
        return ink.first()..ink.last()
    }

    private companion object {
        const val PIXELS_PER_UNIT = 20
    }
}
