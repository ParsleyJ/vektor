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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.fail

/**
 * Pins [pointerToDocument] against [composeContentFit]: a pixel that the fit maps to a document point
 * must come back as that point. Each expectation is hand-derived from the fit; the fixture comments
 * give the forward mapping so a failing assertion is easy to check.
 */
class PointerToDocumentTest {
    private val epsilon = 1e-3f

    // Fixture: viewBox (0,0)-(100,50) on a 200x200 canvas.

    // Fit: sf = min(2, 4) = 2 on both axes; Center offset (0, 50).
    // Forward: doc (50, 50) -> pixel (100, 150). Inverse of (100, 150) is (50, 50).
    @Test
    fun `Fit with Center inverts the uniform scale and the vertical letterbox`() {
        val point =
            pointerAt(
                pixel = Point(100f, 150f),
                viewBox = Rect(0f, 0f, 100f, 50f),
                canvas = Size(200f, 200f),
                ContentScale.Fit,
                Alignment.Center,
            )
        assertPoint(50f, 50f, point, "Fit+Center")
    }

    // Fit with TopStart has no letterbox offset (offset (0, 0)), so the same pixel maps lower.
    // Forward: doc (50, 25) -> pixel (100, 50). Inverse of (100, 50) is (50, 25).
    @Test
    fun `Fit with TopStart has no letterbox offset`() {
        val point =
            pointerAt(
                pixel = Point(100f, 50f),
                viewBox = Rect(0f, 0f, 100f, 50f),
                canvas = Size(200f, 200f),
                ContentScale.Fit,
                Alignment.TopStart,
            )
        assertPoint(50f, 25f, point, "Fit+TopStart")
    }

    // Crop: sf = max(2, 4) = 4 on both axes; scaled 400x200, Center offset (-100, 0).
    // Forward: doc (50, 25) -> pixel (100, 100). Inverse of (100, 100) is (50, 25).
    @Test
    fun `Crop with Center inverts the uniform scale and the negative crop offset`() {
        val point =
            pointerAt(
                pixel = Point(100f, 100f),
                viewBox = Rect(0f, 0f, 100f, 50f),
                canvas = Size(200f, 200f),
                ContentScale.Crop,
                Alignment.Center,
            )
        assertPoint(50f, 25f, point, "Crop+Center")
    }

    // FillBounds: sf = (2, 4) non-uniform; scaled 200x200, offset (0, 0).
    // Forward: doc (50, 25) -> pixel (100, 100). Inverse of (100, 100) is (50, 25).
    @Test
    fun `FillBounds inverts each axis with its own scale`() {
        val point =
            pointerAt(
                pixel = Point(100f, 100f),
                viewBox = Rect(0f, 0f, 100f, 50f),
                canvas = Size(200f, 200f),
                ContentScale.FillBounds,
                Alignment.Center,
            )
        assertPoint(50f, 25f, point, "FillBounds")
    }

    // None: sf = (1, 1); scaled 100x50, Center offset (50, 75).
    // Forward: doc (10, 5) -> pixel (60, 80). Inverse of (60, 80) is (10, 5).
    @Test
    fun `None with Center inverts the identity scale and the centered offset`() {
        val point =
            pointerAt(
                pixel = Point(60f, 80f),
                viewBox = Rect(0f, 0f, 100f, 50f),
                canvas = Size(200f, 200f),
                ContentScale.None,
                Alignment.Center,
            )
        assertPoint(10f, 5f, point, "None+Center")
    }

    // The viewBox origin is subtracted in the forward fit, so it must be added back on the inverse.
    // Fit, Center: sf = 2, scaled 200x100, offset (0, 50). Forward: doc (60, 30) -> pixel (0 + 2*(60-20), 50 + 2*(30-20)) = (80, 70).
    @Test
    fun `a non-zero viewBox origin is restored on the inverse`() {
        val point =
            pointerAt(
                pixel = Point(80f, 70f),
                viewBox = Rect(20f, 20f, 100f, 50f),
                canvas = Size(200f, 200f),
                ContentScale.Fit,
                Alignment.Center,
            )
        assertPoint(60f, 30f, point, "viewBox origin")
    }

    // Null viewBox: the fit is the identity, so the pixel is already the document point.
    @Test
    fun `a null viewBox leaves the pixel unchanged`() {
        val point = pointerAt(pixel = Point(12f, 34f), viewBox = null, canvas = Size(200f, 200f), ContentScale.Fit, Alignment.Center)
        assertPoint(12f, 34f, point, "null viewBox")
    }

    // Fit: sf = min(3, 2) = 2; scaled 200x100 inside a 300x100 canvas, so the horizontal offset is 0 for LTR
    // and 100 for RTL (Start means the right edge in RTL).
    // Forward LTR: doc (50, 25) -> pixel (100, 50). Inverse of (100, 50) is (50, 25).
    // Forward RTL: doc (0, 25) -> pixel (100, 50). Inverse of (100, 50) is (0, 25).
    @Test
    fun `LTR and RTL resolve a start alignment to opposite edges`() {
        val ltr =
            pointerAt(
                Point(100f, 50f),
                Rect(0f, 0f, 100f, 50f),
                Size(300f, 100f),
                ContentScale.Fit,
                Alignment.CenterStart,
                LayoutDirection.Ltr,
            )
        val rtl =
            pointerAt(
                Point(100f, 50f),
                Rect(0f, 0f, 100f, 50f),
                Size(300f, 100f),
                ContentScale.Fit,
                Alignment.CenterStart,
                LayoutDirection.Rtl,
            )
        assertPoint(50f, 25f, ltr, "LTR CenterStart")
        assertPoint(0f, 25f, rtl, "RTL CenterStart")
    }

    @Test
    fun `a document in very large units maps a pixel`() {
        val point = pointerAt(Point(50f, 100f), Rect(0f, 0f, 8_000_000f, 8_000_000f), Size(200f, 200f), ContentScale.Fit, Alignment.Center)
        assertPoint(2f, 4f, Point(point.x / 1_000_000f, point.y / 1_000_000f), "8,000 km in 200 pixels")
    }

    // A zero scale has no inverse. The mapping must return null, not throw.
    @Test
    fun `a zero-scale fit maps no pixel`() {
        val zeroScale = Affine(a = 0f, b = 0f, c = 0f, d = 0f, e = 0f, f = 0f)
        assertNull(pointerToDocument(pixel = Point(1f, 1f), fit = zeroScale))
    }

    // A NaN component makes the determinant non-finite, so the mapping must also return null.
    @Test
    fun `a non-finite fit maps no pixel`() {
        val nanFit = Affine(a = Float.NaN, b = 0f, c = 0f, d = 1f, e = 0f, f = 0f)
        assertNull(pointerToDocument(pixel = Point(1f, 1f), fit = nanFit))
    }

    private fun pointerAt(
        pixel: Point,
        viewBox: Rect?,
        canvas: Size,
        contentScale: ContentScale,
        alignment: Alignment,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ): Point =
        pointerToDocument(
            pixel = pixel,
            fit =
                composeContentFit(
                    viewBox = viewBox,
                    canvasSize = canvas,
                    contentScale = contentScale,
                    alignment = alignment,
                    layoutDirection = layoutDirection,
                ),
        ).let(::assertNotNull)

    private fun assertPoint(
        expectedX: Float,
        expectedY: Float,
        actual: Point,
        label: String,
    ) {
        if (abs(actual.x - expectedX) > epsilon || abs(actual.y - expectedY) > epsilon) {
            fail("$label: expected ($expectedX, $expectedY) but was (${actual.x}, ${actual.y})")
        }
    }
}
