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
                pixel = Point(x = 100f, y = 150f),
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvas = Size(width = 200f, height = 200f),
                contentScale = ContentScale.Fit,
                alignment = Alignment.Center,
            )
        assertPoint(expectedX = 50f, expectedY = 50f, actual = point, label = "Fit+Center")
    }

    // Fit with TopStart has no letterbox offset (offset (0, 0)), so the same pixel maps lower.
    // Forward: doc (50, 25) -> pixel (100, 50). Inverse of (100, 50) is (50, 25).
    @Test
    fun `Fit with TopStart has no letterbox offset`() {
        val point =
            pointerAt(
                pixel = Point(x = 100f, y = 50f),
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvas = Size(width = 200f, height = 200f),
                contentScale = ContentScale.Fit,
                alignment = Alignment.TopStart,
            )
        assertPoint(expectedX = 50f, expectedY = 25f, actual = point, label = "Fit+TopStart")
    }

    // Crop: sf = max(2, 4) = 4 on both axes; scaled 400x200, Center offset (-100, 0).
    // Forward: doc (50, 25) -> pixel (100, 100). Inverse of (100, 100) is (50, 25).
    @Test
    fun `Crop with Center inverts the uniform scale and the negative crop offset`() {
        val point =
            pointerAt(
                pixel = Point(x = 100f, y = 100f),
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvas = Size(width = 200f, height = 200f),
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
            )
        assertPoint(expectedX = 50f, expectedY = 25f, actual = point, label = "Crop+Center")
    }

    // FillBounds: sf = (2, 4) non-uniform; scaled 200x200, offset (0, 0).
    // Forward: doc (50, 25) -> pixel (100, 100). Inverse of (100, 100) is (50, 25).
    @Test
    fun `FillBounds inverts each axis with its own scale`() {
        val point =
            pointerAt(
                pixel = Point(x = 100f, y = 100f),
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvas = Size(width = 200f, height = 200f),
                contentScale = ContentScale.FillBounds,
                alignment = Alignment.Center,
            )
        assertPoint(expectedX = 50f, expectedY = 25f, actual = point, label = "FillBounds")
    }

    // None: sf = (1, 1); scaled 100x50, Center offset (50, 75).
    // Forward: doc (10, 5) -> pixel (60, 80). Inverse of (60, 80) is (10, 5).
    @Test
    fun `None with Center inverts the identity scale and the centered offset`() {
        val point =
            pointerAt(
                pixel = Point(x = 60f, y = 80f),
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvas = Size(width = 200f, height = 200f),
                contentScale = ContentScale.None,
                alignment = Alignment.Center,
            )
        assertPoint(expectedX = 10f, expectedY = 5f, actual = point, label = "None+Center")
    }

    // The viewBox origin is subtracted in the forward fit, so it must be added back on the inverse.
    // Fit, Center: sf = 2, scaled 200x100, offset (0, 50). Forward: doc (60, 30) -> pixel (0 + 2*(60-20), 50 + 2*(30-20)) = (80, 70).
    @Test
    fun `a non-zero viewBox origin is restored on the inverse`() {
        val point =
            pointerAt(
                pixel = Point(x = 80f, y = 70f),
                viewBox = Rect(x = 20f, y = 20f, width = 100f, height = 50f),
                canvas = Size(width = 200f, height = 200f),
                contentScale = ContentScale.Fit,
                alignment = Alignment.Center,
            )
        assertPoint(expectedX = 60f, expectedY = 30f, actual = point, label = "viewBox origin")
    }

    // Null viewBox: the fit is the identity, so the pixel is already the document point.
    @Test
    fun `a null viewBox leaves the pixel unchanged`() {
        val point =
            pointerAt(
                pixel = Point(x = 12f, y = 34f),
                viewBox = null,
                canvas = Size(width = 200f, height = 200f),
                contentScale = ContentScale.Fit,
                alignment = Alignment.Center,
            )
        assertPoint(expectedX = 12f, expectedY = 34f, actual = point, label = "null viewBox")
    }

    // Fit: sf = min(3, 2) = 2; scaled 200x100 inside a 300x100 canvas, so the horizontal offset is 0 for LTR
    // and 100 for RTL (Start means the right edge in RTL).
    // Forward LTR: doc (50, 25) -> pixel (100, 50). Inverse of (100, 50) is (50, 25).
    // Forward RTL: doc (0, 25) -> pixel (100, 50). Inverse of (100, 50) is (0, 25).
    @Test
    fun `LTR and RTL resolve a start alignment to opposite edges`() {
        val ltr =
            pointerAt(
                pixel = Point(x = 100f, y = 50f),
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvas = Size(width = 300f, height = 100f),
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                layoutDirection = LayoutDirection.Ltr,
            )
        val rtl =
            pointerAt(
                pixel = Point(x = 100f, y = 50f),
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvas = Size(width = 300f, height = 100f),
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                layoutDirection = LayoutDirection.Rtl,
            )
        assertPoint(expectedX = 50f, expectedY = 25f, actual = ltr, label = "LTR CenterStart")
        assertPoint(expectedX = 0f, expectedY = 25f, actual = rtl, label = "RTL CenterStart")
    }

    @Test
    fun `a document in very large units maps a pixel`() {
        val point =
            pointerAt(
                pixel = Point(x = 50f, y = 100f),
                viewBox = Rect(x = 0f, y = 0f, width = 8_000_000f, height = 8_000_000f),
                canvas = Size(width = 200f, height = 200f),
                contentScale = ContentScale.Fit,
                alignment = Alignment.Center,
            )
        assertPoint(
            expectedX = 2f,
            expectedY = 4f,
            actual = Point(x = point.x / 1_000_000f, y = point.y / 1_000_000f),
            label = "8,000 km in 200 pixels",
        )
    }

    // A zero scale has no inverse. The mapping must return null, not throw.
    @Test
    fun `a zero-scale fit maps no pixel`() {
        val zeroScale = Affine(a = 0f, b = 0f, c = 0f, d = 0f, e = 0f, f = 0f)
        assertNull(actual = pointerToDocument(pixel = Point(x = 1f, y = 1f), fit = zeroScale))
    }

    // A NaN component makes the determinant non-finite, so the mapping must also return null.
    @Test
    fun `a non-finite fit maps no pixel`() {
        val nanFit = Affine(a = Float.NaN, b = 0f, c = 0f, d = 1f, e = 0f, f = 0f)
        assertNull(actual = pointerToDocument(pixel = Point(x = 1f, y = 1f), fit = nanFit))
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
        ).let(block = ::assertNotNull)

    private fun assertPoint(
        expectedX: Float,
        expectedY: Float,
        actual: Point,
        label: String,
    ) {
        if (abs(x = actual.x - expectedX) > epsilon || abs(x = actual.y - expectedY) > epsilon) {
            fail(message = "$label: expected ($expectedX, $expectedY) but was (${actual.x}, ${actual.y})")
        }
    }
}
