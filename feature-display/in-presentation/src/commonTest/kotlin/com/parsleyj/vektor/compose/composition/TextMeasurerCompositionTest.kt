package com.parsleyj.vektor.compose.composition

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The `Vektor` composable draws text: pinned as ink on the canvas. Ink alone
 * does not tell the composition measurer from the headless one on Skiko,
 * where both draw text; which measurer `Vektor` passes is not asserted here.
 */
@OptIn(ExperimentalTestApi::class)
internal class TextMeasurerCompositionTest {
    @Test
    public fun `Vektor draws text ink`() =
        runComposeUiTest {
            setContent { TemplateCanvas(svg = TEXT_SVG, tag = "text") }
            waitForIdle()
            val pixels = pixels(tag = "text")
            var ink = 0
            for (y in 0 until pixels.height) {
                for (x in 0 until pixels.width) {
                    if (pixels[x, y].red < INK_RED) {
                        ink++
                    }
                }
            }
            assertTrue(actual = ink > 0, message = "no text ink drawn")
        }
}

private const val INK_RED: Float = 0.5f

private const val TEXT_SVG: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
    <text x="4" y="60" font-size="40" font-family="serif">Wg</text></svg>"""
