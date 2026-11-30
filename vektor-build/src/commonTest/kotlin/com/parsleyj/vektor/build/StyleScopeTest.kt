package com.parsleyj.vektor.build

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.VectorEffect
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val red = Color.Resolved(1f, 0f, 0f, 1f)
private val blue = Color.Resolved(0f, 0f, 1f, 1f)

class StyleScopeTest {
    @Test
    fun `empty style block equals a default Style`() {
        assertEquals(Style(), style {})
    }

    @Test
    fun `fill accepts a Paint directly`() {
        assertEquals(Paint.Solid(red), style { fill(Paint.Solid(red)) }.fill)
    }

    @Test
    fun `fill auto-wraps a Color into Paint Solid`() {
        assertEquals(Paint.Solid(red), style { fill(red) }.fill)
    }

    @Test
    fun `stroke accepts Paint None`() {
        assertEquals(Paint.None, style { stroke(Paint.None) }.stroke)
    }

    @Test
    fun `stroke auto-wraps a Color into Paint Solid`() {
        assertEquals(Paint.Solid(blue), style { stroke(blue) }.stroke)
    }

    @Test
    fun `strokeWidth sets its field`() {
        assertEquals(2f, style { strokeWidth(2f) }.strokeWidth)
    }

    @Test
    fun `strokeLineCap sets its field`() {
        assertEquals(StrokeLineCap.Round, style { strokeLineCap(StrokeLineCap.Round) }.strokeLineCap)
    }

    @Test
    fun `strokeLineJoin sets its field`() {
        assertEquals(StrokeLineJoin.Bevel, style { strokeLineJoin(StrokeLineJoin.Bevel) }.strokeLineJoin)
    }

    @Test
    fun `strokeMiterLimit sets its field`() {
        assertEquals(8f, style { strokeMiterLimit(8f) }.strokeMiterLimit)
    }

    @Test
    fun `strokeDashArray collects its vararg into an immutable list`() {
        assertEquals(persistentListOf(4f, 2f), style { strokeDashArray(4f, 2f) }.strokeDashArray)
    }

    @Test
    fun `strokeDashOffset sets its field`() {
        assertEquals(3f, style { strokeDashOffset(3f) }.strokeDashOffset)
    }

    @Test
    fun `fillOpacity sets its field`() {
        assertEquals(0.5f, style { fillOpacity(0.5f) }.fillOpacity)
    }

    @Test
    fun `strokeOpacity sets its field`() {
        assertEquals(0.25f, style { strokeOpacity(0.25f) }.strokeOpacity)
    }

    @Test
    fun `opacity sets its field`() {
        assertEquals(0.75f, style { opacity(0.75f) }.opacity)
    }

    @Test
    fun `fillRule sets its field`() {
        assertEquals(FillRule.EvenOdd, style { fillRule(FillRule.EvenOdd) }.fillRule)
    }

    @Test
    fun `color sets its field`() {
        assertEquals(blue, style { color(blue) }.color)
    }

    @Test
    fun `clipPath sets its field`() {
        assertEquals(ClipPathValue.Ref("clip1"), style { clipPath("clip1") }.clipPath)
    }

    @Test
    fun `clipRule sets its field`() {
        assertEquals(FillRule.EvenOdd, style { clipRule(FillRule.EvenOdd) }.clipRule)
    }

    @Test
    fun `filter sets its field`() {
        assertEquals(FilterValue.Ref("blur1"), style { filter("blur1") }.filter)
    }

    @Test
    fun `fontFamily sets its field`() {
        assertEquals("serif", style { fontFamily("serif") }.fontFamily)
    }

    @Test
    fun `fontSize sets its field`() {
        assertEquals(18f, style { fontSize(18f) }.fontSize)
    }

    @Test
    fun `fontWeight sets its field`() {
        assertEquals(700, style { fontWeight(700) }.fontWeight)
    }

    @Test
    fun `fontStyle sets its field`() {
        assertEquals(FontStyle.ITALIC, style { fontStyle(FontStyle.ITALIC) }.fontStyle)
    }

    @Test
    fun `textAnchor sets its field`() {
        assertEquals(TextAnchor.MIDDLE, style { textAnchor(TextAnchor.MIDDLE) }.textAnchor)
    }

    // AC6 (presentation-property descriptor table): paintOrder and vectorEffect
    // gain DSL setters.
    @Test
    fun `paintOrder collects its vararg into an immutable list`() {
        assertEquals(
            persistentListOf(PaintOrderSlot.MARKERS, PaintOrderSlot.FILL, PaintOrderSlot.STROKE),
            style { paintOrder(PaintOrderSlot.MARKERS, PaintOrderSlot.FILL, PaintOrderSlot.STROKE) }.paintOrder,
        )
    }

    @Test
    fun `vectorEffect sets its field`() {
        assertEquals(VectorEffect.NonScalingStroke, style { vectorEffect(VectorEffect.NonScalingStroke) }.vectorEffect)
    }

    @Test
    fun `composition sets every named field and leaves the rest null`() {
        val s =
            style {
                fill(red)
                strokeWidth(2f)
                strokeLineCap(StrokeLineCap.Round)
            }
        assertEquals(Paint.Solid(red), s.fill)
        assertEquals(2f, s.strokeWidth)
        assertEquals(StrokeLineCap.Round, s.strokeLineCap)
        assertNull(s.stroke)
        assertNull(s.fillRule)
        assertNull(s.fontFamily)
    }

    @Test
    fun `the last write to a field wins`() {
        assertEquals(
            Paint.Solid(blue),
            style {
                fill(red)
                fill(blue)
            }.fill,
        )
    }

    @Test
    fun `a style value block drops into an unchanged style parameter`() {
        val circle = Build.circle(0f, 0f, 5f, style = style { fill(red) })
        assertEquals(Paint.Solid(red), circle.style.fill)
    }
}
