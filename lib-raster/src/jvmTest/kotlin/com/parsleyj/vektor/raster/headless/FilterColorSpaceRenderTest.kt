package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.rasterizeSvg

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.TransferFunction
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.raster.toRasterPixelMap
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

class FilterColorSpaceRenderTest {
    /** @covers SVG11.15.11.02 */
    @Test
    fun `working space comes from the filter and primitive cascade`() {
        val filter = filterWith()
        val cases =
            listOf(
                ColorSpaceCase(name = "default", definitions = filter, expected = LINEAR_HALF),
                ColorSpaceCase(
                    name = "filter attribute",
                    definitions = filterWith(filter = """color-interpolation-filters="sRGB""""),
                    expected = SRGB_HALF,
                ),
                ColorSpaceCase(
                    name = "filter style",
                    definitions = filterWith(filter = """style="color-interpolation-filters:sRGB""""),
                    expected = SRGB_HALF,
                ),
                ColorSpaceCase(
                    name = "primitive attribute",
                    definitions = filterWith(primitive = """color-interpolation-filters="sRGB""""),
                    expected = SRGB_HALF,
                ),
                ColorSpaceCase(
                    name = "primitive style",
                    definitions = filterWith(primitive = """style="color-interpolation-filters:sRgB""""),
                    expected = SRGB_HALF,
                ),
                ColorSpaceCase(
                    name = "late filter element rule",
                    definitions = "$filter<style>filter{color-interpolation-filters:sRGB}</style>",
                    expected = SRGB_HALF,
                ),
                ColorSpaceCase(
                    name = "primitive class rule",
                    definitions = """<style>.transfer{color-interpolation-filters:sRGB}</style>${filterWith(
                        primitive = """class="transfer"""",
                    )}""",
                    expected = SRGB_HALF,
                ),
                ColorSpaceCase(
                    name = "important rule over inline style",
                    definitions =
                        """<style>feComponentTransfer{color-interpolation-filters:sRGB!important}</style>""" +
                            filterWith(primitive = """style="color-interpolation-filters:linearRGB""""),
                    expected = SRGB_HALF,
                ),
                ColorSpaceCase(
                    name = "group parent",
                    definitions = """<g color-interpolation-filters="sRGB">$filter</g>""",
                    expected = SRGB_HALF,
                ),
                ColorSpaceCase(
                    name = "defs parent",
                    definitions = """<defs style="color-interpolation-filters:sRGB">$filter</defs>""",
                    expected = SRGB_HALF,
                ),
                ColorSpaceCase(
                    name = "root parent",
                    definitions = filter,
                    expected = SRGB_HALF,
                    root = """color-interpolation-filters="sRGB"""",
                ),
                ColorSpaceCase(
                    name = "shape parent",
                    definitions = filter,
                    expected = LINEAR_HALF,
                    subject = """<g color-interpolation-filters="sRGB">$SUBJECT</g>""",
                ),
                ColorSpaceCase(
                    name = "inherit",
                    definitions =
                        """<g color-interpolation-filters="sRGB">""" +
                            filterWith(
                                filter = """color-interpolation-filters="inherit"""",
                                primitive = """style="color-interpolation-filters:inherit"""",
                            ) +
                            "</g>",
                    expected = SRGB_HALF,
                ),
                ColorSpaceCase(
                    name = "auto overrides inherited sRGB",
                    definitions = """<g color-interpolation-filters="sRGB">${filterWith(
                        filter = """color-interpolation-filters="auto"""",
                    )}</g>""",
                    expected = LINEAR_HALF,
                ),
                ColorSpaceCase(
                    name = "invalid declaration falls back to presentation attribute",
                    definitions =
                        filterWith(
                            filter = """color-interpolation-filters="sRGB" style="color-interpolation-filters:wrong"""",
                        ),
                    expected = SRGB_HALF,
                ),
                ColorSpaceCase(
                    name = "inline declarations preserve the last valid value",
                    definitions =
                        filterWith(
                            primitive = """style="color-interpolation-filters:sRGB;color-interpolation-filters:wrong"""",
                        ),
                    expected = SRGB_HALF,
                ),
            )
        val mismatches =
            cases.mapNotNull { case ->
                val actual = colourAtCentre(definitions = case.definitions, subject = case.subject, root = case.root)
                if (case.expected == actual) {
                    null
                } else {
                    "${case.name}: expected ${case.expected.toUInt().toString(
                        radix = 16,
                    )}, got ${actual.toUInt().toString(radix = 16)}"
                }
            }
        assertEquals(expected = emptyList(), actual = mismatches)
    }

    @Test
    fun `invalid filter space is reported and inherits`() {
        val filter = filterWith(primitive = """color-interpolation-filters="wrong"""")
        val result = draw(definitions = """<g color-interpolation-filters="sRGB">$filter</g>""")
        assertTrue(
            actual =
                result.issues.any {
                    it.message.contains(other = "color-interpolation-filters") &&
                        it.message.contains(other = "wrong")
                },
        )
        assertEquals(expected = SRGB_HALF, actual = result.bitmap.toRasterPixelMap()[32, 32].toArgb())
    }

    @Test
    fun `CSS filter functions are sRGB under an SVG linearRGB declaration`() {
        val subject =
            """<rect width="64" height="64" fill="white" style="color-interpolation-filters:linearRGB;filter:brightness(.5)"/>"""
        assertEquals(expected = SRGB_HALF, actual = colourAtCentre(definitions = "", subject = subject))
    }

    @Test
    fun `the build DSL supplies a primitive override`() {
        val half = TransferFunction.Linear(slope = 0.5f, intercept = 0f)
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    filter(
                        id = "mixed",
                        colorInterpolationLinear = true,
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ComponentTransfer(
                                    r = half,
                                    g = half,
                                    b = half,
                                    a = TransferFunction.Identity,
                                    colorInterpolationLinear = false,
                                ),
                            ),
                    )
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.WHITE),
                                filter = FilterValue.Ref(id = "mixed"),
                            ),
                    )
                }
            }
        assertEquals(expected = SRGB_HALF, actual = RenderTestSupport.rasterizeToPixels(doc = doc)[32, 32].toArgb())
    }

    @Test
    fun `linear blur consumes an sRGB blend of floods`() {
        val primitives =
            """
            <feFlood flood-color="black" result="black"/>
            <feFlood x="0" y="0" width="32" height="64" flood-color="white" flood-opacity=".5"
                     color-interpolation-filters="sRGB" result="white"/>
            <feBlend in="white" in2="black" color-interpolation-filters="sRGB"/>
            """.trimIndent()
        val linear =
            mixedPixels(
                primitives =
                    primitives + """<feGaussianBlur stdDeviation="2" color-interpolation-filters="linearRGB"/>""",
            )
        val srgb =
            mixedPixels(
                primitives =
                    primitives + """<feGaussianBlur stdDeviation="2" color-interpolation-filters="sRGB"/>""",
            )
        assertEquals(expected = SRGB_HALF, actual = linear[16, 32].toArgb())
        assertGrey(expected = 83, actual = linear[32, 32], tolerance = 8)
        assertTrue(actual = linear[32, 32].red > srgb[32, 32].red + 0.08f)
    }

    /** @covers SVG11.15.7.02.02 */
    @Test
    fun `linear merge combines outputs produced in both spaces`() {
        val pixels =
            mixedPixels(
                primitives =
                    """
                    <feComponentTransfer in="SourceGraphic" color-interpolation-filters="sRGB" result="srgb">$HALF</feComponentTransfer>
                    <feComponentTransfer in="SourceGraphic" color-interpolation-filters="linearRGB" result="linear">
                        $HALF<feFuncA type="linear" slope=".5"/>
                    </feComponentTransfer>
                    <feMerge color-interpolation-filters="linearRGB"><feMergeNode in="srgb"/><feMergeNode in="linear"/></feMerge>
                    """.trimIndent(),
                filter = """color-interpolation-filters="sRGB"""",
            )
        assertGrey(expected = 160, actual = pixels[32, 32])
    }

    @Test
    fun `image content reaches the next primitive in sRGB`() {
        val pixels =
            mixedPixels(
                primitives =
                    """<feImage href="data:image/png;base64,$WHITE_PIXEL_PNG" color-interpolation-filters="linearRGB"/>""" +
                        """<feComponentTransfer color-interpolation-filters="sRGB">$HALF</feComponentTransfer>""",
            )
        assertGrey(expected = 127, actual = pixels[32, 32])
    }

    @Test
    fun `sRGB generators feed linear consumers`() {
        val turbulence =
            mixedPixels(
                primitives =
                    """
                    <feTurbulence type="fractalNoise" baseFrequency=".12" numOctaves="2" seed="5" color-interpolation-filters="sRGB"/>
                    <feColorMatrix type="saturate" values="0" color-interpolation-filters="linearRGB"/>
                    """.trimIndent(),
            )
        val lighting =
            mixedPixels(
                primitives =
                    """
                    <feDiffuseLighting in="SourceAlpha" lighting-color="#808080" diffuseConstant=".5" color-interpolation-filters="sRGB">
                        <feDistantLight elevation="90"/>
                    </feDiffuseLighting>
                    <feComponentTransfer color-interpolation-filters="linearRGB">$HALF</feComponentTransfer>
                    """.trimIndent(),
            )
        assertGrey(expected = 118, actual = turbulence[32, 32])
        assertEquals(expected = 127, actual = turbulence[32, 32].toArgb() ushr 24)
        assertGrey(expected = 42, actual = lighting[32, 32], tolerance = 4)
    }

    @Test
    fun `sRGB shadow feeds a linear transfer`() {
        val pixels =
            mixedPixels(
                primitives =
                    """
                    <feDropShadow dx="12" dy="12" stdDeviation="1" flood-color="#808080" color-interpolation-filters="sRGB"/>
                    <feComponentTransfer color-interpolation-filters="linearRGB">$HALF</feComponentTransfer>
                    """.trimIndent(),
            )
        assertGrey(expected = 187, actual = pixels[32, 32])
        assertGrey(expected = 92, actual = pixels[47, 47])
    }

    @Test
    fun `shadows and lights keep their colour in linearRGB`() {
        val light = """<feDistantLight elevation="90"/>"""
        val shadow =
            mixedPixels(primitives = """<feDropShadow dx="24" dy="0" stdDeviation="0" flood-color="#808080"/>""")
        val diffuse =
            mixedPixels(
                primitives = """<feDiffuseLighting diffuseConstant="1" lighting-color="#808080">$light</feDiffuseLighting>""",
            )
        val specular =
            mixedPixels(primitives = """<feSpecularLighting lighting-color="#808080">$light</feSpecularLighting>""")

        assertGrey(expected = 128, actual = shadow[52, 28])
        assertGrey(expected = 128, actual = diffuse[28, 28])
        // The alpha is the strongest channel, a value of the working space: 0.216 for the grey #808080.
        assertEquals(expected = 55, actual = specular[28, 28].toArgb() ushr 24)
    }

    @Test
    fun `disabled primitives in both spaces draw the source unfiltered`() {
        val subject = INSET_SUBJECT.replace(oldValue = "white", newValue = "#253546")
        val pixels =
            mixedPixels(
                primitives =
                    """<feGaussianBlur stdDeviation="0" color-interpolation-filters="linearRGB"/>""" +
                        """<feMorphology radius="0" color-interpolation-filters="sRGB"/>""",
                subject = subject,
            )
        val unfiltered =
            draw(
                definitions = "",
                subject = subject.replace(oldValue = """filter="url(#f)"""", newValue = ""),
            ).bitmap.toRasterPixelMap()
        assertTrue(actual = pixels.buffer.contentEquals(other = unfiltered.buffer))
    }
}

