package com.parsleyj.vektor.compose

import androidx.compose.ui.geometry.Size
import com.parsleyj.vektor.compose.internal.inbound.intrinsicSizeOf
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals

// ---------------------------------------------------------------------------
// Pure headless tests (no composition, no Skiko, no waitForIdle).
//
// These target `intrinsicSizeOf(viewBox: Rect?): Size` directly (the
// `internal` pure helper in internal/inbound/IntrinsicSize.kt).  They run on the local JVM host
// without the Compose runtime, so they stay in the default-checked package.
//
// The composition smoke test that used to live here
// (RememberSvgPainterCompositionTest) has moved to the `.composition`
// subpackage (RememberSvgPainterCompositionTest.kt) — it needs Skiko and
// wedges on a headless host, so the default `jvmTest` filter excludes it.
// ---------------------------------------------------------------------------

/**
 * Pins the contract of [intrinsicSizeOf]:
 *   - A viewBox whose origin is (0,0) yields Size(width, height).
 *   - A viewBox whose origin is non-zero still yields Size(width, height) —
 *     the x/y offset must NOT leak into the intrinsic size.
 *   - A null viewBox yields [Size.Unspecified] (Compose's "size me from
 *     layout" sentinel — NOT Size.Zero, which would collapse layout).
 */
class IntrinsicSizeOfTest {
    // Happy path: viewBox with zero origin
    @Test
    fun `zero-origin viewBox yields Size of width and height`() {
        val result = intrinsicSizeOf(viewBox = Rect(x = 0f, y = 0f, width = 120f, height = 80f))

        assertEquals(
            expected = Size(width = 120f, height = 80f),
            actual = result,
            message = "intrinsicSizeOf(Rect(0,0,120,80)) should be Size(120,80) but was $result",
        )
    }

    // Non-zero origin: x/y origin must NOT appear in the size
    @Test
    fun `non-zero-origin viewBox yields extent only origin must not leak in`() {
        val result = intrinsicSizeOf(viewBox = Rect(x = 10f, y = 20f, width = 120f, height = 80f))

        assertEquals(
            expected = Size(width = 120f, height = 80f),
            actual = result,
            message =
                "intrinsicSizeOf(Rect(10,20,120,80)) should be Size(120,80) " +
                    "(extent only) but was $result — the x/y origin must not leak into the size",
        )
    }

    // Null viewBox must yield Size.Unspecified, not Size.Zero
    @Test
    fun `null viewBox yields Size dot Unspecified`() {
        val result = intrinsicSizeOf(viewBox = null)

        assertEquals(
            expected = Size.Unspecified,
            actual = result,
            message =
                "intrinsicSizeOf(null) should be Size.Unspecified but was $result " +
                    "(Size.Zero would collapse layout; must be Unspecified)",
        )
    }
}
