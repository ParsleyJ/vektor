package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.geometry.Affine
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals

/** `color-interpolation` decides how light the middle of a gradient is. */
class GradientColorSpaceRenderTest {
    @Test
    fun `a gradient mixes the encoded colours unless the document asks for light`() =
        runTest {
            awaitSkiaRuntime()
            val hasTextMeasurer = testTextMeasurer() != null
            val wrong =
                // Text cannot be drawn without a platform measurer.
                PLACES.filter { it.name != "text" || hasTextMeasurer }.mapNotNull { place ->
                    val gray = grayInTheMiddle(place.svg)
                    if (abs(gray - place.gray) <= TOLERANCE) {
                        null
                    } else {
                        "${place.name}: $gray instead of ${place.gray}"
                    }
                }
            assertEquals(emptyList(), wrong)
        }

    @Test
    fun `colours that fade out keep their hue`() =
        runTest {
            for (expected in BLUE_IN_FADE) {
                val fade =
                    """<linearGradient id="g" color-interpolation="${expected.key}">
                    <stop stop-color="red" stop-opacity="0"/><stop offset="1" stop-color="blue"/></linearGradient>"""
                val pixels = pixels("$fade<rect width='$SIDE' height='$SIDE' fill='url(#g)'/>")
                val quarter = pixels[SIDE / 4, SIDE / 2]
                assertEquals(expected.value, quarter.blue * CHANNEL_MAX, TOLERANCE.toFloat(), "${expected.key}: $quarter")
            }
        }

    private suspend fun grayInTheMiddle(content: String): Int = (pixels(content)[SIDE / 2, SIDE / 2].green * CHANNEL_MAX).roundToInt()

    private suspend fun pixels(content: String): PixelMap {
        awaitSkiaRuntime()
        val xml = """<svg viewBox="0 0 $SIDE $SIDE"><rect width="$SIDE" height="$SIDE" fill="black"/>$content</svg>"""
        val tree = VektorRasterizer.prepareSvgUnloaded(VektorParser.parse(xml).doc).canvasTree(Affine.identity())
        val bitmap = ImageBitmap(SIDE, SIDE)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(SIDE.toFloat(), SIDE.toFloat())) {
            VektorRasterizer.draw(this, tree, textMeasurer = testTextMeasurer())
        }
        return bitmap.toPixelMap()
    }
}

private class Place(
    val name: String,
    val gray: Int,
    val svg: String,
)

private const val SIDE: Int = 100
private const val CHANNEL_MAX: Float = 255f

/** The middle pixel lies half a pixel, about one level, beyond the middle of the ramp. */
private const val TOLERANCE: Int = 2
private const val ENCODED: Int = 128
private const val LIGHT: Int = 188

private val STOPS = """<stop stop-color="black"/><stop offset="1" stop-color="white"/>"""

/** The ramp is in the opacity, which has no colour space. */
private val FADING_STOPS = """<stop stop-opacity="0"/><stop offset="1"/>"""
private val FILLED = """<rect width="$SIDE" height="$SIDE" fill="url(#g)"/>"""