private const val SUBJECT = """<rect width="64" height="64" fill="white" filter="url(#f)"/>"""
private const val SRGB_HALF = 0xff808080.toInt()
private const val LINEAR_HALF = 0xffbcbcbc.toInt()
private const val HALF = """<feFuncR type="linear" slope=".5"/><feFuncG type="linear" slope=".5"/><feFuncB type="linear" slope=".5"/>"""
private const val INSET_SUBJECT = """<rect x="16" y="16" width="24" height="24" fill="white" filter="url(#f)"/>"""
private const val WHITE_PIXEL_PNG =
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAAC0lEQVR4nGP4DwQACfsD/fteaysAAAAASUVORK5CYII="

private data class ColorSpaceCase(
    val name: String,
    val definitions: String,
    val expected: Int,
    val root: String = "",
    val subject: String = SUBJECT,
)

private fun filterWith(
    filter: String = "",
    primitive: String = "",
): String = """<filter id="f" $filter><feComponentTransfer $primitive>$HALF</feComponentTransfer></filter>"""

private fun mixedPixels(
    primitives: String,
    subject: String = INSET_SUBJECT,
    filter: String = "",
) = draw(
    definitions = """<filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="64" height="64" $filter>$primitives</filter>""",
    subject = subject,
).bitmap.toRasterPixelMap()

/** Chrome quantizes differently; allow a few channel levels without accepting the other working space. */
private fun assertGrey(
    expected: Int,
    actual: Color,
    tolerance: Int = 2,
) {
    val argb = actual.toArgb()
    for (shift in listOf(16, 8, 0)) {
        val channel = (argb shr shift) and 255
        assertTrue(
            actual = channel in (expected - tolerance)..(expected + tolerance),
            message = "expected grey $expected, got $actual",
        )
    }
}

private fun colourAtCentre(
    definitions: String,
    subject: String = SUBJECT,
    root: String = "",
): Int = draw(definitions = definitions, subject = subject, root = root).bitmap.toRasterPixelMap()[32, 32].toArgb()

private fun draw(
    definitions: String,
    subject: String = SUBJECT,
    root: String = "",
) = runBlocking {
    VektorRasterizer.rasterizeSvg(
        xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" $root>$definitions$subject</svg>""",
        size = PixelSize(width = 64, height = 64),
        background = ArgbColor.TRANSPARENT,
    )
}
