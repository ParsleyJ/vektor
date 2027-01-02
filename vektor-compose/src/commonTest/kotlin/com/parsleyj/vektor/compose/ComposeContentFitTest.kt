package com.parsleyj.vektor.compose

import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.compose.internal.inbound.composeContentFit
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.fail

/**
 * Pins [composeContentFit] against the observable contract in its KDoc:
 *
 *   fit = translate(offset.x, offset.y)
 *           * scale(sf.scaleX, sf.scaleY)
 *           * translate(-viewBox.x, -viewBox.y)
 *
 * where `sf` comes from [ContentScale.computeScaleFactor] and `offset`
 * from [Alignment.align] on the rounded scaled / canvas sizes.
 *
 * All numeric expectations are hand-derived and annotated inline so
 * a failing assertion message immediately reveals the discrepancy.
 *
 * Fixture A (most cases): viewBox = Rect(0,0,100,50), canvas = Size(200,200)
 *   scaleX = 200/100 = 2, scaleY = 200/50 = 4
 *
 * Fixture B (FillWidth ≠ Fit probe): viewBox = Rect(0,0,100,50),
 *   canvas = Size(300,100)
 *   scaleX = 300/100 = 3, scaleY = 100/50 = 2
 *   FillWidth → sf = (3,3); Fit → sf = min(3,2) = (2,2)
 *
 * Affine components for `translate(tx,ty) * scale(sx,sy) * translate(-vx,-vy)`:
 *   a=sx, b=0, c=0, d=sy, e=tx − vx*sx, f=ty − vy*sy
 */
class ComposeContentFitTest {
    // ---- private assertion helpers -----------------------------------------------

    private val epsilon = 1e-4f

    @Test
    fun `null viewBox returns identity affine`() {
        val fit =
            composeContentFit(
                viewBox = null,
                canvasSize = Size(width = 200f, height = 200f),
                contentScale = ContentScale.Fit,
                alignment = Alignment.Center,
                layoutDirection = LayoutDirection.Ltr,
            )
        assertAffine(a = 1f, b = 0f, c = 0f, d = 1f, e = 0f, f = 0f, actual = fit, label = "null viewBox")
    }

    // ContentScale.Fit: sf = min(2, 4) = (2, 2)
    // Center.align(IntSize(200,100), IntSize(200,200), LTR) = IntOffset(0, 50)
    // e = 0 - 0*2 = 0; f = 50 - 0*2 = 50
    @Test
    fun `Fit and Center scales uniformly to the smaller axis and centers vertically`() {
        val fit =
            composeContentFit(
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvasSize = Size(width = 200f, height = 200f),
                contentScale = ContentScale.Fit,
                alignment = Alignment.Center,
                layoutDirection = LayoutDirection.Ltr,
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = 0f, f = 50f, actual = fit, label = "Fit+Center")
    }

    // ---- null viewBox ---------------------------------------------------------------

    // ContentScale.Crop: sf = max(2, 4) = (4, 4)
    // Center.align(IntSize(400,200), IntSize(200,200), LTR) = IntOffset(-100, 0)
    // e = -100 - 0*4 = -100; f = 0 - 0*4 = 0
    @Test
    fun `Crop and Center scales uniformly to the larger axis and centers the crop`() {
        val fit =
            composeContentFit(
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvasSize = Size(width = 200f, height = 200f),
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                layoutDirection = LayoutDirection.Ltr,
            )
        assertAffine(a = 4f, b = 0f, c = 0f, d = 4f, e = -100f, f = 0f, actual = fit, label = "Crop+Center")
    }

    // ---- Fixture A: viewBox 0,0,100x50 into 200x200 --------------------------------

    // ContentScale.FillBounds: sf = (200/100, 200/50) = (2, 4), non-uniform
    // Center.align(IntSize(200,200), IntSize(200,200), LTR) = IntOffset(0, 0)
    // e = 0 - 0*2 = 0; f = 0 - 0*4 = 0
    @Test
    fun `FillBounds stretches axes independently and produces no offset`() {
        val fit =
            composeContentFit(
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvasSize = Size(width = 200f, height = 200f),
                contentScale = ContentScale.FillBounds,
                alignment = Alignment.Center,
                layoutDirection = LayoutDirection.Ltr,
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 4f, e = 0f, f = 0f, actual = fit, label = "FillBounds+Center")
    }

    // ContentScale.None: sf = (1, 1)
    // TopStart.align(IntSize(100,50), IntSize(200,200), LTR) = IntOffset(0, 0)
    // e = 0 - 0*1 = 0; f = 0 - 0*1 = 0
    @Test
    fun `None and TopStart LTR keeps identity scale with zero offset`() {
        val fit =
            composeContentFit(
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvasSize = Size(width = 200f, height = 200f),
                contentScale = ContentScale.None,
                alignment = Alignment.TopStart,
                layoutDirection = LayoutDirection.Ltr,
            )
        assertAffine(a = 1f, b = 0f, c = 0f, d = 1f, e = 0f, f = 0f, actual = fit, label = "None+TopStart+LTR")
    }

