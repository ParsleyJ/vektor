package com.parsleyj.vektor.samples

import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.get
import kotlin.test.Test
import kotlin.test.assertEquals

private const val RECT_ID = "playgroundRect"
private const val TEST_DELTA = 0.001f

/** Unit tests for the style playground's document edits and node-identity readout. */
class StylePlaygroundDemoTest {
    @Test
    fun style_edit_rewrites_the_rect_and_keeps_the_untouched_circle_instance() {
        val before = buildPlaygroundDocument()
        val after = before.withStrokeWidth(width = 8f)
        assertEquals(expected = 8f, actual = after.get(svgId = RECT_ID, attr = Attributes.Style).strokeWidth)
        assertEquals(expected = 1, actual = after.sharedNodeCount(previous = before))
    }

    @Test
    fun fill_and_stroke_swatches_replace_the_paint() {
        val after =
            buildPlaygroundDocument()
                .withFill(
                    fill = color(css = "#29a19c"),
                ).withStroke(stroke = color(css = "#3b3bb3"))
        val style = after.get(svgId = RECT_ID, attr = Attributes.Style)
        assertEquals(expected = Paint.Solid(color = color(css = "#29a19c")), actual = style.fill)
        assertEquals(expected = Paint.Solid(color = color(css = "#3b3bb3")), actual = style.stroke)
    }

    @Test
    fun opacity_and_corner_radius_are_written_to_the_rect() {
        val after = buildPlaygroundDocument().withOpacity(opacity = 0.5f).withCornerRadius(radius = 12f)
        assertEquals(
            expected = 0.5f,
            actual = after.get(svgId = RECT_ID, attr = Attributes.Style).opacity ?: -1f,
            absoluteTolerance = TEST_DELTA,
        )
        assertEquals(
            expected = 12f,
            actual = after.get(svgId = RECT_ID, attr = SvgRect.Rx) ?: -1f,
            absoluteTolerance = TEST_DELTA,
        )
    }
}
