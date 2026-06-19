package com.parsleyj.vektor.compose

import androidx.compose.foundation.Image
import androidx.compose.ui.geometry.Size
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Rect
import kotlin.test.Test
import kotlin.test.assertEquals

// ---------------------------------------------------------------------------
// CLASS A — pure headless tests (no composition, no Skiko, no waitForIdle)
//
// These target `intrinsicSizeOf(viewBox: Rect?): Size` directly (the
// `internal` pure helper in SvgPainter.kt).  They run on the local JVM host
// without the Compose runtime.  All three MUST fail with NotImplementedError
// ("issue #65") until the GREEN step implements the function body.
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
    // AC2 — happy path: viewBox with zero origin
    @Test
    fun `zero-origin viewBox yields Size of width and height`() {
        val result = intrinsicSizeOf(Rect(x = 0f, y = 0f, width = 120f, height = 80f))

        assertEquals(
            expected = Size(120f, 80f),
            actual = result,
            message = "intrinsicSizeOf(Rect(0,0,120,80)) should be Size(120,80) but was $result",
        )
    }

    // AC2 — non-zero origin: x/y origin must NOT appear in the size
    @Test
    fun `non-zero-origin viewBox yields extent only, origin must not leak in`() {
        val result = intrinsicSizeOf(Rect(x = 10f, y = 20f, width = 120f, height = 80f))

        assertEquals(
            expected = Size(120f, 80f),
            actual = result,
            message =
                "intrinsicSizeOf(Rect(10,20,120,80)) should be Size(120,80) " +
                    "(extent only) but was $result — the x/y origin must not leak into the size",
        )
    }

    // AC2 — null viewBox must yield Size.Unspecified, not Size.Zero
    @Test
    fun `null viewBox yields Size dot Unspecified`() {
        val result = intrinsicSizeOf(null)

        assertEquals(
            expected = Size.Unspecified,
            actual = result,
            message =
                "intrinsicSizeOf(null) should be Size.Unspecified but was $result " +
                    "(Size.Zero would collapse layout; must be Unspecified)",
        )
    }
}

// ---------------------------------------------------------------------------
// CLASS B — composition smoke test (COMPILE-ONLY on this host)
//
// This class requires the Compose runtime and Skiko.  Running it locally
// will WEDGE on waitForIdle (known host limitation, see plan §6 / §3c).
//
// DO NOT run this class locally:
//   ./gradlew :vektor-compose:jvmTest --tests "*IntrinsicSizeOfTest*"
//
// CI executes it as the composition backstop for AC1.
// ---------------------------------------------------------------------------

/**
 * Smoke-tests that [rememberSvgPainter] returns a usable [Painter] and that
 * `Image(painter = rememberSvgPainter(doc))` draws without crashing.
 *
 * COMPOSITION-REQUIRED — needs Skiko + Compose runtime.
 * WEDGES on this host (waitForIdle).  CI-executed only.
 */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class RememberSvgPainterCompositionTest {
    @Test
    fun `rememberSvgPainter inside Image composable draws without crashing`() =
        androidx.compose.ui.test.runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        circle(cx = 50f, cy = 50f, r = 20f)
                    }
                }

            setContent {
                Image(
                    painter = rememberSvgPainter(doc),
                    contentDescription = null,
                )
            }
            waitForIdle()
            // If we reach here without an exception, the painter composed and drew.
        }
}
