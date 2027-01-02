package com.parsleyj.vektor.raster

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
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
                    val gray = grayInTheMiddle(content = place.svg)
                    if (abs(n = gray - place.gray) <= TOLERANCE) {
                        null
                    } else {
                        "${place.name}: $gray instead of ${place.gray}"
                    }
                }
            assertEquals(expected = emptyList(), actual = wrong)
        }

    @Test
    fun `colours that fade out keep their hue`() =
        runTest {
            for (expected in BLUE_IN_FADE) {
                val fade =
                    """<linearGradient id="g" color-interpolation="${expected.key}">
                    <stop stop-color="red" stop-opacity="0"/><stop offset="1" stop-color="blue"/></linearGradient>"""
                val pixels = pixels(content = "$fade<rect width='$SIDE' height='$SIDE' fill='url(#g)'/>")
                val quarter = pixels[SIDE / 4, SIDE / 2]
                assertEquals(
                    expected = expected.value,
                    actual = quarter.blue * CHANNEL_MAX,
                    absoluteTolerance = TOLERANCE.toFloat(),
                    message = "${expected.key}: $quarter",
                )
            }
        }

    private suspend fun grayInTheMiddle(content: String): Int =
        (
            pixels(content = content)[SIDE / 2, SIDE / 2].green *
                CHANNEL_MAX
        ).roundToInt()

    private suspend fun pixels(content: String): PixelMap {
        awaitSkiaRuntime()
        val xml = """<svg viewBox="0 0 $SIDE $SIDE"><rect width="$SIDE" height="$SIDE" fill="black"/>$content</svg>"""
        val tree =
            VektorRasterizer
                .prepareSvgUnloaded(
                    document = VektorParser.parse(xml = xml).doc,
                ).canvasTree(fit = Affine.identity())
        val bitmap = ImageBitmap(width = SIDE, height = SIDE)
        CanvasDrawScope().draw(
            density = Density(density = 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(image = bitmap),
            size = Size(width = SIDE.toFloat(), height = SIDE.toFloat()),
        ) {
            drawTree(scope = this, tree = tree, textMeasurer = testTextMeasurer())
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
        Place(name = "no property", gray = ENCODED, svg = """<linearGradient id="g">$STOPS</linearGradient>$FILLED"""),
        Place(
            name = "sRGB",
            gray = ENCODED,
            svg = """<linearGradient id="g" color-interpolation="sRGB">$STOPS</linearGradient>$FILLED""",
        ),
        Place(
            name = "auto",
            gray = ENCODED,
            svg = """<linearGradient id="g" color-interpolation="auto">$STOPS</linearGradient>$FILLED""",
        ),
        Place(
            name = "unknown",
            gray = ENCODED,
            svg = """<linearGradient id="g" color-interpolation="light">$STOPS</linearGradient>$FILLED""",
        ),
        Place(
            name = "linearRGB",
            gray = LIGHT,
            svg = """<linearGradient id="g" color-interpolation="linearRGB">$STOPS</linearGradient>$FILLED""",
        ),
        Place(
            name = "inline style",
            gray = LIGHT,
            svg = """<linearGradient id="g" style="color-interpolation: linearRGB">$STOPS</linearGradient>$FILLED""",
        ),
        Place(
            name = "style rule over attribute",
            gray = LIGHT,
            svg = """<style>#g { color-interpolation: linearRGB }</style>
            <linearGradient id="g" color-interpolation="sRGB">$STOPS</linearGradient>$FILLED""",
        ),
        Place(
            name = "inherited",
            gray = LIGHT,
            svg = """<g color-interpolation="linearRGB"><defs><linearGradient id="g">$STOPS</linearGradient></defs></g>$FILLED""",
        ),
        Place(
            name = "own value over inherited",
            gray = ENCODED,
            svg = """<g color-interpolation="linearRGB"><linearGradient id="g" color-interpolation="sRGB">$STOPS</linearGradient></g>$FILLED""",
        ),
        Place(
            name = "on the filled shape only",
            gray = ENCODED,
            svg = """<linearGradient id="g">$STOPS</linearGradient><g color-interpolation="linearRGB">$FILLED</g>""",
        ),
        Place(
            name = "through href, asked by the gradient that paints",
            gray = LIGHT,
            svg = """<linearGradient id="t">$STOPS</linearGradient>
            <linearGradient id="g" href="#t" color-interpolation="linearRGB"/>$FILLED""",
        ),
        Place(
            name = "through href, asked by the template",
            gray = ENCODED,
            svg = """<linearGradient id="t" color-interpolation="linearRGB">$STOPS</linearGradient><linearGradient id="g" href="#t"/>$FILLED""",
        ),
        Place(
            name = "radial",
            gray = ENCODED,
            svg = """<radialGradient id="g" cx="0" r="1">$STOPS</radialGradient>$FILLED""",
        ),
        Place(
            name = "radial linearRGB",
            gray = LIGHT,
            svg = """<radialGradient id="g" cx="0" r="1" color-interpolation="linearRGB">$STOPS</radialGradient>$FILLED""",
        ),
        Place(name = "stroke", gray = LIGHT, svg = stroked(attributes = """color-interpolation="linearRGB"""")),
        Place(name = "text", gray = LIGHT, svg = lettered(attributes = """color-interpolation="linearRGB"""")),
        Place(name = "pattern tile", gray = ENCODED, svg = tiled(attributes = "")),
        Place(
            name = "pattern tile linearRGB",
            gray = LIGHT,
            svg = tiled(attributes = """color-interpolation="linearRGB""""),
        ),
        Place(name = "alpha mask", gray = ENCODED, svg = masked(attributes = "", type = "alpha", stops = FADING_STOPS)),
        Place(
            name = "luminance mask",
            gray = ENCODED,
            svg = masked(attributes = "", type = "luminance", stops = STOPS),
        ),
        Place(
            name = "luminance mask linearRGB",
            gray = LIGHT,
            svg = masked(attributes = """color-interpolation="linearRGB"""", type = "luminance", stops = STOPS),
        ),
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