private val PLACES: List<Place> =
    listOf(
        Place("no property", ENCODED, """<linearGradient id="g">$STOPS</linearGradient>$FILLED"""),
        Place("sRGB", ENCODED, """<linearGradient id="g" color-interpolation="sRGB">$STOPS</linearGradient>$FILLED"""),
        Place("auto", ENCODED, """<linearGradient id="g" color-interpolation="auto">$STOPS</linearGradient>$FILLED"""),
        Place("unknown", ENCODED, """<linearGradient id="g" color-interpolation="light">$STOPS</linearGradient>$FILLED"""),
        Place("linearRGB", LIGHT, """<linearGradient id="g" color-interpolation="linearRGB">$STOPS</linearGradient>$FILLED"""),
        Place("inline style", LIGHT, """<linearGradient id="g" style="color-interpolation: linearRGB">$STOPS</linearGradient>$FILLED"""),
        Place(
            "style rule over attribute",
            LIGHT,
            """<style>#g { color-interpolation: linearRGB }</style>
            <linearGradient id="g" color-interpolation="sRGB">$STOPS</linearGradient>$FILLED""",
        ),
        Place(
            "inherited",
            LIGHT,
            """<g color-interpolation="linearRGB"><defs><linearGradient id="g">$STOPS</linearGradient></defs></g>$FILLED""",
        ),
        Place(
            "own value over inherited",
            ENCODED,
            """<g color-interpolation="linearRGB"><linearGradient id="g" color-interpolation="sRGB">$STOPS</linearGradient></g>$FILLED""",
        ),
        Place(
            "on the filled shape only",
            ENCODED,
            """<linearGradient id="g">$STOPS</linearGradient><g color-interpolation="linearRGB">$FILLED</g>""",
        ),
        Place(
            "through href, asked by the gradient that paints",
            LIGHT,
            """<linearGradient id="t">$STOPS</linearGradient>
            <linearGradient id="g" href="#t" color-interpolation="linearRGB"/>$FILLED""",
        ),
        Place(
            "through href, asked by the template",
            ENCODED,
            """<linearGradient id="t" color-interpolation="linearRGB">$STOPS</linearGradient><linearGradient id="g" href="#t"/>$FILLED""",
        ),
        Place("radial", ENCODED, """<radialGradient id="g" cx="0" r="1">$STOPS</radialGradient>$FILLED"""),
        Place(
            "radial linearRGB",
            LIGHT,
            """<radialGradient id="g" cx="0" r="1" color-interpolation="linearRGB">$STOPS</radialGradient>$FILLED""",
        ),
        Place("stroke", LIGHT, stroked("""color-interpolation="linearRGB"""")),
        Place("text", LIGHT, lettered("""color-interpolation="linearRGB"""")),
        Place("pattern tile", ENCODED, tiled("")),
        Place("pattern tile linearRGB", LIGHT, tiled("""color-interpolation="linearRGB"""")),
        Place("alpha mask", ENCODED, masked("", "alpha", FADING_STOPS)),
        Place("luminance mask", ENCODED, masked("", "luminance", STOPS)),
        Place("luminance mask linearRGB", LIGHT, masked("""color-interpolation="linearRGB"""", "luminance", STOPS)),
    )

/** Blue at a quarter of the way from clear red to blue, over black: a quarter of the alpha times the mixed channel. */
private val BLUE_IN_FADE = mapOf("sRGB" to 16f, "linearRGB" to 35f)

private fun stroked(attributes: String): String =
    """<linearGradient id="g" gradientUnits="userSpaceOnUse" x2="$SIDE" $attributes>$STOPS</linearGradient>
    <path d="M0 50H$SIDE" stroke="url(#g)" stroke-width="20"/>"""

private fun lettered(attributes: String): String =
    """<linearGradient id="g" gradientUnits="userSpaceOnUse" x2="$SIDE" $attributes>$STOPS</linearGradient>
    <text x="-200" y="100" font-size="400" font-weight="900" stroke="url(#g)" stroke-width="300" fill="url(#g)">M</text>"""

private fun tiled(attributes: String): String =
    """<linearGradient id="t" $attributes>$STOPS</linearGradient>
    <pattern id="g" width="1" height="1"><rect width="$SIDE" height="$SIDE" fill="url(#t)"/></pattern>$FILLED"""

private fun masked(
    attributes: String,
    type: String,
    stops: String,
): String =
    """<linearGradient id="t" $attributes>$stops</linearGradient>
    <mask id="m" mask-type="$type"><rect width="$SIDE" height="$SIDE" fill="url(#t)"/></mask>
    <rect width="$SIDE" height="$SIDE" fill="white" mask="url(#m)"/>"""
