package com.parsleyj.vektor.compose

import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** [documentToCanvas] maps document points to canvas pixels and back, matching pointer dispatch. */
class DocumentToCanvasTest {
    @Test
    fun a_document_point_round_trips_through_an_offset_viewBox_and_a_letterboxed_canvas() {
        val fit = documentToCanvas(Rect(-50f, 20f, 100f, 50f), Size(300f, 400f), ContentScale.Fit, Alignment.BottomEnd)
        val point = Point(12.5f, 33f)
        val pixel = fit.apply(point)
        assertNear(point, fit.inverse().apply(pixel))
        // scale 3, scaled height 150 aligned to the bottom of 400: y offset 250.
        assertNear(Point((12.5f + 50f) * 3f, 250f + (33f - 20f) * 3f), pixel)
    }

    @Test
    fun the_inverse_agrees_with_pointer_dispatch() {
        val fit = documentToCanvas(Rect(0f, 0f, 200f, 100f), Size(320f, 480f))
        val pixel = Point(40f, 300f)
        assertNear(pointerToDocument(pixel, fit) ?: Point(Float.NaN, Float.NaN), fit.inverse().apply(pixel))
    }

    private fun assertNear(
        expected: Point,
        actual: Point,
    ) {
        assertTrue(abs(expected.x - actual.x) < 1e-3f && abs(expected.y - actual.y) < 1e-3f, "expected $expected but was $actual")
    }
}
