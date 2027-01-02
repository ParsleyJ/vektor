package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.FontData
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.rasterFontResolverOf
import com.parsleyj.vektor.raster.headless.RenderTestSupport
import com.parsleyj.vektor.raster.suite.resvgRasterFontResolver
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Typeface
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Text in Noto Sans whose letters that font lacks, so a font of the system supplies them. The
 * expected place of the ink comes from the font that has the letter, not from the renderer. A
 * letter that no font of the machine has makes its test show up as skipped.
 */
class FallbackFontTextTest {
    @Test
    fun `a letter of the requested font stands on its baseline`() {
        assertInkAtBaseline("H")
    }

    @Test
    fun `a Hangul syllable of another font stands on its baseline`() {
        assertInkAtBaseline("한")
    }

    @Test
    fun `a sum sign of another font stands on its baseline`() {
        assertInkAtBaseline("∑")
    }

    @Test
    fun `a Hebrew letter of another font stands on its baseline`() {
        assertInkAtBaseline("ש")
    }

    @Test
    fun `two spans in different fonts stand on one baseline`() {
        assertInkAtBaseline("H", "ש")
    }

    @Test
    fun `the height of the requested font does not move a letter of another font`() {
        assertInkAtBaseline("ש", fonts = notoSansWithLineHeight(ascent = 3f, lineGap = 0f))
    }

    @Test
    fun `the line gap of the requested font does not move its letters`() {
        assertInkAtBaseline("H", fonts = notoSansWithLineHeight(ascent = 1f, lineGap = 0.5f))
    }

    @Test
    fun `the line gap of the requested font does not move a letter of another font`() {
        assertInkAtBaseline("ש", fonts = notoSansWithLineHeight(ascent = 1f, lineGap = 0.5f))
    }

    @Test
    fun `the line gap of the requested font does not move a turned letter off its column`() {
        val turned = """<text x="1" y="0.5" font-size="1" font-family="Noto Sans" writing-mode="tb">H</text>"""
        assertSpan(
            expected =
                inkOf(
                    text = turned,
                    size = 1f,
                    fonts = notoSansWithLineHeight(ascent = 1f, lineGap = 0f),
                ).columns,
            actual =
                inkOf(
                    text = turned,
                    size = 1f,
                    fonts = notoSansWithLineHeight(ascent = 1f, lineGap = 0.5f),
                ).columns,
        )
    }

    @Test
    fun `letter spacing does not move an upright letter off its column`() {
        val misplaced = mutableListOf<String>()
        for (font in listOf("Noto Sans", "Mplus 1p")) {
            val upright = """x="1" y="0.5" font-size="1" font-family="$font" writing-mode="tb""""
            for (letter in listOf("半", "한", "、", "ー")) {
                val expected =
                    inkOf(
                        text = "<text $upright>$letter</text>",
                        size = 1f,
                        fonts = resvgRasterFontResolver,
                    ).columns
                for (spacing in listOf(0.4f, 2f)) {
                    val spaced = """<text $upright letter-spacing="$spacing">$letter</text>"""
                    val actual = inkOf(text = spaced, size = 1f, fonts = resvgRasterFontResolver).columns
                    if (!matches(expected = expected, actual = actual)) {
                        misplaced += "$font $letter $spacing: $actual instead of $expected"
                    }
                }
            }
        }
        assertTrue(actual = misplaced.isEmpty(), message = "ink in the wrong columns: $misplaced")
    }

    private fun assertInkAtBaseline(
        vararg letters: String,
        fonts: RasterFontResolver = resvgRasterFontResolver,
    ) {
        val bounds = letters.map(transform = ::inkInItsOwnFont)
        val top = BASELINE_ROW + bounds.minOf { it.top }.roundToInt()
        val bottom = BASELINE_ROW + bounds.maxOf { it.bottom }.roundToInt()
        val misplaced =
            listOf(0.2f, 1f, 16f, 200f)
                .associateWith { size ->
                    val spans = letters.joinToString(separator = "") { "<tspan>$it</tspan>" }
                    val position = """x="${size / 4}" y="${size * 1.5f}" font-size="$size""""
                    inkOf(
                        text = """<text $position font-family="Noto Sans">$spans</text>""",
                        size = size,
                        fonts = fonts,
                    ).rows
                }.filterValues { rows -> !matches(expected = top..bottom, actual = rows) }
        assertTrue(
            actual = misplaced.isEmpty(),
            message = "expected the ink of ${letters.toList()} in rows $top..$bottom, but by font size: $misplaced",
        )
    }

    private fun assertSpan(
        expected: IntRange,
        actual: IntRange,
    ) {
        assertTrue(
            actual = matches(expected = expected, actual = actual),
            message = "expected the ink in $expected, but it is in $actual",
        )
    }

