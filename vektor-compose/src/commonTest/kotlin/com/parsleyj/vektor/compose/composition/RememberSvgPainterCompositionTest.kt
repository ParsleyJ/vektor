package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.Image
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.circle
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.svg
import kotlin.test.Test

// ---------------------------------------------------------------------------
// Composition smoke test (CI-only on headless macos_x64).
//
// This class requires the Compose runtime and Skiko.  Running it locally on a
// headless host will WEDGE on waitForIdle (known host limitation).  It lives in
// the `.composition` subpackage so the default `jvmTest`/`check` filter excludes
// it; CI runs it with `-Pcomposition`.  The pure, headless `IntrinsicSizeOfTest`
// stays behind in the parent package (RememberSvgPainterTest.kt) and keeps
// running in the default check.
// ---------------------------------------------------------------------------

/**
 * Smoke-tests that [rememberSvgPainter] returns a usable `Painter` and that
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
