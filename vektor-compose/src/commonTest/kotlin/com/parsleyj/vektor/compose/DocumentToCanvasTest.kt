package com.parsleyj.vektor.compose

import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.compose.internal.domain.pointerToDocument
import com.parsleyj.vektor.compose.internal.inbound.composeContentFit
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [documentToCanvas] is the fit [Vektor] draws with: defaults, round trip, RTL, FillBounds and degenerate inputs. */
class DocumentToCanvasTest {
    @Test
    fun the_defaults_are_vektors_fit_center_ltr() {
        val viewBox = Rect(10f, 5f, 200f, 100f)
        val size = Size(320f, 480f)
        assertEquals(
            composeContentFit(viewBox, size, ContentScale.Fit, Alignment.Center, LayoutDirection.Ltr),
            documentToCanvas(viewBox, size),
        )
    }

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
    fun a_null_viewBox_is_the_identity() {
        assertEquals(Affine.identity(), documentToCanvas(null, Size(300f, 400f)))
    }

    @Test
    fun start_alignment_resolves_to_the_right_edge_in_rtl() {
        // 100 x 100 fitted into 300 x 100: scale 1, 200 px of slack. Start is x = 200 in RTL.
        val fit =
            documentToCanvas(
                Rect(0f, 0f, 100f, 100f),
                Size(300f, 100f),
                alignment = Alignment.TopStart,
                layoutDirection = LayoutDirection.Rtl,
            )
        assertNear(Point(200f, 0f), fit.apply(Point(0f, 0f)))
    }

    @Test
    fun fill_bounds_scales_each_axis_separately() {
        val fit = documentToCanvas(Rect(0f, 0f, 100f, 50f), Size(200f, 200f), ContentScale.FillBounds)
        assertNear(Point(200f, 200f), fit.apply(Point(100f, 50f)))
    }

    @Test
    fun a_zero_sized_canvas_gives_a_singular_fit_that_pointer_mapping_rejects() {
        val fit = documentToCanvas(Rect(0f, 0f, 100f, 100f), Size.Zero)
        assertNull(pointerToDocument(Point(0f, 0f), fit))
    }

    private fun assertNear(
        expected: Point,
        actual: Point,
    ) {
        assertTrue(abs(expected.x - actual.x) < 1e-3f && abs(expected.y - actual.y) < 1e-3f, "expected $expected but was $actual")
    }
}