    private fun matches(
        expected: IntRange,
        actual: IntRange,
    ): Boolean =
        abs(n = actual.first - expected.first) <= TOLERANCE && abs(n = actual.last - expected.last) <= TOLERANCE

    /** The ink of [letter] around a baseline at zero, in the font that supplies it. */
    private fun inkInItsOwnFont(letter: String): Rect {
        val codePoint = letter.codePointAt(index = 0)
        val requested = assertNotNull(actual = FontMgr.default.makeFromFile(path = NOTO_SANS), message = NOTO_SANS)
        val supplier: Typeface? =
            if (requested.getUTF32Glyph(unichar = codePoint) != MISSING_GLYPH) {
                requested
            } else {
                FontMgr.default.matchFamilyStyleCharacter(
                    familyName = null,
                    style = FontStyle.NORMAL,
                    bcp47 = null,
                    character = codePoint,
                )
            }
        assumeTrue("no font on this machine has $letter", supplier != null)
        val font = Font(typeface = supplier, size = PIXELS_PER_EM.toFloat())
        return font.getBounds(glyphs = font.getStringGlyphs(s = letter)).single()
    }

    /** Where the ink lies when [text] is drawn with one em of its font [size] on [PIXELS_PER_EM] pixels. */
    private fun inkOf(
        text: String,
        size: Float,
        fonts: RasterFontResolver,
    ): Ink {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${2 * size} ${2 * size}">$text</svg>"""
        val pixels =
            RenderTestSupport.rasterizeToPixels(
                doc = runBlocking { VektorParser.parse(xml = svg) }.doc,
                size = IntSize(width = 2 * PIXELS_PER_EM, height = 2 * PIXELS_PER_EM),
                background = Color.Transparent,
                fontResolver = fonts,
            )
        val columns = 0 until pixels.width
        val rows = 0 until pixels.height
        return Ink(
            columns = columns.filter { x -> rows.any { y -> pixels[x, y].alpha > 0.5f } }.span(),
            rows = rows.filter { y -> columns.any { x -> pixels[x, y].alpha > 0.5f } }.span(),
        )
    }

    private fun List<Int>.span(): IntRange =
        if (isEmpty()) {
            IntRange.EMPTY
        } else {
            first()..last()
        }

    /** Noto Sans with another line height, in ems; its letters stay the same. */
    private fun notoSansWithLineHeight(
        ascent: Float,
        lineGap: Float,
    ): RasterFontResolver {
        val font = File(NOTO_SANS).readBytes()
        val data: ByteBuffer = ByteBuffer.wrap(font)
        val ascentUnits = (ascent * NOTO_SANS_UNITS_PER_EM).toInt().toShort()
        val lineGapUnits = (lineGap * NOTO_SANS_UNITS_PER_EM).toInt().toShort()
        for (entry in 0 until data.getShort(TABLE_COUNT)) {
            val record = TABLE_RECORDS + entry * TABLE_RECORD_SIZE
            val table = data.getInt(record + TABLE_OFFSET)
            when (String(bytes = font, offset = record, length = TABLE_TAG_SIZE)) {
                "hhea" -> {
                    data.putShort(table + HHEA_ASCENDER, ascentUnits)
                    data.putShort(table + HHEA_LINE_GAP, lineGapUnits)
                }

                "OS/2" -> {
                    data.putShort(table + OS2_TYPO_ASCENDER, ascentUnits)
                    data.putShort(table + OS2_TYPO_LINE_GAP, lineGapUnits)
                    data.putShort(table + OS2_WIN_ASCENT, ascentUnits)
                }
            }
        }
        val face = FontData(identity = "Noto Sans, ascent $ascent, line gap $lineGap", data = font)
        return rasterFontResolverOf(families = mapOf(pair = "Noto Sans" to face))
    }

    /** The columns and the rows from the first to the last with ink. */
    private class Ink(
        val columns: IntRange,
        val rows: IntRange,
    )

    private companion object {
        const val PIXELS_PER_EM = 200
        const val BASELINE_ROW = 300
        const val TOLERANCE = 3
        const val MISSING_GLYPH: Short = 0
        const val NOTO_SANS = "test-resources/resvg-suite/fonts/NotoSans-Regular.ttf"
        const val NOTO_SANS_UNITS_PER_EM = 1000

        // Byte positions in a TrueType file.
        const val TABLE_COUNT = 4
        const val TABLE_RECORDS = 12
        const val TABLE_RECORD_SIZE = 16
        const val TABLE_TAG_SIZE = 4
        const val TABLE_OFFSET = 8
        const val HHEA_ASCENDER = 4
        const val HHEA_LINE_GAP = 8
        const val OS2_TYPO_ASCENDER = 68
        const val OS2_TYPO_LINE_GAP = 72
        const val OS2_WIN_ASCENT = 74
    }
}
