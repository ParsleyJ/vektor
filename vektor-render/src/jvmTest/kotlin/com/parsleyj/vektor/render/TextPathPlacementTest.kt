package com.parsleyj.vektor.render

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.ResolvedTextStyle
import com.parsleyj.vektor.core.projection.TextPathPlacement
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.render.headless.RenderTestSupport
import com.parsleyj.vektor.render.internal.outbound.LineMeasurer
import com.parsleyj.vektor.render.internal.outbound.placeGlyphsOnPath
import com.parsleyj.vektor.render.internal.outbound.platformTextMeasurer
import com.parsleyj.vektor.render.internal.outbound.toComposeTextStyle
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Pins the `startOffset` physical-unit resolution in [placeGlyphsOnPath].
 *
 * The resvg-suite fixture oracle cannot distinguish a 5 user-unit offset
 * from a 5mm (~18.9 px) offset at SSIM resolution, so these unit tests
 * are the only witness that the `Length.resolve` path is taken for
 * physical units.
 */
class TextPathPlacementTest {
    private val black = Color.Resolved(0f, 0f, 0f, 1f)

    /** A horizontal line `M0,0 L100,0` — total arc-length == 100 user units. */
    private val horizontalPath100 =
        PathData(
            persistentListOf(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(100f, 0f),
            ),
        )

    @Test
    fun `spaced glyph reuses its unspaced layout`() {
        val resolver =
            platformTextMeasurer()
                .let(::assertNotNull)
                .measure("resolver")
                .layoutInput.fontFamilyResolver
        val textMeasurer = TextMeasurer(resolver, Density(1f), LayoutDirection.Ltr, cacheSize = 1)
        val lines = LineMeasurer(textMeasurer)
        val plain = style(20f)
        val composeStyle = plain.toComposeTextStyle()
        lines.measure(AnnotatedString("prime"), composeStyle, plain.direction)
        val before = lines.measure(AnnotatedString("F"), composeStyle, plain.direction)
        val glyph =
            placeGlyphsOnPath(
                listOf(run("F", plain.copy(letterSpacing = 3f))),
                placement(Length(0f, LengthUnit.USER)),
                lines,
            ).single().single()
        assertSame(before.layout.multiParagraph, glyph.line.layout.multiParagraph)
    }

    @Test
    fun `spacing follows glyph rather than moving its midpoint`() {
        val spaced = style(20f).copy(letterSpacing = 200f)
        val normal = placeGlyphsOnPath(listOf(run("F", style(20f))), placement(Length(0f, LengthUnit.USER)), measurer()).single().single()
        val glyphs = placeGlyphsOnPath(listOf(run("F", spaced)), placement(Length(0f, LengthUnit.USER)), measurer()).single()
        assertTrue(glyphs.size == 1, "spacing must not move the first glyph off the path")
        assertClose(normal.point.x, glyphs.single().point.x, epsilon = 0.1f)
        val spacedPair = style(20f).copy(letterSpacing = 30f)
        val pair = placeGlyphsOnPath(listOf(run("FF", spacedPair)), placement(Length(0f, LengthUnit.USER)), measurer()).single()
        assertTrue(pair.size == 2)
        assertClose(pair[0].line.advance + 30f, pair[1].point.x - pair[0].point.x, epsilon = 0.1f)
        val before = placeGlyphsOnPath(listOf(run("F", spaced)), placement(Length(-100f, LengthUnit.USER)), measurer()).single()
        assertTrue(before.isEmpty(), "a glyph whose own midpoint is before the path is dropped")
    }

    @Test
    fun `startOffset in MM resolves to physical pixels not raw user units`() {
        // 5mm × (96 dpi / 25.4 mm per inch) ≈ 18.898 user units
        val expectedOffset = 5f * (96f / 25.4f)
        val glyphs =
            placeGlyphsOnPath(
                runs = listOf(run("A")),
                placement = placement(Length(5f, LengthUnit.MM)),
                measurer = measurer(),
            ).single()
        assertTrue(glyphs.isNotEmpty(), "at least one glyph placed on the 100-unit path")
        val firstX = glyphs.first().point.x
        // The glyph starts at rawOffset + half its advance width; the offset
        // must be near expectedOffset, not near 5 (the raw value the bug returned).
        assertTrue(
            firstX >= expectedOffset - 1f,
            "first glyph x=$firstX should be >= rawOffset(≈$expectedOffset)-1; bug would give ~5",
        )
        assertTrue(
            firstX < 30f,
            "first glyph x=$firstX sanity ceiling: should not be far past the offset",
        )
    }

