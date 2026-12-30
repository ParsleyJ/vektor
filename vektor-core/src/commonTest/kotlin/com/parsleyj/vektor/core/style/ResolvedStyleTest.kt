package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.ResolvedStyle
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.internal.domain.SvgInitialValues
import com.parsleyj.vektor.core.style.internal.domain.resolved
import com.parsleyj.vektor.set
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
        assertEquals(SvgInitialValues.FILL, Style().resolved().fill)
        assertEquals(Paint.None, Style(fill = Paint.None).resolved().fill)
    }

    @Test
    fun `stroke defaults to initial else underlying`() {
        val red = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f))
        assertEquals(SvgInitialValues.STROKE, Style().resolved().stroke)
        assertEquals(red, Style(stroke = red).resolved().stroke)
    }

    @Test
    fun `strokeWidth defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.STROKE_WIDTH, Style().resolved().strokeWidth)
        assertEquals(3.5f, Style(strokeWidth = 3.5f).resolved().strokeWidth)
    }

    @Test
    fun `strokeLineCap defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.STROKE_LINE_CAP, Style().resolved().strokeLineCap)
        assertEquals(StrokeLineCap.Round, Style(strokeLineCap = StrokeLineCap.Round).resolved().strokeLineCap)
    }

    @Test
    fun `strokeLineJoin defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.STROKE_LINE_JOIN, Style().resolved().strokeLineJoin)
        assertEquals(StrokeLineJoin.Bevel, Style(strokeLineJoin = StrokeLineJoin.Bevel).resolved().strokeLineJoin)
    }

    @Test
    fun `strokeMiterLimit defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.STROKE_MITER_LIMIT, Style().resolved().strokeMiterLimit)
        assertEquals(10f, Style(strokeMiterLimit = 10f).resolved().strokeMiterLimit)
    }

    @Test
    fun `strokeDashArray defaults to initial else underlying`() {
        val dashes = persistentListOf(2f, 3f)
        assertEquals(SvgInitialValues.STROKE_DASH_ARRAY, Style().resolved().strokeDashArray)
        assertEquals(dashes, Style(strokeDashArray = dashes).resolved().strokeDashArray)
    }

    @Test
    fun `strokeDashOffset defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.STROKE_DASH_OFFSET, Style().resolved().strokeDashOffset)
        assertEquals(5f, Style(strokeDashOffset = 5f).resolved().strokeDashOffset)
    }

    @Test
    fun `fillOpacity defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.FILL_OPACITY, Style().resolved().fillOpacity)
        assertEquals(0.4f, Style(fillOpacity = 0.4f).resolved().fillOpacity)
    }

    @Test
    fun `strokeOpacity defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.STROKE_OPACITY, Style().resolved().strokeOpacity)
        assertEquals(0.6f, Style(strokeOpacity = 0.6f).resolved().strokeOpacity)
    }

    @Test
    fun `opacity defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.OPACITY, Style().resolved().opacity)
        assertEquals(0.25f, Style(opacity = 0.25f).resolved().opacity)
    }

    @Test
    fun `fillRule defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.FILL_RULE, Style().resolved().fillRule)
        assertEquals(FillRule.EvenOdd, Style(fillRule = FillRule.EvenOdd).resolved().fillRule)
    }

    @Test
    fun `color defaults to initial else underlying`() {
        val red = Color.Resolved(1f, 0f, 0f, 1f)
        assertEquals(SvgInitialValues.COLOR, Style().resolved().color)
        assertEquals(red, Style(color = red).resolved().color)
    }

    @Test
    fun `clipRule defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.CLIP_RULE, Style().resolved().clipRule)
        assertEquals(FillRule.EvenOdd, Style(clipRule = FillRule.EvenOdd).resolved().clipRule)
    }

    @Test
    fun `fontSize defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.FONT_SIZE, Style().resolved().fontSize)
        assertEquals(24f, Style(fontSize = 24f).resolved().fontSize)
    }

    @Test
    fun `fontWeight defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.FONT_WEIGHT, Style().resolved().fontWeight)
        assertEquals(700, Style(fontWeight = 700).resolved().fontWeight)
    }

    @Test
    fun `fontStyle defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.FONT_STYLE, Style().resolved().fontStyle)
        assertEquals(FontStyle.ITALIC, Style(fontStyle = FontStyle.ITALIC).resolved().fontStyle)
    }

    @Test
    fun `textAnchor defaults to initial else underlying`() {
        assertEquals(SvgInitialValues.TEXT_ANCHOR, Style().resolved().textAnchor)
        assertEquals(TextAnchor.MIDDLE, Style(textAnchor = TextAnchor.MIDDLE).resolved().textAnchor)
    }

    @Test
    fun `fontFamily passes through and stays null by design`() {
        assertEquals(null, Style().resolved().fontFamily)
        assertEquals("serif", Style(fontFamily = "serif").resolved().fontFamily)
    }

    @Test
    fun `clipPath passes through and stays null by design`() {
        assertEquals(null, Style().resolved().clipPath)
        assertEquals(ClipPathValue.Ref("c"), Style(clipPath = ClipPathValue.Ref("c")).resolved().clipPath)
    }
}
