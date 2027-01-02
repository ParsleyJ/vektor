package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.StrokeLineJoin
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import com.parsleyj.vektor.document.style.internal.domain.resolved
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Specification for [ResolvedStyle].
 *
 * Every accessor carries a two-branch invariant: it returns the
 * [SvgInitialValues] default when the underlying [Style] field is `null`,
 * and the underlying value when it is set. Each "set" case uses a
 * non-default sentinel so an accessor that always returned the default
 * would still fail the set-branch assertion.
 *
 * The two nullable-by-design accessors ([ResolvedStyle.fontFamily],
 * [ResolvedStyle.clipPath]) pass through unchanged: `null` stays `null`.
 *
 * In-package so the `internal` [SvgInitialValues] and the `internal`
 * [Style.resolved] extension are reachable, matching the existing
 * `PaintTest`/`ResolvePaintTest` pattern.
 */
class ResolvedStyleTest {
    @Test
    fun `fill defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.FILL, actual = Style().resolved().fill)
        assertEquals(expected = Paint.None, actual = Style(fill = Paint.None).resolved().fill)
    }

    @Test
    fun `stroke defaults to initial else underlying`() {
        val red = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))
        assertEquals(expected = SvgInitialValues.STROKE, actual = Style().resolved().stroke)
        assertEquals(expected = red, actual = Style(stroke = red).resolved().stroke)
    }

    @Test
    fun `strokeWidth defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.STROKE_WIDTH, actual = Style().resolved().strokeWidth)
        assertEquals(expected = 3.5f, actual = Style(strokeWidth = 3.5f).resolved().strokeWidth)
    }

    @Test
    fun `strokeLineCap defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.STROKE_LINE_CAP, actual = Style().resolved().strokeLineCap)
        assertEquals(
            expected = StrokeLineCap.Round,
            actual = Style(strokeLineCap = StrokeLineCap.Round).resolved().strokeLineCap,
        )
    }

    @Test
    fun `strokeLineJoin defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.STROKE_LINE_JOIN, actual = Style().resolved().strokeLineJoin)
        assertEquals(
            expected = StrokeLineJoin.Bevel,
            actual = Style(strokeLineJoin = StrokeLineJoin.Bevel).resolved().strokeLineJoin,
        )
    }

    @Test
    fun `strokeMiterLimit defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.STROKE_MITER_LIMIT, actual = Style().resolved().strokeMiterLimit)
        assertEquals(expected = 10f, actual = Style(strokeMiterLimit = 10f).resolved().strokeMiterLimit)
    }

    @Test
    fun `strokeDashArray defaults to initial else underlying`() {
        val dashes = persistentListOf(2f, 3f)
        assertEquals(expected = SvgInitialValues.STROKE_DASH_ARRAY, actual = Style().resolved().strokeDashArray)
        assertEquals(expected = dashes, actual = Style(strokeDashArray = dashes).resolved().strokeDashArray)
    }

    @Test
    fun `strokeDashOffset defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.STROKE_DASH_OFFSET, actual = Style().resolved().strokeDashOffset)
        assertEquals(expected = 5f, actual = Style(strokeDashOffset = 5f).resolved().strokeDashOffset)
    }

    @Test
    fun `fillOpacity defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.FILL_OPACITY, actual = Style().resolved().fillOpacity)
        assertEquals(expected = 0.4f, actual = Style(fillOpacity = 0.4f).resolved().fillOpacity)
    }

    @Test
    fun `strokeOpacity defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.STROKE_OPACITY, actual = Style().resolved().strokeOpacity)
        assertEquals(expected = 0.6f, actual = Style(strokeOpacity = 0.6f).resolved().strokeOpacity)
    }

    @Test
    fun `opacity defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.OPACITY, actual = Style().resolved().opacity)
        assertEquals(expected = 0.25f, actual = Style(opacity = 0.25f).resolved().opacity)
    }

    @Test
    fun `fillRule defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.FILL_RULE, actual = Style().resolved().fillRule)
        assertEquals(expected = FillRule.EvenOdd, actual = Style(fillRule = FillRule.EvenOdd).resolved().fillRule)
    }

    @Test
    fun `color defaults to initial else underlying`() {
        val red = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
        assertEquals(expected = SvgInitialValues.COLOR, actual = Style().resolved().color)
        assertEquals(expected = red, actual = Style(color = red).resolved().color)
    }

    @Test
    fun `clipRule defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.CLIP_RULE, actual = Style().resolved().clipRule)
        assertEquals(expected = FillRule.EvenOdd, actual = Style(clipRule = FillRule.EvenOdd).resolved().clipRule)
    }

    @Test
    fun `fontSize defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.FONT_SIZE, actual = Style().resolved().fontSize)
        assertEquals(expected = 24f, actual = Style(fontSize = 24f).resolved().fontSize)
    }

    @Test
    fun `fontWeight defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.FONT_WEIGHT, actual = Style().resolved().fontWeight)
        assertEquals(expected = 700, actual = Style(fontWeight = 700).resolved().fontWeight)
    }

    @Test
    fun `fontStyle defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.FONT_STYLE, actual = Style().resolved().fontStyle)
        assertEquals(expected = FontStyle.ITALIC, actual = Style(fontStyle = FontStyle.ITALIC).resolved().fontStyle)
    }

    @Test
    fun `textAnchor defaults to initial else underlying`() {
        assertEquals(expected = SvgInitialValues.TEXT_ANCHOR, actual = Style().resolved().textAnchor)
        assertEquals(expected = TextAnchor.MIDDLE, actual = Style(textAnchor = TextAnchor.MIDDLE).resolved().textAnchor)
    }

    @Test
    fun `fontFamily passes through and stays null by design`() {
        assertEquals(expected = null, actual = Style().resolved().fontFamily)
        assertEquals(expected = "serif", actual = Style(fontFamily = "serif").resolved().fontFamily)
    }

    @Test
    fun `clipPath passes through and stays null by design`() {
        assertEquals(expected = null, actual = Style().resolved().clipPath)
        assertEquals(
            expected = ClipPathValue.Ref(id = "c"),
            actual = Style(clipPath = ClipPathValue.Ref(id = "c")).resolved().clipPath,
        )
    }
}