    // ContentScale.None: sf = (1, 1)
    // Center.align(IntSize(100,50), IntSize(200,200), LTR)
    //   = IntOffset((200-100)/2, (200-50)/2) = IntOffset(50, 75)
    // e = 50 - 0*1 = 50; f = 75 - 0*1 = 75
    @Test
    fun `None and Center LTR translates content to the canvas centre`() {
        val fit =
            composeContentFit(
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvasSize = Size(width = 200f, height = 200f),
                contentScale = ContentScale.None,
                alignment = Alignment.Center,
                layoutDirection = LayoutDirection.Ltr,
            )
        assertAffine(a = 1f, b = 0f, c = 0f, d = 1f, e = 50f, f = 75f, actual = fit, label = "None+Center+LTR")
    }

    // ContentScale.FillWidth: sf = (300/100, 300/100) = (3, 3) — uniform to width
    // Center.align(IntSize(300,150), IntSize(300,100), LTR) = IntOffset(0, -25)
    // e = 0 - 0*3 = 0; f = -25 - 0*3 = -25
    @Test
    fun `FillWidth fills the canvas width uniformly — overflows height in tall canvas`() {
        val fit =
            composeContentFit(
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvasSize = Size(width = 300f, height = 100f),
                contentScale = ContentScale.FillWidth,
                alignment = Alignment.Center,
                layoutDirection = LayoutDirection.Ltr,
            )
        assertAffine(a = 3f, b = 0f, c = 0f, d = 3f, e = 0f, f = -25f, actual = fit, label = "FillWidth+Center+B")
    }

    // ContentScale.Fit on the same Fixture B: sf = min(3, 2) = (2, 2)
    // Center.align(IntSize(200,100), IntSize(300,100), LTR)
    //   = IntOffset((300-200)/2, (100-100)/2) = IntOffset(50, 0)
    // e = 50; f = 0
    // Proves FillWidth (3) ≠ Fit (2) here.
    @Test
    fun `Fit on wide canvas scales to the height axis when that is the tighter constraint`() {
        val fit =
            composeContentFit(
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvasSize = Size(width = 300f, height = 100f),
                contentScale = ContentScale.Fit,
                alignment = Alignment.Center,
                layoutDirection = LayoutDirection.Ltr,
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = 50f, f = 0f, actual = fit, label = "Fit+Center+B")
    }

    // ---- Fixture B: FillWidth ≠ Fit probe (viewBox 0,0,100x50 → canvas 300x100) ---

    // ContentScale.None + TopStart in RTL:
    //   In RTL "start" is the right edge.
    //   TopStart.align(IntSize(100,50), IntSize(200,200), RTL)
    //     = IntOffset(200 - 100, 0) = IntOffset(100, 0)
    // e = 100 - 0*1 = 100; f = 0
    @Test
    fun `None and TopStart RTL anchors to the right edge`() {
        val fit =
            composeContentFit(
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                canvasSize = Size(width = 200f, height = 200f),
                contentScale = ContentScale.None,
                alignment = Alignment.TopStart,
                layoutDirection = LayoutDirection.Rtl,
            )
        assertAffine(a = 1f, b = 0f, c = 0f, d = 1f, e = 100f, f = 0f, actual = fit, label = "None+TopStart+RTL")
    }

    // viewBox = Rect(10, 20, 100, 50), canvas = Size(200, 200)
    // ViewBox size is still 100×50 — same scale factors as Fixture A.
    // ContentScale.Fit + Center: sf = (2, 2)
    //   Center.align(IntSize(200,100), IntSize(200,200), LTR) = IntOffset(0, 50)
    //   e = 0 - 10*2 = -20; f = 50 - 20*2 = 10
    @Test
    fun `non-zero viewBox origin folds the pre-translate into the affine`() {
        val fit =
            composeContentFit(
                viewBox = Rect(x = 10f, y = 20f, width = 100f, height = 50f),
                canvasSize = Size(width = 200f, height = 200f),
                contentScale = ContentScale.Fit,
                alignment = Alignment.Center,
                layoutDirection = LayoutDirection.Ltr,
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = -20f, f = 10f, actual = fit, label = "non-zero-origin")
    }

    // ---- RTL layout direction -------------------------------------------------------

    private fun assertAffine(
        a: Float,
        b: Float,
        c: Float,
        d: Float,
        e: Float,
        f: Float,
        actual: Affine,
        label: String = "",
    ) {
        val pfx =
            if (label.isEmpty()) {
                ""
            } else {
                "[$label] "
            }
        assertClose(expected = a, actual = actual.a, message = "${pfx}a")
        assertClose(expected = b, actual = actual.b, message = "${pfx}b")
        assertClose(expected = c, actual = actual.c, message = "${pfx}c")
        assertClose(expected = d, actual = actual.d, message = "${pfx}d")
        assertClose(expected = e, actual = actual.e, message = "${pfx}e")
        assertClose(expected = f, actual = actual.f, message = "${pfx}f")
    }

    // ---- Non-zero viewBox origin -------------------------------------------------------

    private fun assertClose(
        expected: Float,
        actual: Float,
        message: String,
    ) {
        if (abs(x = expected - actual) > epsilon) {
            fail(
                message =
                    "$message: expected <$expected> close to <$actual> within <$epsilon>" +
                        " (diff=${abs(x = expected - actual)})",
            )
        }
    }
}
