package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.LightSource
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.paint.Color
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser pins for the F4 heavy filter primitives (issues #212/#213/#214):
 * lighting primitives with their light-source children, feTurbulence
 * attributes, and feImage href retention.
 */
class FilterHeavyPrimitivesParseTest {
    @Test
    fun `feDiffuseLighting parses constants color and distant light`() =
        runTest {
            val p =
                assertIs<FilterPrimitive.DiffuseLighting>(
                    firstPrimitive(
                        """<feDiffuseLighting surfaceScale="2" diffuseConstant="1.5" lighting-color="seagreen">
                            <feDistantLight azimuth="45" elevation="30"/>
                        </feDiffuseLighting>""",
                    ),
                )
            assertEquals(2f, p.surfaceScale)
            assertEquals(1.5f, p.diffuseConstant)
            val light = assertIs<LightSource.Distant>(p.light)
            assertEquals(45f, light.azimuth)
            assertEquals(30f, light.elevation)
        }

    @Test
    fun `feSpecularLighting parses point light and white default color`() =
        runTest {
            val p =
                assertIs<FilterPrimitive.SpecularLighting>(
                    firstPrimitive(
                        """<feSpecularLighting specularConstant="0.8" specularExponent="20">
                            <fePointLight x="10" y="20" z="30"/>
                        </feSpecularLighting>""",
                    ),
                )
            assertEquals(0.8f, p.specularConstant)
            assertEquals(20f, p.specularExponent)
            assertEquals(Color.Resolved(1f, 1f, 1f, 1f), p.lightingColor, "lighting-color initial is white")
            val light = assertIs<LightSource.Point>(p.light)
            assertEquals(30f, light.z)
        }

    @Test
    fun `lighting without a light source keeps a null light`() =
        runTest {
            val p =
                assertIs<FilterPrimitive.DiffuseLighting>(
                    firstPrimitive("""<feDiffuseLighting surfaceScale="1"><title>no light</title></feDiffuseLighting>"""),
                )
            assertNull(p.light, "title/desc children are not light sources")
        }

    @Test
    fun `feSpotLight parses aim point and cone attributes`() =
        runTest {
            val p =
                assertIs<FilterPrimitive.SpecularLighting>(
                    firstPrimitive(
                        """<feSpecularLighting>
                            <feSpotLight x="1" y="2" z="3" pointsAtX="4" pointsAtY="5" pointsAtZ="6"
                                specularExponent="2" limitingConeAngle="15"/>
                        </feSpecularLighting>""",
                    ),
                )
            val light = assertIs<LightSource.Spot>(p.light)
            assertEquals(4f, light.pointsAtX)
            assertEquals(15f, light.limitingConeAngle)
        }

    @Test
    fun `feTurbulence parses two-value baseFrequency and type`() =
        runTest {
            val p =
                assertIs<FilterPrimitive.Turbulence>(
                    firstPrimitive(
                        """<feTurbulence baseFrequency="0.05 0.01" numOctaves="3" seed="7" type="fractalNoise" stitchTiles="stitch"/>""",
                    ),
                )
            assertEquals(0.05f, p.baseFrequencyX)
            assertEquals(0.01f, p.baseFrequencyY)
            assertEquals(3, p.numOctaves)
            assertEquals(7f, p.seed)
            assertTrue(p.fractalNoise)
            assertTrue(p.stitchTiles)
        }

    @Test
    fun `feTurbulence single baseFrequency mirrors to both axes`() =
        runTest {
            val p = assertIs<FilterPrimitive.Turbulence>(firstPrimitive("""<feTurbulence baseFrequency="0.2"/>"""))
            assertEquals(0.2f, p.baseFrequencyX)
            assertEquals(0.2f, p.baseFrequencyY)
        }

    @Test
    fun `feImage keeps the href verbatim and unresolved`() =
        runTest {
            val p = assertIs<FilterPrimitive.Image>(firstPrimitive("""<feImage href="#frag" x="5"/>"""))
            assertEquals("#frag", p.href)
            assertIs<ImageRef.Unresolved>(p.image)
            assertEquals(5f, p.subregion?.x?.value)
        }

    @Test
    fun `feImage without href stays as a disabled primitive`() =
        runTest {
            val p = assertIs<FilterPrimitive.Image>(firstPrimitive("""<feImage/>"""))
            assertEquals("", p.href, "no-href feImage must survive as an empty-output primitive, not vanish")
        }

    @Test
    fun `color-interpolation-filters defaults to linearRGB and sRGB opts out`() =
        runTest {
            val linear =
                assertIs<SvgFilter>(
                    VektorParser
                        .parse("""<svg><filter id="f"><feGaussianBlur stdDeviation="2"/></filter></svg>""")
                        .doc.root.children
                        .single(),
                )
            assertTrue(linear.colorInterpolationLinear, "absent attribute = the linearRGB SVG default (issue #196 F5)")
            val srgb =
                assertIs<SvgFilter>(
                    VektorParser
                        .parse(
                            """<svg><filter id="f" color-interpolation-filters="sRGB"><feGaussianBlur stdDeviation="2"/></filter></svg>""",
                        ).doc.root.children
                        .single(),
                )
            assertTrue(!srgb.colorInterpolationLinear, "authored sRGB opts out of the linear working space")
        }

    private suspend fun firstPrimitive(inner: String): FilterPrimitive {
        val result = VektorParser.parse("""<svg><filter id="f">$inner</filter></svg>""")
        val filter =
            assertIs<SvgFilter>(
                result.doc.root.children
                    .single(),
            )
        return filter.primitives.single()
    }
}
