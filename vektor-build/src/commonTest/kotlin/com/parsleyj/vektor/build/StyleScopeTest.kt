package com.parsleyj.vektor.build

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.StrokeLineJoin
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.document.style.VectorEffect
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val red = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
private val blue = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)

class StyleScopeTest {
    @Test
    fun `empty style block equals a default Style`() {
        assertEquals(expected = Style(), actual = style {})
    }

    @Test
    fun `fill accepts a Paint directly`() {
        assertEquals(
            expected = Paint.Solid(color = red),
            actual = style { fill(paint = Paint.Solid(color = red)) }.fill,
        )
    }

    @Test
    fun `fill auto-wraps a Color into Paint Solid`() {
        assertEquals(expected = Paint.Solid(color = red), actual = style { fill(color = red) }.fill)
    }

    @Test
    fun `stroke accepts Paint None`() {
        assertEquals(expected = Paint.None, actual = style { stroke(paint = Paint.None) }.stroke)
    }

    @Test
    fun `stroke auto-wraps a Color into Paint Solid`() {
        assertEquals(expected = Paint.Solid(color = blue), actual = style { stroke(color = blue) }.stroke)
    }

    @Test
    fun `strokeWidth sets its field`() {
        assertEquals(expected = 2f, actual = style { strokeWidth(value = 2f) }.strokeWidth)
    }

    @Test
    fun `strokeLineCap sets its field`() {
        assertEquals(
            expected = StrokeLineCap.Round,
            actual =
                style {
                    strokeLineCap(value = StrokeLineCap.Round)
                }.strokeLineCap,
        )
    }

    @Test
    fun `strokeLineJoin sets its field`() {
        assertEquals(
            expected = StrokeLineJoin.Bevel,
            actual =
                style {
                    strokeLineJoin(value = StrokeLineJoin.Bevel)
                }.strokeLineJoin,
        )
    }

    @Test
    fun `strokeMiterLimit sets its field`() {
        assertEquals(expected = 8f, actual = style { strokeMiterLimit(value = 8f) }.strokeMiterLimit)
    }

    @Test
    fun `strokeDashArray collects its vararg into an immutable list`() {
        assertEquals(expected = persistentListOf(4f, 2f), actual = style { strokeDashArray(4f, 2f) }.strokeDashArray)
    }

    @Test
    fun `strokeDashOffset sets its field`() {
        assertEquals(expected = 3f, actual = style { strokeDashOffset(value = 3f) }.strokeDashOffset)
    }

    @Test
    fun `fillOpacity sets its field`() {
        assertEquals(expected = 0.5f, actual = style { fillOpacity(value = 0.5f) }.fillOpacity)
    }

    @Test
    fun `strokeOpacity sets its field`() {
        assertEquals(expected = 0.25f, actual = style { strokeOpacity(value = 0.25f) }.strokeOpacity)
    }

    @Test
    fun `opacity sets its field`() {
        assertEquals(expected = 0.75f, actual = style { opacity(value = 0.75f) }.opacity)
    }

    @Test
    fun `fillRule sets its field`() {
        assertEquals(expected = FillRule.EvenOdd, actual = style { fillRule(value = FillRule.EvenOdd) }.fillRule)
    }

    @Test
    fun `color sets its field`() {
        assertEquals(expected = blue, actual = style { color(value = blue) }.color)
    }

    @Test
    fun `clipPath sets its field`() {
        assertEquals(expected = ClipPathValue.Ref(id = "clip1"), actual = style { clipPath(value = "clip1") }.clipPath)
    }

    @Test
    fun `clipRule sets its field`() {
        assertEquals(expected = FillRule.EvenOdd, actual = style { clipRule(value = FillRule.EvenOdd) }.clipRule)
    }

    @Test
    fun `filter sets its field`() {
        assertEquals(expected = FilterValue.Ref(id = "blur1"), actual = style { filter(value = "blur1") }.filter)
    }

    @Test
    fun `fontFamily sets its field`() {
        assertEquals(expected = "serif", actual = style { fontFamily(value = "serif") }.fontFamily)
    }

    @Test
    fun `fontSize sets its field`() {
        assertEquals(expected = 18f, actual = style { fontSize(value = 18f) }.fontSize)
    }

    @Test
    fun `fontWeight sets its field`() {
        assertEquals(expected = 700, actual = style { fontWeight(value = 700) }.fontWeight)
    }

    @Test
    fun `fontStyle sets its field`() {
        assertEquals(expected = FontStyle.ITALIC, actual = style { fontStyle(value = FontStyle.ITALIC) }.fontStyle)
    }

    @Test
    fun `textAnchor sets its field`() {
        assertEquals(expected = TextAnchor.MIDDLE, actual = style { textAnchor(value = TextAnchor.MIDDLE) }.textAnchor)
    }

    // The presentation-property descriptor table: paintOrder and vectorEffect
    // gain DSL setters.
    @Test
    fun `paintOrder collects its vararg into an immutable list`() {
        assertEquals(
            expected = persistentListOf(PaintOrderSlot.MARKERS, PaintOrderSlot.FILL, PaintOrderSlot.STROKE),
            actual =
                style {
                    paintOrder(
                        PaintOrderSlot.MARKERS,
                        PaintOrderSlot.FILL,
                        PaintOrderSlot.STROKE,
                    )
                }.paintOrder,
        )
    }

    @Test
    fun `vectorEffect sets its field`() {
        assertEquals(
            expected = VectorEffect.NonScalingStroke,
            actual =
                style {
                    vectorEffect(value = VectorEffect.NonScalingStroke)
                }.vectorEffect,
        )
    }

    @Test
    fun `composition sets every named field and leaves the rest null`() {
        val s =
            style {
                fill(color = red)
                strokeWidth(value = 2f)
                strokeLineCap(value = StrokeLineCap.Round)
            }
        assertEquals(expected = Paint.Solid(color = red), actual = s.fill)
        assertEquals(expected = 2f, actual = s.strokeWidth)
        assertEquals(expected = StrokeLineCap.Round, actual = s.strokeLineCap)
        assertNull(actual = s.stroke)
        assertNull(actual = s.fillRule)
        assertNull(actual = s.fontFamily)
    }

    @Test
    fun `the last write to a field wins`() {
        assertEquals(
            expected = Paint.Solid(color = blue),
            actual =
                style {
                    fill(color = red)
                    fill(color = blue)
                }.fill,
        )
    }

    @Test
    fun `a style value block drops into an unchanged style parameter`() {
        val circle = Build.circle(cx = 0f, cy = 0f, r = 5f, style = style { fill(color = red) })
        assertEquals(expected = Paint.Solid(color = red), actual = circle.style.fill)
    }
}
