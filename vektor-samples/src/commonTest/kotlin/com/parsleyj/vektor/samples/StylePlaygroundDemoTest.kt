package com.parsleyj.vektor.samples

import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.get
import kotlin.test.Test
import kotlin.test.assertEquals

private const val RECT_ID = "playgroundRect"
private const val TEST_DELTA = 0.001f

/** Unit tests for the style playground's document edits and node-identity readout. */
class StylePlaygroundDemoTest {
    @Test
    fun style_edit_rewrites_the_rect_and_keeps_the_untouched_circle_instance() {
        val before = buildPlaygroundDocument()
        val after = before.withStrokeWidth(8f)
        assertEquals(8f, after.get(RECT_ID, Attributes.Style).strokeWidth)
        assertEquals(1, after.sharedNodeCount(before))
    }

    @Test
    fun fill_and_stroke_swatches_replace_the_paint() {
        val after = buildPlaygroundDocument().withFill(color("#29a19c")).withStroke(color("#3b3bb3"))
        val style = after.get(RECT_ID, Attributes.Style)
        assertEquals(Paint.Solid(color("#29a19c")), style.fill)
        assertEquals(Paint.Solid(color("#3b3bb3")), style.stroke)
    }

    @Test
    fun opacity_and_corner_radius_are_written_to_the_rect() {
        val after = buildPlaygroundDocument().withOpacity(0.5f).withCornerRadius(12f)
        assertEquals(0.5f, after.get(RECT_ID, Attributes.Style).opacity ?: -1f, TEST_DELTA)
        assertEquals(12f, after.get(RECT_ID, SvgRect.Rx) ?: -1f, TEST_DELTA)
    }
}
