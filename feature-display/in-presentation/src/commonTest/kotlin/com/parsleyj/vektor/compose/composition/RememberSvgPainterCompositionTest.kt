package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.compose.FontResolver
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import com.parsleyj.vektor.build.document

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
@OptIn(ExperimentalTestApi::class)
class RememberSvgPainterCompositionTest {
    @Test
    fun `rememberSvgPainter inside Image composable draws without crashing`() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                        circle(cx = 50f, cy = 50f, r = 20f)
                    }
                }

            setContent {
                Image(
                    painter = rememberSvgPainter(document = doc),
                    contentDescription = null,
                )
            }
            waitForIdle()
            // If we reach here without an exception, the painter composed and drew.
        }

    @Test
    fun `loading a document does not compose the caller of the painter again`() =
        assertCompositionsWith(document = DOT, expected = 1)

    @Test
    fun `loading an embedded picture composes the caller once more because its fonts count from then on`() =
        assertCompositionsWith(document = embedding(href = RED_SVG), expected = 2)

    @Test
    fun `the painter keeps its size and shows an image once it is loaded`() =
        runComposeUiTest {
            val document = embedding(href = RED_SVG)
            val gate = CompletableDeferred<Unit>()
            val resolver =
                AssetResolver { href ->
                    gate.await()
                    DataUriAssetResolver().resolve(href = href)
                }
            var size = Size.Unspecified
            setContent {
                val painter = rememberSvgPainter(document = document, assetResolver = resolver)
                size = painter.intrinsicSize
                Image(
                    painter = painter,
                    contentDescription = null,
                    modifier = Modifier.testTag(tag = PICTURE).background(color = Color.White),
                )
            }
            waitForIdle()
            assertEquals(expected = Size(width = SIDE, height = SIDE), actual = size)
            assertEquals(expected = Color.White, actual = centre())

            gate.complete(value = Unit)
            waitForIdle()
            assertEquals(expected = Size(width = SIDE, height = SIDE), actual = size)
            assertEquals(expected = Color.Red, actual = centre())
        }

    @Test
    fun `a document of another size is laid out in its own size`() =
        runComposeUiTest {
            val document = mutableStateOf(value = DOT)
            setContent {
                Image(
                    painter = rememberSvgPainter(document = document.value),
                    contentDescription = null,
                    modifier = Modifier.testTag(tag = PICTURE),
                )
            }
            waitForIdle()
            assertEquals(
                expected = SIDE.toInt(),
                actual = onNodeWithTag(testTag = PICTURE).fetchSemanticsNode().size.width,
            )

            document.value =
                Build.document { svg(viewBox = Rect(x = 0f, y = 0f, width = 2f * SIDE, height = SIDE)) { } }
            waitForIdle()
            assertEquals(
                expected = 2 * SIDE.toInt(),
                actual = onNodeWithTag(testTag = PICTURE).fetchSemanticsNode().size.width,
            )
        }
}

/** A class, because a lambda that captures nothing would be the same instance every time. */
private class NoFonts : FontResolver {
    override fun resolve(
        family: String,
        weight: FontWeight,
        style: FontStyle,
    ): FontFamily? = null
}

/** Checks how often the caller composes in [FRAMES] frames when it makes both resolvers anew each time. */
@OptIn(ExperimentalTestApi::class)
private fun assertCompositionsWith(
    document: SvgDocument,
    expected: Int,
) = runComposeUiTest {
    var compositions = 0
    mainClock.autoAdvance = false
    setContent {
        compositions++
        val painter =
            rememberSvgPainter(document = document, assetResolver = DataUriAssetResolver(), fontResolver = NoFonts())
        Image(painter = painter, contentDescription = null)
    }
    repeat(times = FRAMES) { mainClock.advanceTimeByFrame() }
    assertEquals(expected = expected, actual = compositions)
}

@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.centre(): Color {
    val pixels = onNodeWithTag(testTag = PICTURE).captureToImage().toPixelMap()
    return pixels[pixels.width / 2, pixels.height / 2]
}

private const val FRAMES = 50

private const val PICTURE = "picture"

private const val SIDE = 20f

private const val RED_SVG =
    "data:image/svg+xml,%3Csvg viewBox='0 0 1 1' xmlns='http://www.w3.org/2000/svg'%3E" +
        "%3Crect width='1' height='1' fill='red'/%3E%3C/svg%3E"

private val DOT: SvgDocument =
    Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = SIDE, height = SIDE)) { circle(cx = 5f, cy = 5f, r = 2f) }
    }

private fun embedding(href: String): SvgDocument =
    Build.document {
        svg(
            viewBox = Rect(x = 0f, y = 0f, width = SIDE, height = SIDE),
        ) { image(href = href, width = SIDE, height = SIDE) }
    }
