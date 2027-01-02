package com.parsleyj.vektor.compose

import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.compose.internal.domain.pointerToDocument
import com.parsleyj.vektor.compose.internal.inbound.composeContentFit
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [documentToCanvas] is the fit [Vektor] draws with: defaults, round trip, RTL, FillBounds and degenerate inputs. */
class DocumentToCanvasTest {
    @Test
    fun the_defaults_are_vektors_fit_center_ltr() {
        val viewBox = Rect(x = 10f, y = 5f, width = 200f, height = 100f)
        val size = Size(width = 320f, height = 480f)
        assertEquals(
            expected =
                composeContentFit(
                    viewBox = viewBox,
                    canvasSize = size,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.Center,
                    layoutDirection = LayoutDirection.Ltr,
                ),
            actual = documentToCanvas(viewBox = viewBox, canvasSize = size),
        )
    }

    @Test
    fun a_document_point_round_trips_through_an_offset_viewBox_and_a_letterboxed_canvas() {
        val fit =
            documentToCanvas(
                viewBox = Rect(x = -50f, y = 20f, width = 100f, height = 50f),
                canvasSize = Size(width = 300f, height = 400f),
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomEnd,
            )
        val point = Point(x = 12.5f, y = 33f)
        val pixel = fit.apply(p = point)
        assertNear(expected = point, actual = fit.inverse().apply(p = pixel))
        // scale 3, scaled height 150 aligned to the bottom of 400: y offset 250.
        assertNear(expected = Point(x = (12.5f + 50f) * 3f, y = 250f + (33f - 20f) * 3f), actual = pixel)
    }

    @Test
    fun a_null_viewBox_is_the_identity() {
        assertEquals(
            expected = Affine.identity(),
            actual = documentToCanvas(viewBox = null, canvasSize = Size(width = 300f, height = 400f)),
        )
    }

    @Test
    fun start_alignment_resolves_to_the_right_edge_in_rtl() {
        // 100 x 100 fitted into 300 x 100: scale 1, 200 px of slack. Start is x = 200 in RTL.
        val fit =
            documentToCanvas(
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                canvasSize = Size(width = 300f, height = 100f),
                alignment = Alignment.TopStart,
                layoutDirection = LayoutDirection.Rtl,
            )
        assertNear(expected = Point(x = 200f, y = 0f), actual = fit.apply(p = Point(x = 0f, y = 0f)))
    }

    @Test
    fun fill_bounds_scales_each_axis_separately() {
        val fit =
            documentToCanvas(
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvasSize = Size(width = 200f, height = 200f),
                contentScale = ContentScale.FillBounds,
            )
        assertNear(expected = Point(x = 200f, y = 200f), actual = fit.apply(p = Point(x = 100f, y = 50f)))
    }

    @Test
    fun a_zero_sized_canvas_gives_a_singular_fit_that_pointer_mapping_rejects() {
        val fit = documentToCanvas(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f), canvasSize = Size.Zero)
        assertNull(actual = pointerToDocument(pixel = Point(x = 0f, y = 0f), fit = fit))
    }

    private fun assertNear(
        expected: Point,
        actual: Point,
    ) {
        assertTrue(
            actual = abs(x = expected.x - actual.x) < 1e-3f && abs(x = expected.y - actual.y) < 1e-3f,
            message = "expected $expected but was $actual",
        )
    }
}
