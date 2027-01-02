package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.LightSource
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser pins for the heavy filter primitives:
 * lighting primitives with their light-source children, feTurbulence
 * attributes, and feImage href retention.
 */
class FilterHeavyPrimitivesParseTest {
    @Test
    fun `feDiffuseLighting parses constants color and distant light`() =
        runTest {
            val p =
                assertIs<FilterPrimitive.DiffuseLighting>(
                    value =
                        firstPrimitive(
                            inner = """<feDiffuseLighting surfaceScale="2" diffuseConstant="1.5" lighting-color="seagreen">
                            <feDistantLight azimuth="45" elevation="30"/>
                        </feDiffuseLighting>""",
                        ),
                )
            assertEquals(expected = 2f, actual = p.surfaceScale)
            assertEquals(expected = 1.5f, actual = p.diffuseConstant)
            val light = assertIs<LightSource.Distant>(value = p.light)
            assertEquals(expected = 45f, actual = light.azimuth)
            assertEquals(expected = 30f, actual = light.elevation)
        }

    @Test
    fun `feSpecularLighting parses point light and white default color`() =
        runTest {
            val p =
                assertIs<FilterPrimitive.SpecularLighting>(
                    value =
                        firstPrimitive(
                            inner = """<feSpecularLighting specularConstant="0.8" specularExponent="20">
                            <fePointLight x="10" y="20" z="30"/>
                        </feSpecularLighting>""",
                        ),
                )
            assertEquals(expected = 0.8f, actual = p.specularConstant)
            assertEquals(expected = 20f, actual = p.specularExponent)
            assertEquals(
                expected = Color.Resolved(r = 1f, g = 1f, b = 1f, a = 1f),
                actual = p.lightingColor,
                message = "lighting-color initial is white",
            )
            val light = assertIs<LightSource.Point>(value = p.light)
            assertEquals(expected = 30f, actual = light.z)
        }

    @Test
    fun `lighting without a light source keeps a null light`() =
        runTest {
            val p =
                assertIs<FilterPrimitive.DiffuseLighting>(
                    value =
                        firstPrimitive(
                            inner = """<feDiffuseLighting surfaceScale="1"><title>no light</title></feDiffuseLighting>""",
                        ),
                )
            assertNull(actual = p.light, message = "title/desc children are not light sources")
        }

    @Test
    fun `feSpotLight parses aim point and cone attributes`() =
        runTest {
            val p =
                assertIs<FilterPrimitive.SpecularLighting>(
                    value =
                        firstPrimitive(
                            inner = """<feSpecularLighting>
                            <feSpotLight x="1" y="2" z="3" pointsAtX="4" pointsAtY="5" pointsAtZ="6"
                                specularExponent="2" limitingConeAngle="15"/>
                        </feSpecularLighting>""",
                        ),
                )
            val light = assertIs<LightSource.Spot>(value = p.light)
            assertEquals(expected = 4f, actual = light.pointsAtX)
            assertEquals(expected = 15f, actual = light.limitingConeAngle)
        }

    @Test
    fun `feTurbulence parses two-value baseFrequency and type`() =
        runTest {
            val p =
                assertIs<FilterPrimitive.Turbulence>(
                    value =
                        firstPrimitive(
                            inner = """<feTurbulence baseFrequency="0.05 0.01" numOctaves="3" seed="7" type="fractalNoise" stitchTiles="stitch"/>""",
                        ),
                )
            assertEquals(expected = 0.05f, actual = p.baseFrequencyX)
            assertEquals(expected = 0.01f, actual = p.baseFrequencyY)
            assertEquals(expected = 3, actual = p.numOctaves)
            assertEquals(expected = 7f, actual = p.seed)
            assertTrue(actual = p.fractalNoise)
            assertTrue(actual = p.stitchTiles)
        }

    @Test
    fun `feTurbulence single baseFrequency mirrors to both axes`() =
        runTest {
            val p =
                assertIs<FilterPrimitive.Turbulence>(
                    value = firstPrimitive(inner = """<feTurbulence baseFrequency="0.2"/>"""),
                )
            assertEquals(expected = 0.2f, actual = p.baseFrequencyX)
            assertEquals(expected = 0.2f, actual = p.baseFrequencyY)
        }

    @Test
    fun `feImage keeps the href verbatim and unresolved`() =
        runTest {
            val p = assertIs<FilterPrimitive.Image>(value = firstPrimitive(inner = """<feImage href="#frag" x="5"/>"""))
            assertEquals(expected = "#frag", actual = p.href)
            assertIs<ImageRef.Unresolved>(value = p.image)
            assertEquals(expected = 5f, actual = p.subregion?.x?.value)
        }

    @Test
    fun `feImage without href stays as a disabled primitive`() =
        runTest {
            val p = assertIs<FilterPrimitive.Image>(value = firstPrimitive(inner = """<feImage/>"""))
            assertEquals(
                expected = "",
                actual = p.href,
                message = "no-href feImage must survive as an empty-output primitive, not vanish",
            )
        }

    @Test
    fun `color-interpolation-filters defaults to linearRGB and sRGB opts out`() =
        runTest {
            val linear =
                assertIs<SvgFilter>(
                    value =
                        VektorParser
                            .parse(xml = """<svg><filter id="f"><feGaussianBlur stdDeviation="2"/></filter></svg>""")
                            .doc.root.children
                            .single(),
                )
            assertTrue(
                actual = linear.colorInterpolationLinear,
                message = "absent attribute = the linearRGB SVG default",
            )
            val srgb =
                assertIs<SvgFilter>(
                    value =
                        VektorParser
                            .parse(
                                xml = """<svg><filter id="f" color-interpolation-filters="sRGB"><feGaussianBlur stdDeviation="2"/></filter></svg>""",
                            ).doc.root.children
                            .single(),
                )
            assertTrue(
                actual = !srgb.colorInterpolationLinear,
                message = "authored sRGB opts out of the linear working space",
            )
        }

    private suspend fun firstPrimitive(inner: String): FilterPrimitive {
        val result = VektorParser.parse(xml = """<svg><filter id="f">$inner</filter></svg>""")
        val filter =
            assertIs<SvgFilter>(
                value =
                    result.doc.root.children
                        .single(),
            )
        return filter.primitives.single()
    }
}