    /** @covers SVG11.10.13.2.02 */
    @Test
    fun `startOffset in USER units is unchanged`() {
        val offsetValue = 20f
        val glyphs =
            placeGlyphsOnPath(
                runs = listOf(run("A")),
                placement = placement(Length(offsetValue, LengthUnit.USER)),
                measurer = measurer(),
            ).single()
        assertTrue(glyphs.isNotEmpty(), "at least one glyph placed")
        val firstX = glyphs.first().point.x
        // USER units pass through resolve unchanged; glyph mid ≈ 20 + advance/2
        assertClose(offsetValue, firstX, epsilon = 20f, message = "USER offset is near $offsetValue")
        assertTrue(
            firstX >= offsetValue - 1f,
            "first glyph x=$firstX must be at or past the raw offset=$offsetValue",
        )
    }

    /** @covers SVG11.10.13.2.01 */
    @Test
    fun `startOffset as PERCENT of path length is correct`() {
        // 10% of total=100 → offset = 10 user units
        val glyphs =
            placeGlyphsOnPath(
                runs = listOf(run("A")),
                placement = placement(Length(10f, LengthUnit.PERCENT)),
                measurer = measurer(),
            ).single()
        assertTrue(glyphs.isNotEmpty(), "at least one glyph placed")
        val firstX = glyphs.first().point.x
        // Glyph mid ≈ 10 + advance/2; expect first glyph to start near x=10
        assertTrue(firstX >= 9f, "first glyph x=$firstX should be >= 9 (10% of 100=10, minus tolerance)")
        assertTrue(firstX < 40f, "first glyph x=$firstX sanity ceiling for 10% offset")
    }

    @Test
    fun `zero-length path returns empty list without NaN`() {
        val zeroPath =
            PathData(
                persistentListOf(
                    PathCommand.MoveTo(0f, 0f),
                ),
            )
        val glyphs =
            placeGlyphsOnPath(
                runs = listOf(run("A")),
                placement =
                    TextPathPlacement(
                        path = zeroPath,
                        pathTransform = Affine.identity(),
                        startOffset = Length(0f, LengthUnit.USER),
                    ),
                measurer = measurer(),
            ).single()
        assertTrue(glyphs.isEmpty(), "zero-length path must produce no glyphs, got $glyphs")
    }

    @Test
    fun `extra rotation adds to the tangent on an arc`() {
        val arc =
            PathData(
                persistentListOf(
                    PathCommand.MoveTo(50f, 120f),
                    PathCommand.ArcTo(100f, 100f, 0f, largeArc = false, sweep = true, x = 250f, y = 120f),
                ),
            )
        val placement = TextPathPlacement(arc, Affine.identity(), Length(0f, LengthUnit.USER))
        val glyph = placeGlyphsOnPath(listOf(run("F", style(40f))), placement, measurer()).single().single()
        val half = glyph.line.advance / 2f
        val x = glyph.point.x - cos(glyph.angleRad) * half
        val y = glyph.point.y - sin(glyph.angleRad) * half
        val angle = glyph.angleRad * 180f / PI.toFloat() + 90f
        val expected = """<text font-size="40" x="$x" y="$y" rotate="$angle">F</text>"""
        val actual =
            """<defs><path id="p" d="M50 120 A100 100 0 0 1 250 120"/></defs><text font-size="40" rotate="90"><textPath href="#p">F</textPath></text>"""
        assertTrue(RenderTestSupport.differingPixels(expected, actual) < 10)
    }

    private fun style(fontSize: Float = 16f): ResolvedTextStyle =
        ResolvedTextStyle(
            fontFamily = null,
            fontSize = fontSize,
            fontWeight = 400,
            fontStyle = FontStyle.NORMAL,
            textAnchor = TextAnchor.START,
            fill = ResolvedPaint.Solid(black),
        )

    private fun run(
        content: String = "A",
        style: ResolvedTextStyle = style(),
    ): ResolvedTextRun =
        ResolvedTextRun(
            content = content,
            style = style,
        )

    private fun placement(startOffset: Length): TextPathPlacement =
        TextPathPlacement(
            path = horizontalPath100,
            pathTransform = Affine.identity(),
            startOffset = startOffset,
        )

    private fun assertClose(
        expected: Float,
        actual: Float,
        epsilon: Float = 1f,
        message: String = "",
    ) {
        assertTrue(
            abs(expected - actual) <= epsilon,
            "$message expected=$expected actual=$actual (epsilon=$epsilon)",
        )
    }

    private fun measurer() = LineMeasurer(platformTextMeasurer().let(::assertNotNull))
}
